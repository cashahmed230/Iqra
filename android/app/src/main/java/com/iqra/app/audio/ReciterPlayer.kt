package com.iqra.app.audio

import android.content.Context
import android.media.MediaPlayer
import com.iqra.app.data.Quran
import com.iqra.app.data.RECITERS
import com.iqra.app.data.Reciter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * تشغيل آية بصوت قارئ بأسرع ما يمكن (دراسة 04):
 * - النسخة الخفيفة 64/40kbps حيث وُجدت، بدل 128/192.
 * - بث فوري بـ prepareAsync دون انتظار تحميل الملف كاملًا،
 *   والكاش المحلي يتملى بالتوازي لمرة الجاية وتوفير النت.
 * - تجهيز مسبق للآية الحالية والتالية (prefetch) أثناء القراءة.
 * - سلسلة بدائل لنفس الآية عند فشل المصدر: EveryAyah خفيف ←
 *   EveryAyah عالٍ ← مرآة The-Quran-Project لخمسة قراء (نفس
 *   تسجيلات EveryAyah) ← مرآة verses.quran.com ← Islamic 64.
 * كل الروابط محسوبة محليًا بلا أي طلب API قبل السماع.
 *
 * الخادم بيحفظ القارئ بمعرّف قصير (alafasy) والتطبيق باسم مجلد؛
 * normalizeFolder بتطبّع أي صيغة (معرّف/مجلد قديم عالٍ/مجلد خفيف)
 * للمجلد الخفيف الحالي قبل أي طلب، فلا إعدادات قديمة تتكسر.
 */
class ReciterPlayer(private val context: Context) {
  private var player: MediaPlayer? = null
  var isPlaying: Boolean = false
    private set

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val downloading = ConcurrentHashMap.newKeySet<String>()
  @Volatile private var generation = 0

  companion object {
    private const val PREPARE_TIMEOUT_MS = 12_000L

    fun reciterOf(raw: String): Reciter {
      val r = raw.trim()
      return RECITERS.firstOrNull {
        it.id == r.lowercase() || it.folder == r || it.hq == r
      } ?: RECITERS[0]
    }

    fun normalizeFolder(raw: String): String = reciterOf(raw).folder
  }

  /**
   * كاش صوت دائم (طلب أحمد 1.0.20): كل آية سمعها المستخدم تتحفظ
   * على الجهاز في filesDir/audio/<مجلد الشيخ>/SSSAAA.mp3 وتفضل
   * محفوظة، فلو رجع لنفس الآية بنفس الشيخ في ختمة بعدها تشتغل
   * من الجهاز فورًا من غير نت، وشيخ تاني له مجلده وتحميله لوحده.
   * filesDir مساحة التطبيق الداخلية: التحديث فوق النسخة ما يمسحهاش
   * (المسح بس لو المستخدم مسح بيانات التطبيق أو حذفه بنفسه).
   * لا حذف تلقائي ولا سقف حجم يطرد الأقدم، عشان ما يرجعش يحمّل
   * من النت على الفاضي.
   */
  private fun cacheFile(folder: String, surah: Int, ayah: Int): File {
    val dir = File(context.filesDir, "audio/$folder").apply { mkdirs() }
    return File(dir, "%03d%03d.mp3".format(surah, ayah))
  }

  fun isCached(folder: String, surah: Int, ayah: Int): Boolean =
    cacheFile(normalizeFolder(folder), surah, ayah)
      .let { it.exists() && it.length() > 1000 }

  /** روابط الآية مرتبة من الأسرع/الأخف للأبدل، كلها بلا API */
  private fun urlsFor(reciter: Reciter, surah: Int, ayah: Int): List<String> {
    reciter.surahIslamic?.let { id ->
      return listOf("https://cdn.islamic.network/quran/audio-surah/128/$id/$surah.mp3")
    }
    val code = "%03d%03d".format(surah, ayah)
    val urls = mutableListOf("https://everyayah.com/data/${reciter.folder}/$code.mp3")
    reciter.hq?.let { urls.add("https://everyayah.com/data/$it/$code.mp3") }
    // مرآة احتياطية بس لو EveryAyah وقع؛ الرابط محسوب محليًا
    // بلا طلب Quran API، والكاش نفسه فلا إعادة تحميل لآية محفوظة.
    reciter.quranProject?.let { n ->
      urls.add(
        "https://the-quran-project.github.io/Quran-Audio/Data/$n/${surah}_$ayah.mp3"
      )
    }
    reciter.mirror?.let { urls.add("https://verses.quran.com/$it/mp3/$code.mp3") }
    reciter.islamic?.let { id ->
      // رقم الآية العالمي 1..6236 من أعداد آيات السور المحملة محليًا
      val global = runCatching {
        (1 until surah).sumOf { Quran.ayahCount(it) } + ayah
      }.getOrNull()
      if (global != null && global in 1..6236) {
        urls.add("https://cdn.islamic.network/quran/audio/64/$id/$global.mp3")
      }
    }
    return urls
  }

  private fun download(url: String, file: File): Boolean {
    if (file.exists() && file.length() > 1000) return true
    return runCatching {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 10_000
    conn.readTimeout = 20_000
    conn.instanceFollowRedirects = true
    conn.setRequestProperty("User-Agent", "Iqra-Android/1.0")
    if (conn.responseCode !in 200..299) { conn.disconnect(); return false }
    val tmp = File(file.parentFile, file.name + ".part")
    conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
    if (tmp.length() < 1000) { tmp.delete(); false }
    else {
      if (file.exists()) file.delete()
      tmp.renameTo(file) || run { tmp.copyTo(file, overwrite = true); tmp.delete(); true }
    }
    }.getOrDefault(false)
  }

  /** تنزيل للكاش الدائم في الخلفية مرة واحدة لكل آية وشيخ */
  fun prefetch(rawFolder: String, surah: Int, ayah: Int) {
    val reciter = reciterOf(rawFolder)
    // مصدر سورة كاملة: لا تنزيل مسبق ولا كاش ملف سورة ضخم.
    if (reciter.surahIslamic != null) return
    val file = cacheFile(reciter.folder, surah, ayah)
    if (file.exists() && file.length() > 1000) return
    val key = "${reciter.folder}/$surah:$ayah"
    if (!downloading.add(key)) return
    scope.launch {
      try {
        for (url in urlsFor(reciter, surah, ayah)) {
          if (download(url, file)) break
        }
      } finally {
        downloading.remove(key)
      }
    }
  }


  suspend fun play(rawFolder: String, surah: Int, ayah: Int, onDone: () -> Unit): Boolean {
    stop()
    val gen = ++generation
    val reciter = reciterOf(rawFolder)
    if (reciter.surahIslamic != null) {
      val (startFrac, endFrac) = surahAyahFractions(surah, ayah)
      return playSurahSegment(reciter, surah, startFrac, endFrac, gen, onDone = onDone)
    }
    val file = cacheFile(reciter.folder, surah, ayah)
    if (file.exists() && file.length() > 1000) {
      // من الكاش: فوري وبلا نت، وتجهيز التالية بالتوازي من الشاشة
      if (startPlayer(file.absolutePath, gen, onDone)) return true
    }
    // بث فوري من أول مصدر يرد، والكاش يتملى بالتوازي لمرة الجاية
    prefetch(reciter.folder, surah, ayah)
    for (url in urlsFor(reciter, surah, ayah)) {
      if (gen != generation) return false
      // مهلة تجهيز لكل مصدر: مصدر معلّق لا يحبس السماع ولا الاستئناف
      val ok = withTimeoutOrNull(PREPARE_TIMEOUT_MS) {
        startPlayerAsync(url, gen, onDone)
      } ?: false
      if (ok) return true
    }
    // آخر حل: لو التنزيل بالتوازي خلّص أثناء المحاولات
    if (file.exists() && file.length() > 1000) {
      return startPlayer(file.absolutePath, gen, onDone)
    }
    return false
  }

  /**
   * سماع من الكلمة اللي المستخدم واقف عندها لحد آخر الآية بالظبط
   * (تعديل أحمد 1.0.19): لا كلمة ويقف. المستخدم يقدر يوقف بإيده
   * وقت ما يحب من زرار السماع نفسه، والتعرف مكتوم عند المستدعي
   * طول صوت الشيخ ويستأنف فورًا عند انتهائه أو إيقافه يدويًا،
   * وصوت الشيخ لا يُحسب قراءة ولا جواهر ولا يحرّك مؤشر البوابة.
   *
   * لا توقيتات كلمة-كلمة مرخصة ومطابقة لتسجيلات EveryAyah لكل
   * القراء متاحة للدمج الآمن، فالبديل المعلن: تقسيم مدة ملف الآية
   * تناسبيًا بأوزان حروف كلماتها. القفز لبداية الكلمة الحالية بهامش
   * صغير قبلها حتى لا تُقص حروفها، ثم التشغيل حتى نهاية الملف
   * الطبيعية، وonWord يبلّغ الكلمة الجارية تقريبيًا للتظليل فقط.
   */
  suspend fun playFromWord(
    rawFolder: String, surah: Int, ayah: Int,
    wordIndex: Int, wordWeights: List<Int>,
    onWord: (Int) -> Unit = {},
    onDone: () -> Unit,
  ): Boolean {
    stop()
    val gen = ++generation
    val reciter = reciterOf(rawFolder)
    val weights = wordWeights.map { it.coerceAtLeast(1) }
    if (weights.isEmpty() || wordIndex !in weights.indices) return false
    // طلب أحمد 1.0.20: يبدأ بالكلمة اللي قبل اللي واقف عليها بس،
    // ثم اللي واقف عليها ويكمل لآخر الآية عشان المعنى يمشي معاه؛
    // ولو واقف على أول كلمة يبدأ منها. (كان بيبدأ من اللي بعدها
    // عمليًا بسبب تقريب التوقيت، فالكلمة اللي قبلها تضبط البداية.)
    val startWord = (wordIndex - 2).coerceAtLeast(0) // الكلمتين اللي قبلها (أحمد 1.0.30)
    val total = weights.sum().toDouble()
    val boundaries = weights.runningFold(0.0) { acc, w -> acc + w / total }
    val startFrac = boundaries[startWord]
    // مصدر سورة كاملة (خالد الجليل) قبل أي فحص كاش أو تنزيل:
    // بث وقفز تناسبي فقط، فلا ينزّل ملف السورة كله ولا يتكاش ضخمًا.
    if (reciter.surahIslamic != null) {
      val (ayahStart, ayahEnd) = surahAyahFractions(surah, ayah)
      val segStart = ayahStart + (ayahEnd - ayahStart) * startFrac
      return playSurahSegment(
        reciter, surah, segStart, ayahEnd, gen,
        wordBoundaries = boundaries.map { ayahStart + (ayahEnd - ayahStart) * it },
        startWord = startWord, onWord = onWord, onDone = onDone,
      )
    }
    val file = cacheFile(reciter.folder, surah, ayah)
    if (!(file.exists() && file.length() > 1000)) {
      // القفز من كلمة في النص يحتاج الملف المحلي؛ ينزّل مرة ويتكاش
      val ok = kotlinx.coroutines.withContext(Dispatchers.IO) {
        urlsFor(reciter, surah, ayah).any { download(it, file) }
      }
      if (!ok || gen != generation) return false
    }
    return runCatching {
      val mp = MediaPlayer()
      mp.setDataSource(file.absolutePath)
      mp.setOnCompletionListener {
        if (gen == generation) {
          isPlaying = false
          if (player === mp) player = null
          runCatching { mp.release() }
          onDone()
        }
      }
      mp.setOnErrorListener { _, _, _ ->
        if (gen == generation) {
          isPlaying = false
          if (player === mp) player = null
          runCatching { mp.release() }
          onDone()
        }
        true
      }
      mp.prepare()
      val dur = mp.duration.coerceAtLeast(1)
      val startMs = (startFrac * dur - 120).toInt().coerceAtLeast(0)
      mp.seekTo(startMs)
      player = mp
      isPlaying = true
      onWord(startWord)
      mp.start()
      // تظليل يمشي مع الكلمات تقريبيًا حسب موضع التشغيل الفعلي،
      // بلا أي أثر على مؤشر القراءة أو البوابة أو الجواهر.
      scope.launch {
        var last = startWord
        while (gen == generation && isPlaying) {
          kotlinx.coroutines.delay(90)
          if (gen != generation || !isPlaying) break
          val pos = runCatching { mp.currentPosition }.getOrNull() ?: break
          val frac = (pos.toDouble() / dur).coerceIn(0.0, 1.0)
          var idx = boundaries.indexOfLast { it <= frac }
          if (idx >= weights.size) idx = weights.lastIndex
          if (idx < startWord) idx = startWord
          if (idx != last) {
            last = idx
            onWord(idx)
          }
        }
      }
      true
    }.getOrDefault(false)
  }


  /** موضع آية تناسبي داخل ملف سورة كاملة بأوزان حروف الآيات. */
  private fun surahAyahFractions(surah: Int, ayah: Int): Pair<Double, Double> {
    val basmalaWeight = if (surah == 1 || surah == 9) 0 else 19
    val weights = (1..Quran.ayahCount(surah)).map {
      Quran.ayahLetters(surah, it).coerceAtLeast(1)
    }
    val total = (basmalaWeight + weights.sum()).toDouble().coerceAtLeast(1.0)
    val before = basmalaWeight + weights.take((ayah - 1).coerceAtLeast(0)).sum()
    val start = before / total
    val end = (before + weights.getOrElse(ayah - 1) { 1 }) / total
    return start.coerceIn(0.0, 1.0) to end.coerceIn(start, 1.0)
  }

  /**
   * بث مقطع آية من ملف سورة كاملة (خالد الجليل): قفز تناسبي
   * لبداية الآية وإيقاف عند نهايتها التناسبية، بلا تنزيل السورة
   * كلها ولا كاش ضخم. التوقيت تقريبي لغياب مصدر آية-بآية.
   */
  private suspend fun playSurahSegment(
    reciter: Reciter,
    surah: Int,
    startFrac: Double,
    endFrac: Double,
    gen: Int,
    wordBoundaries: List<Double> = emptyList(),
    startWord: Int = 0,
    onWord: (Int) -> Unit = {},
    onDone: () -> Unit,
  ): Boolean {
    val url = urlsFor(reciter, surah, 1).firstOrNull() ?: return false
    return suspendCancellableCoroutine { cont ->
      val mp = MediaPlayer()
      var settled = false
      fun finish(ok: Boolean) {
        if (settled) return
        settled = true
        if (cont.isActive) cont.resume(ok)
      }
      runCatching {
        mp.setDataSource(url)
        mp.setOnPreparedListener {
          if (gen != generation) {
            runCatching { mp.release() }
            finish(false)
            return@setOnPreparedListener
          }
          val dur = mp.duration.coerceAtLeast(1)
          val startMs = (startFrac * dur - 120).toInt().coerceAtLeast(0)
          val endMs = (endFrac * dur).toInt().coerceIn(startMs + 1, dur)
          runCatching { mp.seekTo(startMs) }
          player = mp
          isPlaying = true
          if (wordBoundaries.isNotEmpty()) onWord(startWord)
          runCatching { mp.start() }
          scope.launch {
            var last = startWord
            while (gen == generation && isPlaying) {
              kotlinx.coroutines.delay(90)
              if (gen != generation || !isPlaying) break
              val pos = runCatching { mp.currentPosition }.getOrNull() ?: break
              if (pos >= endMs) {
                stop()
                onDone()
                break
              }
              if (wordBoundaries.isNotEmpty()) {
                val frac = pos.toDouble() / dur
                var idx = wordBoundaries.indexOfLast { it <= frac }
                if (idx >= wordBoundaries.size - 1) idx = wordBoundaries.size - 2
                if (idx < startWord) idx = startWord
                if (idx != last && idx >= 0) {
                  last = idx
                  onWord(idx)
                }
              }
            }
          }
          finish(true)
        }
        mp.setOnCompletionListener {
          if (gen == generation) { isPlaying = false; onDone() }
        }
        mp.setOnErrorListener { _, _, _ ->
          if (!settled) finish(false)
          else if (gen == generation) { isPlaying = false; onDone() }
          true
        }
        cont.invokeOnCancellation { runCatching { mp.release() } }
        mp.prepareAsync()
      }.onFailure { finish(false) }
    }
  }

  private fun startPlayer(source: String, gen: Int, onDone: () -> Unit): Boolean =
    runCatching {
      player = MediaPlayer().apply {
        setDataSource(source)
        setOnCompletionListener {
          if (gen == generation) { this@ReciterPlayer.isPlaying = false; onDone() }
        }
        setOnErrorListener { _, _, _ ->
          if (gen == generation) { this@ReciterPlayer.isPlaying = false; onDone() }
          true
        }
        prepare()
        start()
      }
      isPlaying = true
      true
    }.getOrDefault(false)

  /** بث: يبدأ التشغيل أول ما يجهز أول جزء، لا بعد اكتمال الملف */
  private suspend fun startPlayerAsync(
    source: String, gen: Int, onDone: () -> Unit,
  ): Boolean = suspendCancellableCoroutine { cont ->
    val mp = MediaPlayer()
    var settled = false
    fun settle(ok: Boolean) {
      if (settled) return
      settled = true
      if (ok && gen == generation) {
        player = mp
        isPlaying = true
        runCatching { mp.start() }
      } else {
        runCatching { mp.release() }
        if (player === mp) player = null
      }
      if (cont.isActive) cont.resume(ok && gen == generation)
    }
    runCatching {
      mp.setDataSource(source)
      mp.setOnPreparedListener { settle(true) }
      mp.setOnCompletionListener {
        if (gen == generation) { isPlaying = false; onDone() }
      }
      mp.setOnErrorListener { _, _, _ ->
        if (!settled) settle(false)
        else if (gen == generation) { isPlaying = false; onDone() }
        true
      }
      cont.invokeOnCancellation { runCatching { mp.release() } }
      mp.prepareAsync()
    }.onFailure { settle(false) }
  }

  fun stop() {
    generation++
    runCatching { player?.stop() }
    runCatching { player?.release() }
    player = null
    isPlaying = false
  }
}
