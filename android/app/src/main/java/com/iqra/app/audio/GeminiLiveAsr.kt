package com.iqra.app.audio

import android.content.Context
import android.util.Log
import dev.tilawa.TilawaEvent
import dev.tilawa.WordRef
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.math.roundToInt

/**
 * محرك رقم ٤: مساعد Gemini اختياري بمفتاح المستخدم نفسه.
 *
 * الموديل: gemini-transcribe-live-1، موديل التفريغ الصوتي
 * المباشر الرسمي في Gemini Live API (نص بس راجع، مفيش صوت
 * متولد راجع يستهلك نت). ده أخف اختيار Live رسمي لشغلنا:
 * مفيش موديل Flash-Lite في Live API، والموديلات الحوارية
 * (native audio) بترجع صوت 24kHz وبتكلف وبتستهلك أكتر بكتير
 * من غير ما تدينا ثقة كلمة زيادة.
 * المصدر الرسمي:
 * https://docs.cloud.google.com/gemini/platform/models/live-api
 * https://docs.cloud.google.com/gemini/platform/models/gemini/transcribe-1
 *
 * حدود الأمان (شوف GeminiTranscriptGate للتفاصيل):
 * - الاتصال WebSocket رسمي لجوجل مباشرة بمفتاح المستخدم في
 *   هيدر x-goog-api-key؛ مفيش مفتاح مدمج ولا guest ولا خادم
 *   وسيط بتاعنا، والمفتاح ما بيعديش على خادم «إقرأ».
 * - الصوت اللي بيتبعت هو نفس PCM بعد VAD المحلي: السكوت
 *   الطويل ما بيتبعتش أصلًا توفيرًا للنت، والكتم وقت صوت
 *   الشيخ بيوقف الإرسال زي المحركات المحلية بالضبط.
 * - ما بنبعتش الكلمات المتوقعة للنموذج بأي شكل، فمفيش
 *   إكمال متوقع. التفريغ النهائي بس، تسلسل من الكلمة
 *   الحالية، كلمتين على الأقل، صوت حقيقي كفاية، وتأييد
 *   محلي إلزامي قبل ما الحدث يوصل StrictReadingGate.
 * - أي فشل (نت/مفتاح/حصة) صامت: الجلسة تكمل بمحرك رقم ١
 *   المحلي زي ما هي، بلا رسائل طايرة وبلا خروج من القراءة.
 */
class GeminiLiveAsr(context: Context) {
  private val keyStore = GeminiKeyStore(context)

  val hasKey: Boolean get() = keyStore.hasKey

  @Volatile var lastError: String = ""
    private set

  @Volatile private var running = false
  @Volatile private var generation = -1
  @Volatile private var socket: SSLSocket? = null
  @Volatile private var output: OutputStream? = null
  @Volatile private var setupDone = false
  @Volatile private var sessionHandle: String? = null
  @Volatile private var sampleRate = SAMPLE_RATE

  private var expected: () -> List<ExpectedWord> = { emptyList() }
  private var isMuted: () -> Boolean = { false }
  private var onPosition: ((TilawaEvent.Position) -> Unit)? = null
  private val corroborator = GeminiCorroborator()

  // طابور صوت محدود بين دافع المايك وخيط الإرسال: دافع
  // المايك ما يستناش النت أبدًا، ولو النت بطيء أقدم صوت
  // يترمي بدل ما يتراكم ويوصل متأخر ملوش معنى.
  private sealed interface Outbound {
    data class Audio(val pcm: ByteArray) : Outbound
    data object Flush : Outbound
  }

  private val outbound = ArrayBlockingQueue<Outbound>(MAX_QUEUED_CHUNKS)
  private var senderThread: Thread? = null
  private var readerThread: Thread? = null

  @Volatile private var voicedSinceFinalMs = 0L
  @Volatile private var lastFinalAtMs = 0L
  private val sendLock = Any()

  fun saveKey(rawKey: String): Boolean {
    val ok = keyStore.save(rawKey)
    if (ok) lastError = ""
    return ok
  }

  fun clearKey() {
    stop()
    keyStore.clear()
    lastError = ""
  }

  fun start(
    gen: Int,
    expectedWords: () -> List<ExpectedWord>,
    muted: () -> Boolean,
    onPos: (TilawaEvent.Position) -> Unit,
  ) {
    stop()
    if (!keyStore.hasKey) {
      lastError = "مفيش مفتاح Gemini محفوظ على الجهاز"
      return
    }
    generation = gen
    expected = expectedWords
    isMuted = muted
    onPosition = onPos
    corroborator.clear()
    voicedSinceFinalMs = 0L
    lastFinalAtMs = 0L
    sessionHandle = null
    lastError = ""
    running = true
    senderThread = Thread({ senderLoop(gen) }, "iqra-gemini-sender")
      .apply { isDaemon = true; start() }
    readerThread = Thread({ connectionLoop(gen) }, "iqra-gemini-reader")
      .apply { isDaemon = true; start() }
  }

  fun stop() {
    running = false
    generation = -1
    onPosition = null
    corroborator.clear()
    outbound.clear()
    closeSocket()
    senderThread?.interrupt()
    readerThread?.interrupt()
    senderThread = null
    readerThread = null
  }

  val isRunning: Boolean get() = running

  /**
   * نفس PCM اللي رايح للمحركات المحلية، من غير مايك تاني.
   * بيتنادى من خيط دافع المايك فلازم يرجع فورًا.
   */
  fun accept(samples: FloatArray, speech: Boolean, gen: Int, rate: Int) {
    if (!running || gen != generation || samples.isEmpty()) return
    if (!speech || isMuted()) return
    if (rate > 0) sampleRate = rate
    val pcm = ByteArray(samples.size * 2)
    for (i in samples.indices) {
      val v = (samples[i].coerceIn(-1f, 1f) * 32767f).roundToInt()
      pcm[i * 2] = (v and 0xFF).toByte()
      pcm[i * 2 + 1] = (v shr 8 and 0xFF).toByte()
    }
    voicedSinceFinalMs = (voicedSinceFinalMs +
      samples.size * 1000L / sampleRate).coerceAtMost(20_000L)
    if (!outbound.offer(Outbound.Audio(pcm))) {
      outbound.poll() // أقدم حتة تترمي، الصوت القديم ملوش قيمة
      outbound.offer(Outbound.Audio(pcm))
    }
  }

  /** تفريغ فوري عند كتم صوت الشيخ عشان آخر كلام يتفهم. */
  fun flush() {
    if (running) outbound.offer(Outbound.Flush)
  }

  /**
   * حدث موضع محلي أكّد نهاية معينة؛ لو بيحرر مرشح Gemini
   * معلّق، المرشح يطلع على نفس بوابة القراءة زي أي حدث.
   */
  fun noteLocalPosition(event: TilawaEvent.Position) {
    if (!running) return
    // أي نهاية مرشحة محلية ممكن تأيّد؛ أول تحرير يكفي مرة واحدة.
    val ends = (event.observed.map { it.word } +
      listOfNotNull(event.expected)).distinct()
    for (end in ends) {
      val released = corroborator.onLocalConfirmed(
        end.surah, end.ayah, end.word, System.currentTimeMillis(),
      )
      if (released != null) {
        emit(released)
        return
      }
    }
  }

  private fun emit(candidate: GeminiCandidate) {
    val first = candidate.first
    val last = candidate.last
    val firstRef = WordRef(first.surah, first.ayah, first.word)
    val lastRef = WordRef(last.surah, last.ayah, last.word)
    // ثقة/ PER هنا مش قياس من النموذج (هو ما بيديش ثقة كلمة)؛
    // دي قيم عبور البوابة بعد ما عدّينا قواعدنا الأصرم:
    // نهائي + تسلسل + كلمتين + صوت حقيقي + تأييد محلي.
    onPosition?.invoke(
      TilawaEvent.Position(
        timeMs = System.currentTimeMillis(),
        referenceVersion = "gemini-transcribe-live-1-assist",
        state = "locked",
        expected = lastRef,
        observed = listOf(
          TilawaEvent.Candidate(
            word = lastRef,
            spanStart = firstRef,
            spanEnd = lastRef,
            confidence = 0.9,
            cost = 0.1,
            per = 0.1,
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
  }

  // ---------- الإرسال ----------

  private fun senderLoop(gen: Int) {
    val pending = java.io.ByteArrayOutputStream()
    var lastSentAtMs = System.currentTimeMillis()
    while (running && gen == generation) {
      try {
        val item = outbound.poll(120L, TimeUnit.MILLISECONDS)
        when (item) {
          is Outbound.Audio -> {
            pending.write(item.pcm)
            if (pending.size() >= CHUNK_BYTES) {
              if (sendAudio(pending.toByteArray())) {
                lastSentAtMs = System.currentTimeMillis()
              }
              pending.reset()
            }
          }
          Outbound.Flush -> {
            if (pending.size() > 0) {
              sendAudio(pending.toByteArray())
              pending.reset()
            }
            sendJson(
              JSONObject().put(
                "realtimeInput",
                JSONObject().put("audioStreamEnd", true),
              ).toString(),
            )
            lastSentAtMs = System.currentTimeMillis()
          }
          null -> {
            if (pending.size() > 0) {
              if (sendAudio(pending.toByteArray())) {
                lastSentAtMs = System.currentTimeMillis()
              }
              pending.reset()
            } else if (setupDone &&
              System.currentTimeMillis() - lastSentAtMs > PING_IDLE_MS
            ) {
              // بينج خفيف يخلي الاتصال عايش في السكوت الطويل
              // من غير ما نبعت صوت سكوت يستهلك نت وحصة.
              sendFrame(
                GeminiWebSocketCodec.OP_PING,
                ByteArray(0),
              )
              lastSentAtMs = System.currentTimeMillis()
            }
          }
        }
      } catch (_: InterruptedException) {
        return
      } catch (t: Throwable) {
        Log.w("IqraGemini", "sender failed", t)
        Thread.sleep(500L)
      }
    }
  }

  private fun sendAudio(pcm: ByteArray): Boolean {
    if (!setupDone || isMuted()) return false
    val json = JSONObject().put(
      "realtimeInput",
      JSONObject().put(
        "audio",
        JSONObject()
          .put("data", GeminiWebSocketCodec.base64Encode(pcm))
          .put("mimeType", "audio/pcm;rate=$sampleRate"),
      ),
    ).toString()
    return sendJson(json)
  }

  private fun sendJson(text: String): Boolean =
    sendFrame(
      GeminiWebSocketCodec.OP_TEXT,
      text.toByteArray(Charsets.UTF_8),
    )

  private fun sendFrame(opcode: Int, payload: ByteArray): Boolean {
    val out = output ?: return false
    return synchronized(sendLock) {
      runCatching {
        out.write(GeminiWebSocketCodec.encodeFrame(opcode, payload))
        out.flush()
        true
      }.getOrDefault(false)
    }
  }

  // ---------- الاتصال والاستقبال ----------

  private fun connectionLoop(gen: Int) {
    var attempt = 0
    while (running && gen == generation) {
      val startedAtMs = System.currentTimeMillis()
      try {
        connectOnce(gen)
        attempt = 0
      } catch (_: InterruptedException) {
        return
      } catch (t: Throwable) {
        if (!running || gen != generation) return
        // فشل Gemini ما يكسرش الجلسة: المحلي شغال، وإحنا
        // نحاول تاني بهدوء بحد أقصى، وبعدها نسكت لآخر الجلسة.
        // اتصال عاش دقيقة على الأقل (منه قفل حد ١٠ دقايق)
        // مش فشل متكرر؛ عدّاد المحاولات يتصفر.
        attempt = if (System.currentTimeMillis() - startedAtMs > 60_000L) {
          1
        } else {
          attempt + 1
        }
        lastError = "معرفناش نوصل لـGemini، المحركات المحلية شغالة"
        Log.w("IqraGemini", "connection failed attempt=$attempt", t)
        if (attempt >= MAX_RECONNECTS) return
        Thread.sleep((1_000L shl (attempt - 1)).coerceAtMost(8_000L))
      } finally {
        setupDone = false
        closeSocket()
      }
    }
  }

  private fun connectOnce(gen: Int) {
    val apiKey = keyStore.load()
      ?: throw IllegalStateException("gemini key unavailable")
    val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
    val ssl = factory.createSocket() as SSLSocket
    socket = ssl
    ssl.connect(InetSocketAddress(HOST, 443), CONNECT_TIMEOUT_MS)
    ssl.soTimeout = 0
    ssl.keepAlive = true
    ssl.sslParameters = SSLParameters().apply {
      endpointIdentificationAlgorithm = "HTTPS"
      serverNames = listOf(javax.net.ssl.SNIHostName(HOST))
    }
    ssl.startHandshake()
    val out = ssl.outputStream
    output = out
    val input = BufferedInputStream(ssl.inputStream)

    // مصافحة WebSocket رسمية، والمفتاح في هيدر مش في الرابط
    // عشان ما يظهرش في أي لوج روابط.
    val clientKey = GeminiWebSocketCodec.newClientKey()
    val handshake = buildString {
      append("GET $PATH HTTP/1.1\r\n")
      append("Host: $HOST\r\n")
      append("Upgrade: websocket\r\n")
      append("Connection: Upgrade\r\n")
      append("Sec-WebSocket-Key: $clientKey\r\n")
      append("Sec-WebSocket-Version: 13\r\n")
      append("x-goog-api-key: $apiKey\r\n")
      append("\r\n")
    }
    synchronized(sendLock) {
      out.write(handshake.toByteArray(Charsets.US_ASCII))
      out.flush()
    }
    val headers = readHttpHeaders(input)
    check(headers.startsWith("HTTP/1.1 101")) {
      "gemini websocket upgrade refused"
    }
    check(
      headers.contains(
        GeminiWebSocketCodec.expectedAccept(clientKey),
        ignoreCase = true,
      ),
    ) { "gemini websocket accept mismatch" }

    check(sendJson(setupJson())) { "gemini setup send failed" }

    val decoder = GeminiWsDecoder()
    val buffer = ByteArray(16_384)
    while (running && gen == generation) {
      val read = input.read(buffer)
      if (read < 0) throw IllegalStateException("gemini socket closed")
      if (read == 0) continue
      for (event in decoder.feed(buffer, read)) {
        when (event) {
          is GeminiWsEvent.Ping ->
            sendFrame(GeminiWebSocketCodec.OP_PONG, event.payload)
          is GeminiWsEvent.Pong -> Unit
          is GeminiWsEvent.Close -> {
            // قفل من الخادم (منه حد الجلسة ١٠ دقايق): نرجع
            // لحلقة إعادة الاتصال بهدوء، والمحلي ما يتأثرش.
            throw IllegalStateException("gemini closed ${event.code}")
          }
          is GeminiWsEvent.Text -> handleServerMessage(event.text, gen)
        }
      }
    }
  }

  private fun setupJson(): String {
    val setup = JSONObject()
      .put("model", "models/$MODEL")
      .put(
        "generationConfig",
        JSONObject().put(
          "responseModalities",
          JSONArray().put("TEXT"),
        ),
      )
      // عربي مصر هو اختيار العربي الوحيد المعلن للموديل ده؛
      // التفريغ حرفي VERBATIM الافتراضي، بلا SMART اللي
      // بيحرر ويلخص، وبلا أي كلمات متوقعة أو مفردات موجهة.
      .put(
        "inputAudioTranscription",
        JSONObject()
          .put("languageCodes", JSONArray().put("ar-EG"))
          .put("mode", "VERBATIM"),
      )
      .put(
        "realtimeInputConfig",
        JSONObject().put(
          "automaticActivityDetection",
          JSONObject()
            .put("disabled", false)
            .put("startOfSpeechSensitivity", "START_SENSITIVITY_LOW")
            .put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
            .put("prefixPaddingMs", 200)
            .put("silenceDurationMs", 500),
        ),
      )
    sessionHandle?.let { handle ->
      setup.put(
        "sessionResumption",
        JSONObject().put("handle", handle).put("transparent", true),
      )
    }
    return JSONObject().put("setup", setup).toString()
  }

  private fun handleServerMessage(text: String, gen: Int) {
    if (gen != generation || !running) return
    val root = runCatching { JSONObject(text) }.getOrNull() ?: return
    if (root.has("setupComplete")) {
      setupDone = true
      voicedSinceFinalMs = 0L
      lastError = ""
      return
    }
    root.optJSONObject("sessionResumptionUpdate")?.let { update ->
      if (update.optBoolean("resumable")) {
        update.optString("newHandle").takeIf { it.isNotBlank() }
          ?.let { sessionHandle = it }
      }
      return
    }
    if (root.has("goAway")) {
      // الخادم هيقفل قريب (حد ١٠ دقايق): نقفل إحنا ونعيد
      // الاتصال بمقبض الاستئناف من حلقة الاتصال.
      closeSocket()
      return
    }
    val content = root.optJSONObject("serverContent") ?: return
    // المؤقت بيتراجع وبيتغير: ما يحرّكش تقدم ولا جواهر أبدًا.
    val finalText = content.optJSONObject("inputTranscription")
      ?.optString("text")?.trim().orEmpty()
    if (finalText.isBlank() || isMuted()) return
    val now = System.currentTimeMillis()
    val voiced = voicedSinceFinalMs
    voicedSinceFinalMs = 0L
    lastFinalAtMs = now
    val exp = runCatching { expected() }.getOrDefault(emptyList())
    val count = GeminiTranscriptGate.acceptedCount(finalText, exp, voiced)
    if (count <= 0) return
    val candidate = GeminiCandidate(exp, count, now)
    val released = corroborator.onGeminiCandidate(candidate, now)
    if (released != null && gen == generation && running) emit(released)
  }

  private fun readHttpHeaders(input: BufferedInputStream): String {
    val out = java.io.ByteArrayOutputStream()
    var matched = 0
    val end = byteArrayOf(13, 10, 13, 10)
    while (out.size() < MAX_HEADER_BYTES) {
      val b = input.read()
      if (b < 0) break
      out.write(b)
      matched = if (b.toByte() == end[matched]) matched + 1 else 0
      if (matched == end.size) break
    }
    return out.toString(Charsets.US_ASCII.name())
  }

  private fun closeSocket() {
    setupDone = false
    val ssl = socket
    socket = null
    output = null
    runCatching { ssl?.close() }
  }

  companion object {
    const val MODEL = "gemini-transcribe-live-1"
    private const val HOST = "generativelanguage.googleapis.com"
    private const val PATH =
      "/ws/google.ai.generativelanguage.v1beta." +
        "GenerativeService.BidiGenerateContent"
    private const val SAMPLE_RATE = 16_000
    private const val CHUNK_BYTES = 3_200 // ١٠٠ms صوت 16kHz PCM16
    private const val MAX_QUEUED_CHUNKS = 120
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val PING_IDLE_MS = 25_000L
    private const val MAX_RECONNECTS = 5
    private const val MAX_HEADER_BYTES = 16_384
  }
}
