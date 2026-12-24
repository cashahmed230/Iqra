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
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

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
class TilawaController private constructor(private val context: Context) {
  @Volatile private var tilawa: Tilawa? = null
  @Volatile private var session: TilawaSession? = null
  private var collectJob: Job? = null
  @Volatile private var generation: Int = 0
  private val readyMutex = Mutex()
  private val sessionMutex = Mutex()

  // تجهيز واحد مشترك على مستوى العملية كلها (أحمد 1.0.57): الخروج
  // والدخول بيعمل Activity وAppState جداد لكن العملية لسه عايشة،
  // فالمحرك المجهز ما يتعملش من الأول ولا يتنزّل النموذج تاني،
  // وضغطة المايك تنضم لنفس التجهيز الجاري بدل ما تبدأ واحد جديد
  // ينافسه على نفس الكاش فيعلّق.
  private val prepareScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  @Volatile private var prepareJob: Deferred<Unit>? = null
  @Volatile private var prepareProgress: Int = 0
  private val downloadByKey = java.util.concurrent.ConcurrentHashMap<String, LongArray>()
  val preparePercent: Int get() = prepareProgress
  @Volatile private var modelCachedKnown: Boolean = false

  // حالة الميكروفون الخاص: خيط قارئ واحد طوال الجلسة
  @Volatile private var recorder: AudioRecord? = null
  @Volatile private var readerThread: Thread? = null
  @Volatile private var recording: Boolean = false
  // كتم أثناء صوت القارئ + ذيل بعد انتهائه حتى لا يلتقط صدى السماعة
  private val audioEffects = mutableListOf<android.media.audiofx.AudioEffect>()
  @Volatile private var muted: Boolean = false
  @Volatile private var muteUntilMs: Long = 0L

  val isReady: Boolean get() = tilawa != null
  val isListening: Boolean get() = recording && !muted

  /**
   * النموذج الكامل نزل واكتمل قبل كده على الجهاز؟ علامة بتتكتب
   * بعد أول تجهيز ناجح، أو ملف نموذج كامل في كاش Tilawa نفسه
   * (noBackupFilesDir/tilawa) بلا ملف .part ناقص. بيها صفحة
   * الإقلاع ما تعيدش عرض التحميل كل دخول والمحرك يجهز في
   * الخلفية من الكاش بلا نت.
   */
  val modelCached: Boolean
    get() {
      if (modelCachedKnown || tilawa != null) return true
      // كشف مضبوط بأحجام ملفات المكتبة نفسها (1.0.58): النموذج
      // الكامل + المرجع + المحقق بأحجامها بالبايت. علامة الجاهزية
      // لوحدها ما تقولش محفوظ لو الملفات اتمسحت، وملف .part
      // عالق لأي ملف تاني ما يبوّظش كاش سليم ولا يعيد التحميل.
      val cached = runCatching {
        val dir = File(context.noBackupFilesDir, "tilawa")
        if (!dir.isDirectory) return@runCatching false
        val sizes = dir.walkTopDown()
          .filter { it.isFile && !it.name.endsWith(".part") }
          .map { it.length() }.toSet()
        EXPECTED_CACHE_BYTES.all { it in sizes }
      }.getOrDefault(false)
      if (cached) modelCachedKnown = true
      return cached
    }

  private fun readyMarker(): File =
    File(context.noBackupFilesDir, "tilawa_full_ready.marker")

  /** أول مرة بينزّل النموذج الخفيف والمرجع (حوالي 33 ميجا) وبعدين من الكاش.
   *  محمي بقفل: استدعاءان متزامنان (تجهيز خلفي + بدء جلسة) لا ينشئان محركين. */
  suspend fun ensureReady(onProgress: (String) -> Unit) =
    ensureReadyPercent { pct -> onProgress("بنجهز محرك التلاوة… $pct%") }

  suspend fun ensureReadyPercent(onProgress: (Int) -> Unit) {
    if (tilawa != null) {
      onProgress(100)
      return
    }
    // تجهيز مشترك واحد للعملية كلها: إقلاع الخلفية وضغطة المايك
    // وأي Activity جديدة بعد خروج ودخول بينضموا لنفس الشغلانة،
    // وإلغاء أي مستنّي فيهم ما يلغيّش التجهيز نفسه ولا يبدأ غيره.
    val job = synchronized(this) {
      prepareJob?.takeIf { !it.isCompleted } ?: prepareScope.async {
        prepareOnce()
      }.also { prepareJob = it }
    }
    try {
      while (!job.isCompleted) {
        onProgress(prepareProgress)
        delay(100L)
      }
      job.await()
    } catch (e: Exception) {
      // فشل حقيقي: نفضّي الشغلانة عشان ضغطة جاية تعيد المحاولة،
      // لكن إلغاء المستنّي (إيقاف الجلسة) ما يمسش تجهيز شغال.
      if (e !is kotlinx.coroutines.CancellationException) {
        synchronized(this) { if (prepareJob === job) prepareJob = null }
      }
      throw e
    }
    onProgress(100)
  }

  private suspend fun prepareOnce() {
    if (tilawa != null) {
      prepareProgress = 100
      return
    }
    // التهيئة Native/تنزيل النموذج على خيط خلفي دائمًا، والواجهة
    // حية والتقدم ظاهر. علامة SafeBoot قبل دخول Native كما هي.
    downloadByKey.clear()
    prepareProgress = 0
    withContext(Dispatchers.Default) {
      readyMutex.withLock {
        if (tilawa != null) return@withLock
        // علامة SafeBoot لتحميل Native بعد اكتمال النموذج بس،
        // مش لتنزيل أول مرة الطويل فالخروج في النص ما يتعاملش
        // كانهيار Native ويعطّل التجهيز اللي بعده
        val markNative = modelCached
        if (markNative) SafeBoot.beginNative(context, "tilawa")
        try {
          // النموذج الكبير وحده بطلب أحمد الصريح (1.0.33) يفضل زي
          // ما هو. المحفوظ على الجهاز بيفتح من الكاش بلا تنزيل،
          // والتنزيل أول مرة بس لحد ما العلامة تتكتب بعد النجاح.
          try {
            tilawa = Tilawa.create(
              context.applicationContext,
              TilawaOptions(
                tier = "full",
                providers = listOf("cpu"),
                telemetry = false,
                onProgress = { p ->
                  // تقدم موزون بالبايتات عبر الملفات التلاتة، وبيتصفّر
                  // مع كل محاولة فما يقفش ثابت عند نسبة قديمة (1.0.58)
                  if (p.total > 0) {
                    downloadByKey[p.key] = longArrayOf(p.loaded, p.total)
                    val loaded = downloadByKey.values.sumOf { it[0] }
                    val total = downloadByKey.values.sumOf { it[1] }
                    if (total > 0) {
                      prepareProgress =
                        (loaded * 100 / total).toInt().coerceIn(0, 100)
                    }
                  }
                },
              ),
            )
            prepareProgress = 100
            modelCachedKnown = true
            runCatching {
              readyMarker().parentFile?.mkdirs()
              readyMarker().writeText("full")
            }
          } catch (e: Exception) {
            tilawa = null
            prepareProgress = 0
            // علامة جاهزية بلا كاش فعلي ما تقولش جاهز تاني:
            // الدخول الجاي يعرض التنزيل الحقيقي لحد ما يثبت
            // فشل شبكة/تحميل ما يمسحش علامة كاش سليم فعلًا؛
            // العلامة تتمسح بس لو الملفات نفسها مش مكتملة
            modelCachedKnown = false
            if (!modelCached) runCatching { readyMarker().delete() }
            throw e
          }
        } finally {
          if (markNative) SafeBoot.endNative(context, "tilawa")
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
  ): Boolean = sessionMutex.withLock {
    val engine = tilawa ?: run { onError(""); return@withLock false }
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
      return@withLock false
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
    val started = startRecorder(s, gen, onError)
    if (!started) stopSession()
    started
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
      synchronized(audioEffects) {
        if (AutomaticGainControl.isAvailable()) {
          AutomaticGainControl.create(rec.audioSessionId)?.also {
            it.enabled = true; audioEffects.add(it)
          }
        }
        if (NoiseSuppressor.isAvailable()) {
          NoiseSuppressor.create(rec.audioSessionId)?.also {
            it.enabled = true; audioEffects.add(it)
          }
        }
        if (AcousticEchoCanceler.isAvailable()) {
          AcousticEchoCanceler.create(rec.audioSessionId)?.also {
            it.enabled = true; audioEffects.add(it)
          }
        }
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
          // خطأ قراءة عابر ما يبقاش حلقة مشغولة تاكل المعالج
          // وتعلّق الجلسة؛ نهدى لحظة ونكمل على نفس المسجل
          runCatching { Thread.sleep(10L) }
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
    synchronized(audioEffects) {
      audioEffects.forEach { runCatching { it.release() } }
      audioEffects.clear()
    }
    // خيط القارئ يموت فورًا فلا يفضل الميكروفون شغال لوحده (1.0.28)،
    // ونستنى انضمامه بمهلة قصيرة فما يتسربش خيط لكل جلسة (1.0.58)
    if (thread != null && thread !== Thread.currentThread()) {
      thread.interrupt()
      runCatching { thread.join(300L) }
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
    prepareProgress = 0
    synchronized(this) { prepareJob = null }
    synchronized(Companion) { if (sharedInstance === this) sharedInstance = null }
  }

  companion object {
    private const val SAMPLE_RATE = 16_000
    private const val FRAME_SAMPLES = 800 // 50ms في الإطار
    private const val RESUME_TAIL_MS = 400L
    // أحجام ملفات Tilawa 2.5.1 الكاملة بالبايت من سجل المكتبة نفسه:
    // النموذج الكامل، مرجع ref-v3، والمحقق
    private val EXPECTED_CACHE_BYTES =
      listOf(68_114_094L, 8_517_268L, 2_293_351L)

    @Volatile private var sharedInstance: TilawaController? = null

    /**
     * متحكم واحد لعمر العملية كلها (أحمد 1.0.57): قبل كده كل
     * Activity جديدة بعد خروج ودخول كانت تعمل AppState ومتحكم
     * جديدين فيجهز المحرك من الأول رغم إن القديم لسه عايش في نفس
     * العملية ومش متخلص منه، فيتنافسوا ويبان المايك معلّق وبيحمل
     * كل مرة. دلوقتي نفس المحرك المجهز يفضل زي ما هو.
     */
    fun shared(context: Context): TilawaController =
      sharedInstance ?: synchronized(this) {
        sharedInstance ?: TilawaController(context.applicationContext)
          .also { sharedInstance = it }
      }
  }
}
