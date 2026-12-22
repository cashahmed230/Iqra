package com.iqra.app.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import dev.tilawa.Passage
import dev.tilawa.SessionPolicy
import dev.tilawa.Tilawa
import dev.tilawa.TilawaEvent
import dev.tilawa.TilawaOptions
import dev.tilawa.TilawaSession
import com.iqra.app.data.SafeBoot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * تحقق صوتي بمحرك Tilawa الرسمي (نفس أدوات مشكاة) على الجهاز.
 * جلسة Memorization مستمرة على مقطع كامل، تتبع كلمة كلمة.
 *
 * الميكروفون AudioRecord خاص بنا طوال الجلسة (16kHz أحادي PCM16، نفس
 * إعدادات Microphone الداخلي في المكتبة) ونغذّي الجلسة بـpushAudio.
 * سبب عدم استخدام session.listen()/Microphone: إيقافه يستدعي
 * session.end() فينهي الجلسة نهائيًا، والاستئناف بعد سماع القارئ على
 * جلسة منتهية ميت. هنا كتم السماع = رمي الإطارات فقط، والجلسة والبوابة
 * والموضع يفضلون كما هم، والاستئناف فوري بعد انتهاء الصوت أو إيقافه
 * يدويًا دون إعادة جلسة ودون أي ضغط إضافي.
 */
class TilawaController(private val context: Context) {
  private var tilawa: Tilawa? = null
  private var session: TilawaSession? = null
  private var collectJob: Job? = null
  private var generation: Int = 0
  private val readyMutex = Mutex()

  // حالة الميكروفون الخاص: خيط قارئ واحد طوال الجلسة
  @Volatile private var recorder: AudioRecord? = null
  @Volatile private var readerThread: Thread? = null
  @Volatile private var recording: Boolean = false
  // كتم أثناء صوت القارئ + ذيل بعد انتهائه حتى لا يلتقط صدى السماعة
  @Volatile private var muted: Boolean = false
  @Volatile private var muteUntilMs: Long = 0L

  val isReady: Boolean get() = tilawa != null
  val isListening: Boolean get() = recording && !muted

  /** أول مرة بينزّل النموذج الخفيف والمرجع (حوالي 33 ميجا) وبعدين من الكاش.
   *  محمي بقفل: استدعاءان متزامنان (تجهيز خلفي + بدء جلسة) لا ينشئان محركين. */
  suspend fun ensureReady(onProgress: (String) -> Unit) =
    ensureReadyPercent { pct -> onProgress("بنجهز محرك التلاوة… $pct%") }

  suspend fun ensureReadyPercent(onProgress: (Int) -> Unit) {
    if (tilawa != null) {
      onProgress(100)
      return
    }
    // التهيئة Native/تنزيل النموذج على خيط خلفي دائمًا: في 1.0.17
    // بقت عند ضغطة الميكروفون لكنها كانت بتتنفذ على خيط الواجهة
    // فتجمد الشاشة ولا حاجة تتحرك. هنا الواجهة حية والتقدم ظاهر.
    withContext(Dispatchers.Default) {
      readyMutex.withLock {
        if (tilawa != null) return@withLock
        // علامة قبل دخول Native: لو ماتت العملية جواه، الإقلاع الجاي
        // يعرف ولا يعيد المحاولة تلقائيًا. CPU فقط: NNAPI على سامسونج
        // اقتصادي مصدر كراش Native ودرايفرات، وlite أصلًا أسرع من
        // الزمن الحقيقي بكتير على خيط واحد.
        SafeBoot.beginNative(context, "tilawa")
        try {
          // رجوع للخفيف اللي كان شغال (أحمد 1.0.28): الكامل ~68MB
          // ما كملش تجهيزه على موبايله فالميكروفون مات خالص، وlite
          // أصلًا أدق على صوت الموبايل في اختبارات Tilawa نفسها
          // (82.9% مقابل 81.4%) ومحمل عنده من قبل فيشتغل فورًا.
          // محاولتان: فشل تنزيل/فتح عابر ما يقتلش الميكروفون.
          var lastError: Exception? = null
          for (attempt in 1..2) {
            try {
              tilawa = Tilawa.create(
                context.applicationContext,
                TilawaOptions(
                  tier = "full",
                  providers = listOf("cpu"),
                  telemetry = false,
                  onProgress = { p ->
                    val pct = if (p.total > 0) {
                      (p.loaded * 100 / p.total).toInt().coerceIn(0, 100)
                    } else 0
                    onProgress(pct)
                  },
                ),
              )
              lastError = null
              break
            } catch (e: Exception) {
              tilawa = null
              lastError = e
              if (attempt == 1) Thread.sleep(600)
            }
          }
          lastError?.let { throw it }
        } finally {
          SafeBoot.endNative(context, "tilawa")
        }
      }
    }
  }

  /** جلسة مستمرة على مقطع كامل من سورة واحدة (من آية لآية) بضغطة واحدة */
  suspend fun startPassage(
    scope: CoroutineScope,
    surah: Int,
    fromAyah: Int,
    toAyah: Int,
    onPosition: (event: TilawaEvent.Position) -> Unit,
    onChecker: (event: TilawaEvent.Checker) -> Unit,
    onError: (String) -> Unit,
  ): Boolean {
    val engine = tilawa ?: run { onError(""); return false }
    stopSession()
    val gen = generation
    val s = withContext(Dispatchers.Default) { engine.startMemorization(
      Passage(surah = surah, fromAyah = fromAyah, toAyah = toAyah),
      SessionPolicy(
        // حساسية تتبع أعلى في الدوشة/الصوت الواطي؛ البوابة الصارمة
        // هي اللي تحمي التقدم، لا عتبة المحرك وحدها.
        confirm = SessionPolicy.Confirm.AfterNextWord,
        minConfidence = 0.6,
        countSelfCorrections = false,
        // الصرامة في حروف الكلمة فقط: بدائل الحروف، بلا تشكيل/شدة/مد/غنة.
        // Pronunciation مطفي (فريق البحث): حمل وإنذارات كاذبة،
        // وبوابتنا حروف الكلمة بلا تجويد.
        pronunciation = SessionPolicy.Pronunciation.Only(emptyList()),
      ),
    ) }
    if (gen != generation) {
      runCatching { s.dispose() }
      return false
    }
    session = s
    muted = false
    muteUntilMs = 0L
    collectJob = scope.launch(Dispatchers.Default) {
      try {
        s.events.collect { event ->
          if (gen != generation) return@collect
          when (event) {
            is TilawaEvent.Position -> onPosition(event)
            is TilawaEvent.Checker -> onChecker(event)
            else -> {}
          }
        }
      } catch (e: Exception) {
        if (gen == generation) onError("حصلت مشكلة في محرك التلاوة، جرّب تاني")
      }
    }
    return startRecorder(s, gen, onError)
  }

  @SuppressLint("MissingPermission") // الإذن يُطلب ويُتحقق منه في الشاشة قبل البدء
  private fun startRecorder(
    s: TilawaSession,
    gen: Int,
    onError: (String) -> Unit,
  ): Boolean {
    val minBuffer = AudioRecord.getMinBufferSize(
      SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
    )
    val rec = AudioRecord(
      MediaRecorder.AudioSource.VOICE_RECOGNITION,
      SAMPLE_RATE,
      AudioFormat.CHANNEL_IN_MONO,
      AudioFormat.ENCODING_PCM_16BIT,
      maxOf(minBuffer, SAMPLE_RATE),
    )
    if (rec.state != AudioRecord.STATE_INITIALIZED) {
      runCatching { rec.release() }
      onError("معرفناش نشغّل الميكروفون، اتأكد من إذن الميكروفون وحاول تاني")
      return false
    }
    recorder = rec
    // مؤثرات الجهاز لو متاحة: كسب تلقائي وكتم ضوضاء وصدى، فوق
    // معالجتنا الخاصة MicGain للصوت الواطي (أحمد 1.0.29)
    runCatching {
      if (AutomaticGainControl.isAvailable()) {
        AutomaticGainControl.create(rec.audioSessionId)?.enabled = true
      }
      if (NoiseSuppressor.isAvailable()) {
        NoiseSuppressor.create(rec.audioSessionId)?.enabled = true
      }
      if (AcousticEchoCanceler.isAvailable()) {
        AcousticEchoCanceler.create(rec.audioSessionId)?.enabled = true
      }
    }
    recording = true
    runCatching { rec.startRecording() }.onFailure {
      recording = false
      onError("معرفناش نشغّل الميكروفون، اتأكد من إذن الميكروفون وحاول تاني")
      return false
    }
    if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
      recording = false; runCatching { rec.release() }; recorder = null
      onError("معرفناش نشغّل الميكروفون، اتأكد من إذن الميكروفون وحاول تاني")
      return false
    }
    readerThread = Thread({
      val shorts = ShortArray(FRAME_SAMPLES)
      val micGain = MicGain()
      while (recording && gen == generation) {
        val read = runCatching { rec.read(shorts, 0, shorts.size) }.getOrDefault(-1)
        if (read <= 0) {
          if (!recording) break
          continue
        }
        // أثناء صوت القارئ وذيله: الإطارات تُرمى ولا تصل للمحرك أبدًا،
        // فلا يُحسب صوت القارئ قراءة، والجلسة تفضل حية في مكانها.
        if (muted || System.currentTimeMillis() < muteUntilMs) continue
        val floats = micGain.process(shorts, read)
        // pushAudio بالترتيب من خيط واحد: ضغط خلفي طبيعي بلا إعادة ترتيب
        runCatching { runBlocking { s.pushAudio(floats, SAMPLE_RATE) } }
      }
    }, "iqra-microphone").apply {
      isDaemon = true
      start()
    }
    return true
  }

  private fun stopRecorder() {
    recording = false
    val rec = recorder
    recorder = null
    val thread = readerThread
    readerThread = null
    runCatching { rec?.stop() }
    runCatching { rec?.release() }
    // خيط القارئ يموت فورًا فلا يفضل الميكروفون شغال لوحده (1.0.28)
    if (thread != null && thread !== Thread.currentThread()) {
      thread.interrupt()
    }
  }

  /**
   * كتم التعرف أثناء سماع صوت القارئ: علم تزامني فوري، الميكروفون
   * والجلسة شغالين والإطارات تُرمى فقط. لا session.end ولا إعادة جلسة.
   */
  fun pauseListening() {
    muted = true
  }

  /** استئناف فوري على نفس الجلسة، مع ذيل كتم 400ms لصدى آخر الصوت */
  fun resumeListening() {
    muteUntilMs = System.currentTimeMillis() + RESUME_TAIL_MS
    muted = false
  }

  /** يوقف الميكروفون ويرجع قائمة الأخطاء المؤكدة */
  suspend fun finish(): List<TilawaEvent.Checker> {
    val s = session ?: return emptyList()
    stopRecorder()
    // إنهاء الجلسة هنا فقط (إيقاف يدوي للقراءة) لتفريغ آخر الأحداث،
    // ثم الأخطاء النهائية قبل التخلص منها.
    runCatching { s.end() }
    val mistakes = runCatching { s.mistakes() }.getOrDefault(emptyList())
    stopSession()
    return mistakes
  }

  fun stopSession() {
    generation++
    collectJob?.cancel()
    collectJob = null
    stopRecorder()
    muted = false
    muteUntilMs = 0L
    runCatching { session?.dispose() }
    session = null
  }

  suspend fun dispose() {
    stopSession()
    runCatching { tilawa?.dispose() }
    tilawa = null
  }

  companion object {
    private const val SAMPLE_RATE = 16_000
    private const val FRAME_SAMPLES = 800 // 50ms في الإطار
    private const val RESUME_TAIL_MS = 400L
  }
}
