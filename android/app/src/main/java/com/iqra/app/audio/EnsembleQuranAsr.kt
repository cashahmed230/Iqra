package com.iqra.app.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import com.iqra.app.data.DeviceProfile
import com.iqra.app.data.PerfTier
import dev.tilawa.TilawaEvent
import dev.tilawa.WordRef
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * نموذجا قرآن محليان إضافيان بجانب Tilawa (تجريبي 1.0.73):
 * quran-asr-tiny ‏(19MB) وquran-asr-small ‏(36MB)، أوزان MIT،
 * Conformer-CTC مدربة على التلاوة حفص وورش. بياخدوا نفس PCM
 * اللي رايح لـTilawa من غير مايك تاني، وبيشتغلوا على ONNX
 * Runtime الموجود أصلًا مع Tilawa فمفيش مكتبة Native جديدة.
 *
 * القبول محافظ ومش OR ساذج: لازم تسلسل يبدأ بالكلمة الحالية
 * نفسها ويمشي بالترتيب، وصوت حقيقي كفاية من VAD، وكلمتين
 * متتاليتين على الأقل أو كلمة واحدة طويلة أكدها النموذجان.
 * كلمة قصيرة لوحدها أو صمت أو ضوضاء = صفر تقدم. أي حدث بيعدي
 * على StrictReadingGate زي Tilawa بالضبط، فلا قفز ولا غش.
 */
class EnsembleQuranAsr(private val context: Context) {
  private data class Chunk(val samples: FloatArray, val speech: Boolean, val atMs: Long)

  private val lock = Any()
  private val chunks = ArrayDeque<Chunk>()
  @Volatile private var running = false
  @Volatile private var generation = -1
  private var thread: Thread? = null
  @Volatile private var tiny: OrtSession? = null
  @Volatile private var small: OrtSession? = null
  @Volatile private var fast: OrtSession? = null
  @Volatile private var helpersDownloading = false
  @Volatile private var mode = 1 // 1: tiny+small، 3: FastConformer لوحده
  private var fastVocab: List<String> = emptyList()
  private var lastFastRunMs = 0L
  private var expectedSinceMs = 0L
  private var tokens: List<String> = emptyList()
  private var expected: () -> List<ExpectedWord> = { emptyList() }
  private var onPosition: ((TilawaEvent.Position) -> Unit)? = null
  private var onFailure: ((Int, String) -> Unit)? = null
  private var isMuted: () -> Boolean = { false }
  @Volatile private var fastFailed = false
  private var lastKey = ""
  private var lastVoicedMs = 0L
  private var voicedSinceRunMs = 0L
  private var lastExpectedKey = ""

  fun start(
    gen: Int,
    engineMode: Int = 1,
    expectedWords: () -> List<ExpectedWord>,
    muted: () -> Boolean,
    onPos: (TilawaEvent.Position) -> Unit,
    onFail: (Int, String) -> Unit = { _, _ -> },
  ) {
    stop()
    mode = engineMode
    generation = gen
    expected = expectedWords
    isMuted = muted
    onPosition = onPos
    onFailure = onFail
    synchronized(lock) { chunks.clear() }
    lastKey = ""; lastExpectedKey = ""; voicedSinceRunMs = 0L
    running = true
    // لقطة ثابتة لجيل الجلسة: خيط قديم لسه في استدلال طويل ما
    // يستخدمش كولباك أو وضع جلسة جديدة بدأت بعده.
    val sessionMode = engineMode
    val sessionExpected = expectedWords
    val sessionMuted = muted
    val sessionOnPos = onPos
    val sessionOnFail = onFail
    thread = Thread({
      loop(
        gen, sessionMode, sessionExpected, sessionMuted,
        sessionOnPos, sessionOnFail,
      )
    }, "iqra-ensemble-asr").apply {
      isDaemon = true
      priority = Thread.MIN_PRIORITY + 2
      start()
    }
  }

  fun stop() {
    running = false
    generation = -1
    onPosition = null
    onFailure = null
    thread?.interrupt()
    thread = null
    synchronized(lock) { chunks.clear() }
  }

  /**
   * نفس PCM اللي رايح لـTilawa، من غير فتح مايك تاني. رقم
   * الجيل إلزامي: دفعة صوت من جلسة وقفت ما تدخلش جلسة جديدة.
   */
  fun accept(samples: FloatArray, speech: Boolean, gen: Int) {
    if (!running || gen != generation || samples.isEmpty()) return
    synchronized(lock) {
      chunks.addLast(Chunk(samples.copyOf(), speech, System.currentTimeMillis()))
      var total = chunks.sumOf { it.samples.size }
      while (total > SAMPLE_RATE * MAX_SECONDS && chunks.isNotEmpty()) {
        total -= chunks.removeFirst().samples.size
      }
    }
    if (speech) {
      lastVoicedMs = System.currentTimeMillis()
      voicedSinceRunMs += samples.size * 1000L / SAMPLE_RATE
    }
  }

  private fun loop(
    gen: Int,
    sessionMode: Int,
    sessionExpected: () -> List<ExpectedWord>,
    sessionMuted: () -> Boolean,
    sessionOnPos: (TilawaEvent.Position) -> Unit,
    sessionOnFail: (Int, String) -> Unit,
  ) {
    fun alive() = running && gen == generation
    try {
      ensureModels(sessionMode, gen, sessionOnFail)
    } catch (t: Throwable) {
      // محرك 3 لوحده وقع: فشل معلن يرجع لمحرك 1، مش صمت.
      // محرك 1: Tilawa الأساسي يكمل لوحده، بلا كسر جلسة.
      Log.w("IqraEnsemble", "models unavailable", t)
      if (sessionMode == 3 && alive()) {
        sessionOnFail(gen, "engine3_models_unavailable")
      }
      return
    }
    if (sessionMode == 3 && fast == null && !fastDownloaded(context)) {
      if (alive()) sessionOnFail(gen, "engine3_not_downloaded")
      return
    }
    var consecutiveFailures = 0
    val loopStartMs = System.currentTimeMillis()
    val profile = DeviceProfile.current(context)
    val intervalMs = when (profile.tier) {
      PerfTier.LOW -> 600L
      PerfTier.MEDIUM -> 450L
      PerfTier.HIGH -> 320L
    }
    while (running && gen == generation) {
      try {
        Thread.sleep(intervalMs)
        if (!alive()) return
        if (sessionMode == 3 && fast == null &&
          (fastFailed || (!helpersDownloading &&
            System.currentTimeMillis() - loopStartMs > 10_000L))) {
          // محرك 3 ما جهزش: فشل معلن بدل جلسة صامتة للأبد
          sessionOnFail(gen, "engine3_not_ready")
          return
        }
        if (sessionMuted()) continue
        if (voicedSinceRunMs < 280L) continue
        if (System.currentTimeMillis() - lastVoicedMs > 2_500L) continue
        val exp = runCatching { sessionExpected() }.getOrDefault(emptyList())
        if (exp.isEmpty()) continue
        val expKey = "${exp.first().surah}:${exp.first().ayah}:${exp.first().word}"
        if (expKey != lastExpectedKey) {
          lastExpectedKey = expKey
          expectedSinceMs = System.currentTimeMillis()
          lastKey = ""
          trimToLast(1_600L)
        }
        val audio = snapshot() ?: continue
        voicedSinceRunMs = 0L
        var best = 0
        var confirmedByBoth = false
        if (sessionMode == 3) {
          // محرك رقم 3 لوحده: FastConformer بس، من غير tiny/small.
          val nowMs = System.currentTimeMillis()
          if (nowMs - lastFastRunMs < 700L) continue
          lastFastRunMs = nowMs
          best = matchCount(transcribeFast(audio), exp)
        } else {
          // محرك رقم 1 الافتراضي: tiny ثم small مساعدين مع بعض.
          val tinyText = transcribe(tiny, audio)
          val tinyMatch = matchCount(tinyText, exp)
          best = tinyMatch
          if (tinyMatch < 2) {
            val smallText = transcribe(small, audio)
            val smallMatch = matchCount(smallText, exp)
            if (smallMatch > best) best = smallMatch
            confirmedByBoth = tinyMatch >= 1 && smallMatch >= 1
          }
        }
        val firstWordLen = normalize(exp.first().text).length
        val enough = best >= 2 ||
          (best == 1 && confirmedByBoth && firstWordLen >= 4) ||
          (sessionMode == 3 && best == 1 && firstWordLen >= 5)
        consecutiveFailures = 0
        if (!enough) continue
        // الاستدلال ممكن يطول ثواني: لو الجلسة وقفت أو بدأت
        // جلسة جديدة في النص، الحدث ده قديم وما يعديش أبدًا.
        if (!alive() || sessionMuted()) continue
        val first = exp.first()
        val last = exp[best - 1]
        val key = "$expKey->$best"
        if (key == lastKey) continue
        lastKey = key
        val firstRef = WordRef(first.surah, first.ayah, first.word)
        val lastRef = WordRef(last.surah, last.ayah, last.word)
        if (!alive()) continue
        sessionOnPos(
          TilawaEvent.Position(
            timeMs = System.currentTimeMillis(),
            referenceVersion = "ensemble-quran-asr",
            state = "locked",
            expected = lastRef,
            observed = listOf(
              TilawaEvent.Candidate(
                word = lastRef,
                spanStart = firstRef,
                spanEnd = lastRef,
                confidence = if (confirmedByBoth) 0.96 else 0.93,
                cost = 0.05,
                per = 0.05,
                prefix = "",
              ),
            ),
            hold = null,
            relocated = null,
            spanHold = false,
            withdrawn = emptyList(),
            hypotheses = emptyList(),
            json = "{}",
          ),
        )
        trimToLast(1_200L)
      } catch (_: InterruptedException) {
        return
      } catch (t: Throwable) {
        Log.w("IqraEnsemble", "inference failed", t)
        consecutiveFailures++
        if (sessionMode == 3 && consecutiveFailures >= 3) {
          if (alive()) {
            sessionOnFail(gen, "engine3_inference_failed")
          }
          return
        }
        Thread.sleep(1_000L)
      }
    }
  }

  private fun trimToLast(ms: Long) {
    synchronized(lock) {
      var total = chunks.sumOf { it.samples.size }
      val keep = (SAMPLE_RATE * ms / 1000L).toInt()
      while (total > keep && chunks.size > 1) {
        total -= chunks.removeFirst().samples.size
      }
    }
  }

  private fun snapshot(): FloatArray? = synchronized(lock) {
    val total = chunks.sumOf { it.samples.size }
    val voiced = chunks.filter { it.speech }.sumOf { it.samples.size }
    if (total < SAMPLE_RATE / 2 || voiced < SAMPLE_RATE * 3 / 10) return null
    val out = FloatArray(total)
    var offset = 0
    for (chunk in chunks) {
      chunk.samples.copyInto(out, offset)
      offset += chunk.samples.size
    }
    out
  }

  private fun ensureModels(
    sessionMode: Int = mode,
    gen: Int = generation,
    sessionOnFail: (Int, String) -> Unit = { _, _ -> },
  ) {
    if (tokens.isEmpty()) {
      tokens = context.assets.open("quran-asr/tokens.txt").bufferedReader()
        .readLines().map { it.substringBeforeLast(' ') }
      val vocabText = context.assets.open("quran-asr/fastconformer-vocab.json")
        .bufferedReader().readText()
      fastVocab = Regex("\"(\\d+)\"\\s*:\\s*\"([^\"]*)\"")
        .findAll(vocabText)
        .sortedBy { it.groupValues[1].toInt() }
        .map { it.groupValues[2] }
        .toList()
    }
    ensureHelpersAsync(sessionMode, gen, sessionOnFail)
  }

  /**
   * tiny ‏(19MB) وsmall ‏(36MB) جوه ملف التثبيت على طول بطلب
   * أحمد، مش تنزيل خلفية. FastConformer الأثقل اختياري من
   * الإعدادات جنب Tilawa full: ما يتنزّلش ولا يشتغل إلا لو
   * المستخدم نزّله بنفسه من الإعدادات.
   */
  private fun ensureHelpersAsync(
    sessionMode: Int = mode,
    gen: Int = generation,
    sessionOnFail: (Int, String) -> Unit = { _, _ -> },
  ) {
    if (helpersDownloading) return
    if (sessionMode == 3 && fast != null) return
    if (sessionMode != 3 && tiny != null && small != null) return
    helpersDownloading = true
    Thread({
      try {
        val profile = DeviceProfile.current(context)
        val threads = if (profile.tier == PerfTier.HIGH) 2 else 1
        fun options() = OrtSession.SessionOptions().apply {
          setIntraOpNumThreads(threads)
          setInterOpNumThreads(1)
          setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        if (sessionMode != 3 && tiny == null) {
          val bytes = context.assets.open("quran-asr/tiny.int8.onnx").use { it.readBytes() }
          tiny = OrtEnvironment.getEnvironment().createSession(bytes, options())
          Log.i("IqraEnsemble", "tiny bundled ready")
        }
        if (sessionMode != 3 && small == null) {
          val bytes = context.assets.open("quran-asr/small.int8.onnx").use { it.readBytes() }
          small = OrtEnvironment.getEnvironment().createSession(bytes, options())
          Log.i("IqraEnsemble", "small bundled ready")
        }
        if (sessionMode == 3 && fast == null && fastDownloaded(context)) {
          val file = File(File(context.filesDir, "quran-asr"), "fastconformer.onnx")
          fast = OrtEnvironment.getEnvironment()
            .createSession(file.absolutePath, options())
          Log.i("IqraEnsemble", "fastconformer optional ready")
        }
      } catch (t: Throwable) {
        Log.w("IqraEnsemble", "helper models failed", t)
        if (sessionMode == 3) {
          fastFailed = true
          if (running && gen == generation) {
            sessionOnFail(gen, "engine3_load_failed")
          }
        }
      } finally {
        helpersDownloading = false
      }
    }, "iqra-helper-models-load").apply {
      isDaemon = true
      priority = Thread.MIN_PRIORITY + 1
      start()
    }
  }

  private fun downloadModel(
    dir: File, name: String, url: String, bytes: Long, hash: String,
  ): File {
    val target = File(dir, name)
    val marker = File(dir, "$name.verified")
    if (target.isFile && target.length() == bytes &&
      marker.isFile && marker.readText().trim() == hash
    ) return target
    if (target.isFile && target.length() == bytes && sha256(target) == hash) {
      marker.writeText(hash)
      return target
    }
    val part = File(dir, "$name.part")
    if (part.isFile && part.length() > bytes) part.delete()
    var existing = if (part.isFile) part.length() else 0L
    if (existing < bytes) {
      val connection = (URL(url).openConnection() as HttpURLConnection)
        .apply {
          connectTimeout = 20_000
          readTimeout = 30_000
          instanceFollowRedirects = true
          setRequestProperty("Accept-Encoding", "identity")
          if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
      try {
        val code = connection.responseCode
        val append = existing > 0 && code == HttpURLConnection.HTTP_PARTIAL
        if (!append) existing = 0L
        check(code in 200..299) { "$name http $code" }
        connection.inputStream.use { input ->
          FileOutputStream(part, append).use { output ->
            val buffer = ByteArray(65_536)
            while (true) {
              val n = input.read(buffer)
              if (n <= 0) break
              output.write(buffer, 0, n)
            }
            output.flush()
            output.fd.sync()
          }
        }
      } finally {
        connection.disconnect()
      }
    }
    check(part.isFile && part.length() == bytes) { "$name size mismatch" }
    check(sha256(part) == hash) { "$name hash mismatch" }
    if (target.exists()) target.delete()
    check(part.renameTo(target)) { "$name install failed" }
    marker.writeText(hash)
    return target
  }

  private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
      val buffer = ByteArray(65_536)
      while (true) {
        val n = input.read(buffer)
        if (n <= 0) break
        digest.update(buffer, 0, n)
      }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
  }

  private fun transcribe(session: OrtSession?, wave: FloatArray): String {
    val s = session ?: return ""
    val features = fbank(wave)
    val frames = features.size / BINS
    if (frames <= 0) return ""
    val env = OrtEnvironment.getEnvironment()
    OnnxTensor.createTensor(
      env, FloatBuffer.wrap(features), longArrayOf(1, frames.toLong(), BINS.toLong()),
    ).use { x ->
      OnnxTensor.createTensor(
        env, LongBuffer.wrap(longArrayOf(frames.toLong())), longArrayOf(1),
      ).use { lens ->
        s.run(mapOf("x" to x, "x_lens" to lens)).use { result ->
          @Suppress("UNCHECKED_CAST")
          val logProbs = result[0].value as Array<Array<FloatArray>>
          return ctcGreedy(logProbs[0])
        }
      }
    }
  }

  private fun transcribeFast(wave: FloatArray): String {
    val s = fast ?: return ""
    val env = OrtEnvironment.getEnvironment()
    OnnxTensor.createTensor(
      env, FloatBuffer.wrap(wave), longArrayOf(1, wave.size.toLong()),
    ).use { x ->
      OnnxTensor.createTensor(
        env, LongBuffer.wrap(longArrayOf(wave.size.toLong())), longArrayOf(1),
      ).use { lens ->
        s.run(mapOf("audio_signal" to x, "length" to lens)).use { result ->
          @Suppress("UNCHECKED_CAST")
          val logProbs = result[0].value as Array<Array<FloatArray>>
          val out = StringBuilder()
          var previous = -1
          for (frame in logProbs[0]) {
            var best = 0
            for (i in frame.indices) if (frame[i] > frame[best]) best = i
            if (best != 1024 && best != previous) {
              out.append(fastVocab.getOrNull(best).orEmpty())
            }
            previous = best
          }
          return out.toString().replace('▁', ' ').trim()
        }
      }
    }
  }

  private fun ctcGreedy(logProbs: Array<FloatArray>): String {
    val out = StringBuilder()
    var previous = -1
    for (frame in logProbs) {
      var best = 0
      for (i in frame.indices) if (frame[i] > frame[best]) best = i
      if (best != 0 && best != previous) {
        val token = tokens.getOrNull(best).orEmpty()
        out.append(if (token == "▁") " " else token)
      }
      previous = best
    }
    return out.toString().trim()
  }

  /** تسلسل يبدأ بالكلمة الحالية نفسها، بلا قفز لقدام أبدًا. */
  private fun matchCount(text: String, exp: List<ExpectedWord>): Int {
    val heard = normalize(text).split(' ').filter { it.isNotBlank() }
    val wanted = exp.map { normalize(it.text) }
    if (heard.isEmpty() || wanted.isEmpty()) return 0
    var best = 0
    // النافذة فيها كلمات قبل الحالية؛ نسمح ببداية التسلسل في
    // أي موضع بشرط ينتهي قريب من آخر الكلام، والتسلسل نفسه
    // يبدأ بالحالية ويمشي بالترتيب حرفيًا بعد التوحيد.
    for (offset in heard.indices) {
      if (heard[offset] != wanted.first()) continue
      var count = 0
      while (count < wanted.size && offset + count < heard.size &&
        heard[offset + count] == wanted[count]
      ) count++
      val tail = heard.size - (offset + count)
      if (tail <= 2) best = max(best, count)
    }
    return best
  }

  private fun normalize(text: String): String {
    val out = StringBuilder()
    for (c in text) {
      when (c) {
        in '\u064B'..'\u065F', '\u0670', '\u0640' -> Unit
        'ٱ', 'إ', 'أ', 'آ' -> out.append('ا')
        'ؤ' -> out.append('و')
        'ئ', 'ى' -> out.append('ي')
        'ة' -> out.append('ه')
        in '\u0621'..'\u064A' -> out.append(c)
        else -> out.append(' ')
      }
    }
    return out.toString().split(Regex("\\s+"))
      .filter { it.isNotBlank() }.joinToString(" ")
  }

  // Kaldi fbank: 25ms povey, 10ms shift, DC removal,
  // pre-emphasis 0.97, FFT 512, mel 20..7600Hz, log floor eps.
  private fun fbank(wave: FloatArray): FloatArray {
    val frames = (wave.size + SHIFT / 2) / SHIFT
    val out = FloatArray(frames * BINS)
    val frame = DoubleArray(LENGTH)
    val real = DoubleArray(FFT)
    val imag = DoubleArray(FFT)
    for (f in 0 until frames) {
      val start = f * SHIFT + SHIFT / 2 - LENGTH / 2
      var mean = 0.0
      for (i in 0 until LENGTH) {
        var idx = start + i
        if (idx < 0) idx = -idx - 1
        if (idx >= wave.size) idx = 2 * wave.size - 1 - idx
        frame[i] = wave[idx.coerceIn(0, wave.size - 1)].toDouble()
        mean += frame[i]
      }
      mean /= LENGTH
      var previous = frame[0] - mean
      frame[0] = previous * (1.0 - 0.97)
      for (i in 1 until LENGTH) {
        val current = frame[i] - mean
        frame[i] = current - 0.97 * previous
        previous = current
      }
      real.fill(0.0); imag.fill(0.0)
      for (i in 0 until LENGTH) real[i] = frame[i] * WINDOW[i]
      fft(real, imag)
      for (b in 0 until BINS) {
        var sum = 0.0
        val bank = BANKS[b]
        for (i in 0 until FFT / 2) {
          val weight = bank[i]
          if (weight != 0.0) {
            sum += weight * (real[i] * real[i] + imag[i] * imag[i])
          }
        }
        out[f * BINS + b] = ln(max(sum, EPS)).toFloat()
      }
    }
    return out
  }

  private fun fft(real: DoubleArray, imag: DoubleArray) {
    val n = real.size
    var j = 0
    for (i in 1 until n) {
      var bit = n shr 1
      while (j and bit != 0) {
        j = j xor bit
        bit = bit shr 1
      }
      j = j or bit
      if (i < j) {
        var t = real[i]; real[i] = real[j]; real[j] = t
        t = imag[i]; imag[i] = imag[j]; imag[j] = t
      }
    }
    var length = 2
    while (length <= n) {
      val angle = -2.0 * PI / length
      val wr = cos(angle)
      val wi = kotlin.math.sin(angle)
      for (i in 0 until n step length) {
        var cwr = 1.0
        var cwi = 0.0
        for (k in 0 until length / 2) {
          val ur = real[i + k]
          val ui = imag[i + k]
          val vr = real[i + k + length / 2] * cwr -
            imag[i + k + length / 2] * cwi
          val vi = real[i + k + length / 2] * cwi +
            imag[i + k + length / 2] * cwr
          real[i + k] = ur + vr
          imag[i + k] = ui + vi
          real[i + k + length / 2] = ur - vr
          imag[i + k + length / 2] = ui - vi
          val nextWr = cwr * wr - cwi * wi
          cwi = cwr * wi + cwi * wr
          cwr = nextWr
        }
      }
      length = length shl 1
    }
  }

  companion object {
    private const val SAMPLE_RATE = 16_000
    private const val MAX_SECONDS = 8
    private const val BINS = 80
    private const val SHIFT = 160
    private const val LENGTH = 400
    private const val FFT = 512
    private const val EPS = 1.1920929e-7
    private const val TINY_BYTES = 18_850_806L
    private const val TINY_SHA256 =
      "58de6db034bb4f6516b3bc1c68e7a0ac4e77abffe603a550ee87b39dcd0c7ac6"
    private const val TINY_URL =
      "https://huggingface.co/Abdou/quran-asr-tiny/" +
        "resolve/main/model.int8.onnx?download=true"
    private const val SMALL_BYTES = 36_081_762L
    private const val SMALL_SHA256 =
      "88f9df290d57b8890275d79187b77515aeeb12626a42bc76cbd0f8bfcaff00f0"
    private const val SMALL_URL =
      "https://huggingface.co/Abdou/quran-asr-small/" +
        "resolve/main/model.int8.onnx?download=true"
    private const val FAST_BYTES = 88_307_366L
    private const val FAST_SHA256 =
      "4767182cd92975869f81a7e32700b14ca2b04e8dc97a15ff220a8697f4639488"
    private const val FAST_URL =
      "https://huggingface.co/muhdur/tilawi-fastconformer-quran/" +
        "resolve/main/fastconformer_full_mixed.onnx?download=true"

    fun fastDownloaded(context: Context): Boolean {
      val dir = File(context.filesDir, "quran-asr")
      val file = File(dir, "fastconformer.onnx")
      val marker = File(dir, "fastconformer.onnx.verified")
      return file.isFile && file.length() == FAST_BYTES &&
        marker.isFile && marker.readText().trim() == FAST_SHA256
    }

    fun fastPartBytes(context: Context): Long {
      val part = File(File(context.filesDir, "quran-asr"), "fastconformer.onnx.part")
      return if (part.isFile) part.length().coerceAtMost(FAST_BYTES) else 0L
    }

    fun deleteFast(context: Context) {
      val dir = File(context.filesDir, "quran-asr")
      File(dir, "fastconformer.onnx").delete()
      File(dir, "fastconformer.onnx.part").delete()
      File(dir, "fastconformer.onnx.verified").delete()
    }

    /** تنزيل اختياري من الإعدادات بس، باستئناف وتحقق هاش. */
    fun downloadFast(context: Context, onProgress: (Int) -> Unit): Boolean {
      val dir = File(context.filesDir, "quran-asr").apply { mkdirs() }
      if (fastDownloaded(context)) { onProgress(100); return true }
      val target = File(dir, "fastconformer.onnx")
      val marker = File(dir, "fastconformer.onnx.verified")
      val part = File(dir, "fastconformer.onnx.part")
      if (part.isFile && part.length() > FAST_BYTES) part.delete()
      var existing = if (part.isFile) part.length() else 0L
      onProgress((existing * 100 / FAST_BYTES).toInt())
      if (existing < FAST_BYTES) {
        val connection = (URL(FAST_URL).openConnection() as HttpURLConnection).apply {
          connectTimeout = 20_000; readTimeout = 30_000
          instanceFollowRedirects = true
          setRequestProperty("Accept-Encoding", "identity")
          if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        try {
          val code = connection.responseCode
          val append = existing > 0 && code == HttpURLConnection.HTTP_PARTIAL
          if (!append) existing = 0L
          check(code in 200..299) { "fastconformer http $code" }
          connection.inputStream.use { input ->
            FileOutputStream(part, append).use { output ->
              val buffer = ByteArray(65_536)
              var done = existing
              while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                output.write(buffer, 0, n); done += n
                onProgress((done * 100 / FAST_BYTES).toInt().coerceAtMost(99))
              }
              output.flush(); output.fd.sync()
            }
          }
        } finally { connection.disconnect() }
      }
      check(part.isFile && part.length() == FAST_BYTES) { "fastconformer size mismatch" }
      val digest = MessageDigest.getInstance("SHA-256")
      part.inputStream().use { input ->
        val buffer = ByteArray(65_536)
        while (true) { val n = input.read(buffer); if (n <= 0) break; digest.update(buffer, 0, n) }
      }
      check(digest.digest().joinToString("") { "%02x".format(it) } == FAST_SHA256) {
        "fastconformer hash mismatch"
      }
      if (target.exists()) target.delete()
      check(part.renameTo(target)) { "fastconformer install failed" }
      marker.writeText(FAST_SHA256)
      onProgress(100)
      return true
    }

    private fun mel(f: Double): Double = 1127.0 * ln(1.0 + f / 700.0)

    private val BANKS: Array<DoubleArray> = run {
      val bins = FFT / 2
      val width = SAMPLE_RATE.toDouble() / FFT
      val low = mel(20.0)
      val high = mel(SAMPLE_RATE / 2.0 - 400.0)
      val delta = (high - low) / (BINS + 1)
      Array(BINS) { b ->
        val left = low + b * delta
        val center = low + (b + 1) * delta
        val right = low + (b + 2) * delta
        DoubleArray(bins) { i ->
          val m = mel(width * i)
          when {
            m <= left || m >= right -> 0.0
            m <= center -> (m - left) / (center - left)
            else -> (right - m) / (right - center)
          }
        }
      }
    }

    private val WINDOW: DoubleArray = DoubleArray(LENGTH) { i ->
      (0.5 - 0.5 * cos(2.0 * PI * i / (LENGTH - 1))).pow(0.85)
    }
  }
}
