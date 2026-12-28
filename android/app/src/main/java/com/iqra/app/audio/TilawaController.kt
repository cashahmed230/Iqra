package com.iqra.app.audio

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.iqra.app.data.Store
import dev.tilawa.Passage
import dev.tilawa.SessionPolicy
import dev.tilawa.Tilawa
import dev.tilawa.TilawaEvent
import dev.tilawa.TilawaOptions
import dev.tilawa.TilawaSession
import dev.tilawa.WordRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** كلمة متوقعة للبديل الاحتياطي، بموضعها الحقيقي في البوابة. */
data class ExpectedWord(
  val surah: Int,
  val ayah: Int,
  val word: Int,
  val text: String,
)

/**
 * محرك قراءة «إقرأ» في 1.0.66.
 *
 * اللي اتغير عن 1.0.65 بعد مقارنة AL-Mishkat على Samsung M31:
 * - Tilawa lite الرسمي مضمّن جوه التطبيق وافتراضي، بدل full
 *   68MB اللي كان بيتنزّل وبيتفتح على جهاز ضعيف فوق بنر WebView
 *   ومصحف QVP وزخرفة. مشكاة شغال على نفس الجهاز لأنه بيبدأ
 *   بـlite مضمّن، مش لأن لغة البرمجة مختلفة؛ التطبيقين Kotlin.
 * - Word Microscope والمرجع مضمّنين كمان، وكلهم من مصدر Tilawa
 *   الأصلي المرخص MIT، بلا نسخ كود مشكاة.
 * - full اختياري من الإعدادات: تنزيل رسمي قابل للإيقاف
 *   والاستئناف، وتحقق حجم وSHA-256 قبل ما يشتغل.
 * - علامة مرحلة على القرص قبل إنشاء المحرك وبدء الجلسة وأول
 *   صوت، وما تتمسحش إلا بعد جلسة حقيقية. لو العملية ماتت،
 *   الإقلاع اللي بعده ينزّل مستوى: full ← lite ← بديل أندرويد،
 *   بدل حلقة 1.0.65 اللي كانت تعيد نفس الإعداد القاتل للأبد.
 * - كاش النموذج بيتحقق بالاسم والحجم والهاش، مش بالأحجام بس،
 *   فكاش ملوث بنفس الحجم من نسخ قديمة ما يعيشش.
 * - أصناف النطق كلها شغالة للتقرير، لكن بوابة الجواهر زي ما
 *   هي: التجويد ملاحظات بس وما يمنعش تقدم ولا يمس جواهر.
 */
class TilawaController private constructor(private val context: Context) {
  private val store = Store(context)

  @Volatile private var tilawa: Tilawa? = null
  @Volatile private var session: TilawaSession? = null
  private val ensemble = EnsembleQuranAsr(context)
  // محرك رقم ٤: مساعد Gemini اختياري بمفتاح المستخدم، فوق
  // محرك رقم ١ المحلي. ما يشتغلش لوحده أبدًا (GeminiLiveAsr).
  private val gemini = GeminiLiveAsr(context)
  private var collectJob: Job? = null
  @Volatile private var generation: Int = 0
  private val readyMutex = Mutex()
  private val sessionMutex = Mutex()

  private val prepareScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  @Volatile private var prepareJob: Deferred<Unit>? = null
  @Volatile private var prepareProgress: Int = 0
  private val downloadByKey = java.util.concurrent.ConcurrentHashMap<String, LongArray>()
  val preparePercent: Int get() = prepareProgress

  @Volatile var activeTier: String = store.tilawaModelChoice
    private set
  @Volatile var fallbackMode: Boolean = activeTier == "asr"
    private set
  val modelChoice: String get() = store.tilawaModelChoice
  /** 1 الافتراضي بالمساعدين، 2 الكامل لوحده، 3 الأثقل لوحده،
   *  4 محرك 1 + مساعد Gemini بمفتاح المستخدم. */
  val engineChoice: Int get() = store.readingEngineChoice
  val engineName: String get() = if (fallbackMode) "asr" else activeTier
  val isReady: Boolean get() = tilawa != null || fallbackMode

  /** مفتاح Gemini بتاع المستخدم محفوظ مشفرًا على الجهاز؟ */
  val geminiHasKey: Boolean get() = gemini.hasKey
  val geminiLastError: String get() = gemini.lastError

  /** حفظ مفتاح المستخدم على الجهاز بس؛ ما بيتبعتش لخادمنا. */
  fun saveGeminiKey(rawKey: String): Boolean = gemini.saveKey(rawKey)

  /** حذف المفتاح من الجهاز والرجوع لمحرك رقم ١ لو كان شغال. */
  fun clearGeminiKey() {
    gemini.clearKey()
    if (engineChoice == 4) store.readingEngineChoice = 1
  }

  @Volatile var fullDownloadProgress: Int = 0
    private set
  @Volatile var fullDownloading: Boolean = false
    private set
  @Volatile var fullDownloadError: String = ""
    private set
  val fullDownloaded: Boolean
    get() = fullModelFile().let { it.isFile && it.length() == FULL_BYTES }
  val fullPartBytes: Long
    get() = fullPartFile().let { if (it.isFile) it.length() else 0L }
  /** المتبقي فعليًا لعرض تحذير بيانات الموبايل عند الاستئناف. */
  val fullRemainingBytes: Long
    get() = if (fullDownloaded) 0L else (FULL_BYTES - fullPartBytes)
      .coerceAtLeast(0L)

  // حالة الميكروفون الخاص بـTilawa
  @Volatile private var recorder: AudioRecord? = null
  @Volatile private var readerThread: Thread? = null
  @Volatile private var pusherThread: Thread? = null
  @Volatile private var audioQueue: AudioFrameQueue? = null
  @Volatile private var recording: Boolean = false
  @Volatile private var drainAudio: Boolean = false
  @Volatile private var pusherBusy: Boolean = false
  @Volatile private var vadNeedsResumeReset: Boolean = false
  private val audioEffects = mutableListOf<android.media.audiofx.AudioEffect>()
  // فتح/قفل AudioRecord خارج الخيط الرئيسي (1.0.72) على منفّذ
  // واحد مرتّب: قفل جلسة قديمة يخلص قبل أي قفل بعده، ولقطة
  // المسجل القديم تمنع قفلًا متأخرًا من قتل جلسة جديدة.
  private val recorderExecutor =
    java.util.concurrent.Executors.newSingleThreadExecutor { r ->
      Thread(r, "iqra-recorder-lifecycle").apply { isDaemon = true }
    }
  private data class CapturedRecorder(
    val rec: AudioRecord?,
    val reader: Thread?,
    val pusher: Thread?,
    val queue: AudioFrameQueue?,
    val effects: List<android.media.audiofx.AudioEffect>,
  )
  private fun captureRecorder(): CapturedRecorder {
    val effects = synchronized(audioEffects) {
      val copy = audioEffects.toList(); audioEffects.clear(); copy
    }
    val c = CapturedRecorder(
      recorder, readerThread, pusherThread, audioQueue, effects,
    )
    if (recorder === c.rec) recorder = null
    if (readerThread === c.reader) readerThread = null
    if (pusherThread === c.pusher) pusherThread = null
    if (audioQueue === c.queue) audioQueue = null
    return c
  }
  @Volatile private var muted: Boolean = false
  @Volatile private var muteUntilMs: Long = 0L
  @Volatile private var sessionProof: Boolean = false
  @Volatile private var audioFrames: Int = 0

  // تشخيص صوت خفيف بلا واجهة (1.0.69): عدّادات بسيطة تتسجل
  // عند إيقاف الجلسة، فحكم اللج يبقى بدليل جهاز لا بتخمين.
  @Volatile var audioDiagnostics: String = ""
    private set
  @Volatile private var diagActualRate: Int = SAMPLE_RATE
  @Volatile private var diagReadFrames: Long = 0
  @Volatile private var diagPushedFrames: Long = 0
  @Volatile private var diagVadDropped: Long = 0
  @Volatile private var diagPrerollPushed: Long = 0
  @Volatile private var diagMutedFrames: Long = 0
  @Volatile private var diagLateReads: Long = 0
  @Volatile private var diagPushCount: Long = 0
  @Volatile private var diagPushTotalMs: Long = 0
  @Volatile private var diagPushMaxMs: Long = 0
  @Volatile private var diagQueueWaitMaxMs: Long = 0
  @Volatile private var diagEffects: String = ""

  // بديل SpeechRecognizer الاحتياطي
  private val mainHandler = Handler(Looper.getMainLooper())
  @Volatile private var asrRecognizer: SpeechRecognizer? = null
  @Volatile private var asrActive: Boolean = false
  @Volatile private var asrExpected: () -> List<ExpectedWord> = { emptyList() }
  @Volatile private var asrOnPosition: ((TilawaEvent.Position) -> Unit)? = null
  @Volatile private var asrOnError: ((String) -> Unit)? = null
  @Volatile private var asrStableKey: String = ""
  @Volatile private var asrStableCount: Int = 0
  @Volatile private var asrStartedAtMs: Long = 0L

  val isListening: Boolean get() = (recording || asrActive) && !muted

  /**
   * lite والمرجع والمحقق جوه التطبيق أصلًا، فمفيش تنزيل أول
   * مرة يحبس صفحة الإقلاع ولا ضغطة المايك. التجهيز نسخ محلي
   * وتحقق هاش وفتح محرك بس.
   */
  val modelCached: Boolean get() = true

  suspend fun ensureReadyPercent(onProgress: (Int) -> Unit) {
    if (isReady) {
      onProgress(100)
      return
    }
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
      if (e !is CancellationException) {
        synchronized(this) { if (prepareJob === job) prepareJob = null }
      }
      throw e
    }
    onProgress(100)
  }

  // ---------- علامة المرحلة وكسر حلقة الموت ----------

  private fun stageMarker(): File =
    File(context.noBackupFilesDir, "tilawa_stage.marker")

  private fun writeStage(tier: String, stage: String) {
    runCatching {
      val marker = stageMarker()
      marker.parentFile?.mkdirs()
      FileOutputStream(marker).use { out ->
        out.write("$tier|$stage|${System.currentTimeMillis()}".toByteArray())
        out.flush()
        out.fd.sync()
      }
    }
  }

  private fun clearStage() {
    runCatching { stageMarker().delete() }
  }

  private fun markSessionProof() {
    if (!sessionProof) {
      sessionProof = true
      clearStage()
      store.tilawaFailedTier = null
    }
  }

  /**
   * علامة باقية معناها العملية اللي فاتت ماتت وهي بتجهز المحرك
   * أو تبدأ الجلسة أو تدفع أول صوت، قبل أي دليل نجاح. ما نعيدش
   * نفس المستوى: full ينزل lite، وlite ينزل لبديل أندرويد.
   */
  private fun applyLeftoverStage() {
    val marker = stageMarker()
    if (!marker.isFile) return
    val tier = runCatching {
      marker.readText().substringBefore("|").trim()
    }.getOrDefault("")
    clearStage()
    if (tier.isBlank()) return
    store.tilawaFailedTier = tier
    val downgraded = when (tier) {
      "full" -> "lite"
      else -> "asr"
    }
    // كسر حلقة الإقلاع: تنزيل النموذج لوحده ما يكفيش، لأن
    // prepareOnce بيختار full من readingEngineChoice==2 فيعيد
    // نفس الإعداد القاتل كل مرة. الاختيار نفسه يرجع لمحرك 1.
    store.readingEngineChoice = 1
    store.tilawaModelChoice = downgraded
    activeTier = downgraded
    fallbackMode = downgraded == "asr"
  }

  // ---------- أصول Tilawa الرسمية المضمونة ----------

  private data class BundledAsset(
    val assetPath: String,
    val cacheRelativePath: String,
    val bytes: Long,
    val sha256: String,
  )

  private fun tilawaCacheDir(): File = File(context.noBackupFilesDir, "tilawa")

  private fun cacheFile(relative: String): File = File(tilawaCacheDir(), relative)

  private fun fullModelFile(): File = cacheFile(FULL_CACHE_PATH)
  private fun fullPartFile(): File =
    File(fullModelFile().parentFile, "model.onnx.iqra-part")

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

  private fun verifiedMarker(file: File): File =
    File(file.parentFile, file.name + ".iqra-verified")

  private fun writeVerifiedMarker(file: File, sha: String) {
    runCatching {
      verifiedMarker(file).writeText("${file.length()}:${file.lastModified()}:$sha")
    }
  }

  private fun isVerified(file: File, bytes: Long, sha: String): Boolean {
    if (!file.isFile || file.length() != bytes) return false
    val marker = verifiedMarker(file)
    val expectedMarker = "${file.length()}:${file.lastModified()}:$sha"
    if (runCatching { marker.readText().trim() }.getOrNull() == expectedMarker) {
      return true
    }
    val ok = runCatching { sha256(file) == sha }.getOrDefault(false)
    if (ok) writeVerifiedMarker(file, sha)
    return ok
  }

  /**
   * زرع lite والمحقق والمرجع في مسارات كاش SDK الدقيقة قبل
   * Tilawa.create، فالمكتبة تلاقيهم جاهزين وما تنزّلش حاجة.
   * ملف موجود بنفس الحجم بس هاشه غلط يتبدل وحده، من غير لمس
   * حساب أو موضع أو كاش صوت أو full سليم.
   */
  private fun seedBundledAssets() {
    val total = BUNDLED_ASSETS.sumOf { it.bytes }.coerceAtLeast(1L)
    var done = 0L
    for (asset in BUNDLED_ASSETS) {
      val target = cacheFile(asset.cacheRelativePath)
      if (isVerified(target, asset.bytes, asset.sha256)) {
        done += asset.bytes
        prepareProgress = (5 + done * 40 / total).toInt().coerceIn(5, 45)
        continue
      }
      target.parentFile?.mkdirs()
      val part = File(target.parentFile, target.name + ".iqra-seed-part")
      val digest = MessageDigest.getInstance("SHA-256")
      var copied = 0L
      context.assets.open(asset.assetPath).use { input ->
        FileOutputStream(part).use { output ->
          val buffer = ByteArray(65_536)
          while (true) {
            val n = input.read(buffer)
            if (n <= 0) break
            output.write(buffer, 0, n)
            digest.update(buffer, 0, n)
            copied += n
            prepareProgress =
              (5 + (done + copied) * 40 / total).toInt().coerceIn(5, 45)
          }
          output.flush()
          output.fd.sync()
        }
      }
      val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
      check(copied == asset.bytes && actualSha == asset.sha256) {
        "bundled Tilawa asset verification failed: ${asset.assetPath}"
      }
      if (target.exists()) target.delete()
      check(part.renameTo(target)) { "could not install bundled Tilawa asset" }
      writeVerifiedMarker(target, asset.sha256)
      done += asset.bytes
      prepareProgress = (5 + done * 40 / total).toInt().coerceIn(5, 45)
    }
  }

  private fun ensureFullValid(): Boolean {
    val file = fullModelFile()
    if (!file.isFile) return false
    if (isVerified(file, FULL_BYTES, FULL_SHA256)) return true
    // full تالف وحده يتمسح، وlite المضمون يفضل شغال.
    runCatching { file.delete() }
    runCatching { verifiedMarker(file).delete() }
    return false
  }

  // ---------- تجهيز المحرك ----------

  private suspend fun createEngine(tier: String) {
    writeStage(tier, "create")
    try {
      tilawa = Tilawa.create(
        context.applicationContext,
        TilawaOptions(
          tier = tier,
          telemetry = false,
          onProgress = { p ->
            if (p.total > 0) {
              downloadByKey[p.key] = longArrayOf(p.loaded, p.total)
              val loaded = downloadByKey.values.sumOf { it[0] }
              val total = downloadByKey.values.sumOf { it[1] }
              if (total > 0) {
                prepareProgress =
                  (45 + loaded * 50 / total).toInt().coerceIn(45, 95)
              }
            }
          },
        ),
      )
      clearStage()
    } catch (e: CancellationException) {
      clearStage()
      throw e
    } catch (e: Throwable) {
      clearStage()
      throw e
    }
  }

  private suspend fun prepareOnce() {
    if (isReady) {
      prepareProgress = 100
      return
    }
    downloadByKey.clear()
    prepareProgress = 3
    withContext(Dispatchers.Default) {
      readyMutex.withLock {
        if (isReady) return@withLock
        applyLeftoverStage()
        if (fallbackMode) {
          prepareProgress = 100
          return@withLock
        }

        var tier = if (store.readingEngineChoice == 2) "full" else "lite"
        if (store.tilawaModelChoice == "asr") {
          store.readingEngineChoice = 1
          activeTier = "asr"
          fallbackMode = true
          prepareProgress = 100
          return@withLock
        }
        if (tier == "full" && !ensureFullValid()) {
          tier = "lite"
          store.tilawaModelChoice = "lite"
          store.readingEngineChoice = 1
        }
        activeTier = tier

        try {
          seedBundledAssets()
        } catch (e: CancellationException) {
          throw e
        } catch (e: Throwable) {
          // تخزين مليان/أصل ما اتنسخش: المايك ما يموتش، البديل
          // الاحتياطي يشتغل والبوابة تفضل صارمة زي ما هي.
          activeTier = "asr"
          fallbackMode = true
          store.tilawaModelChoice = "asr"
          store.readingEngineChoice = 1
          prepareProgress = 100
          return@withLock
        }

        while (true) {
          try {
            createEngine(tier)
            activeTier = tier
            fallbackMode = false
            store.tilawaModelChoice = tier
            prepareProgress = 100
            runCatching {
              File(context.noBackupFilesDir, "tilawa_ready.marker")
                .writeText(tier)
            }
            break
          } catch (e: CancellationException) {
            throw e
          } catch (e: Throwable) {
            tilawa = null
            store.tilawaFailedTier = tier
            if (tier == "full") {
              tier = "lite"
              activeTier = "lite"
              store.tilawaModelChoice = "lite"
              store.readingEngineChoice = 1
              prepareProgress = 45
              continue
            }
            activeTier = "asr"
            fallbackMode = true
            store.tilawaModelChoice = "asr"
            store.readingEngineChoice = 1
            prepareProgress = 100
            break
          }
        }
      }
    }
  }

  /** تبديل النموذج من الإعدادات، بره أي جلسة قراءة. */
  suspend fun setEngineChoice(choice: Int): Boolean {
    if (choice !in 1..4) return false
    // محرك ٤ من غير مفتاح المستخدم ما يشتغلش ولا يبقى اختيار.
    if (choice == 4 && !gemini.hasKey) return false
    if (choice == 2 && !withContext(Dispatchers.IO) { ensureFullValid() }) {
      return false
    }
    if (choice == 3 && !EnsembleQuranAsr.fastDownloaded(context)) {
      return false
    }
    store.readingEngineChoice = choice
    val ok = setModelChoice(if (choice == 2) "full" else "lite")
    if (!ok) store.readingEngineChoice = 1
    return ok && engineChoice == choice
  }

  suspend fun setModelChoice(tier: String): Boolean {
    if (tier !in setOf("lite", "full")) return false
    if (tier == "full" && !withContext(Dispatchers.IO) { ensureFullValid() }) {
      return false
    }
    stopSession()
    val oldJob = synchronized(this) { prepareJob }
    if (oldJob != null && !oldJob.isCompleted) {
      runCatching { oldJob.await() }
    }
    readyMutex.withLock {
      runCatching { tilawa?.dispose() }
      tilawa = null
      fallbackMode = false
      activeTier = tier
      store.tilawaModelChoice = tier
      if (store.tilawaFailedTier == tier) store.tilawaFailedTier = null
      prepareProgress = 0
      synchronized(this@TilawaController) { prepareJob = null }
    }
    ensureReadyPercent { }
    return engineName == tier
  }

  /**
   * تنزيل full الرسمي اختياريًا من الإعدادات. الإيقاف إلغاء
   * المهمة من الواجهة، والملف الجزئي يفضل للاستئناف بـRange.
   * ما يشتغلش إلا بعد تحقق الحجم والهاش.
   */
  suspend fun downloadFull(onProgress: (Int) -> Unit = {}): Boolean {
    if (fullDownloading) return false
    if (withContext(Dispatchers.IO) { ensureFullValid() }) {
      fullDownloadProgress = 100
      onProgress(100)
      return true
    }
    fullDownloading = true
    fullDownloadError = ""
    try {
      return withContext(Dispatchers.IO) {
        val target = fullModelFile()
        target.parentFile?.mkdirs()
        val part = fullPartFile()
        if (part.isFile && part.length() > FULL_BYTES) part.delete()
        var existing = if (part.isFile) part.length() else 0L
        fullDownloadProgress =
          (existing * 100 / FULL_BYTES).toInt().coerceIn(0, 100)
        onProgress(fullDownloadProgress)

        if (existing < FULL_BYTES) {
          val connection = (URL(FULL_URL).openConnection() as HttpURLConnection)
            .apply {
              connectTimeout = 20_000
              readTimeout = 30_000
              instanceFollowRedirects = true
              setRequestProperty("Accept-Encoding", "identity")
              if (existing > 0) {
                setRequestProperty("Range", "bytes=$existing-")
              }
            }
          try {
            val code = connection.responseCode
            val append = existing > 0 && code == HttpURLConnection.HTTP_PARTIAL
            if (!append) existing = 0L
            if (code !in 200..299) {
              throw IllegalStateException("download http $code")
            }
            connection.inputStream.use { input ->
              FileOutputStream(part, append).use { output ->
                val buffer = ByteArray(65_536)
                var downloaded = existing
                while (true) {
                  currentCoroutineContext().ensureActive()
                  val n = input.read(buffer)
                  if (n <= 0) break
                  output.write(buffer, 0, n)
                  downloaded += n
                  val pct = (downloaded * 100 / FULL_BYTES)
                    .toInt().coerceIn(0, 100)
                  if (pct != fullDownloadProgress) {
                    fullDownloadProgress = pct
                    onProgress(pct)
                  }
                }
                output.flush()
                output.fd.sync()
              }
            }
          } finally {
            connection.disconnect()
          }
        }

        if (!part.isFile || part.length() != FULL_BYTES ||
          sha256(part) != FULL_SHA256
        ) {
          runCatching { part.delete() }
          fullDownloadError = "التنزيل ما اكتملش صح، دوس تنزيل وحاول تاني"
          return@withContext false
        }
        if (target.exists()) target.delete()
        check(part.renameTo(target)) { "could not install full model" }
        writeVerifiedMarker(target, FULL_SHA256)
        fullDownloadProgress = 100
        onProgress(100)
        true
      }
    } catch (e: CancellationException) {
      // إيقاف مقصود: الجزئي يفضل مكانه للاستئناف.
      throw e
    } catch (e: Throwable) {
      fullDownloadError = "معرفناش ننزّل النموذج الكامل، اتأكد من النت وحاول تاني"
      return false
    } finally {
      fullDownloading = false
    }
  }

  suspend fun deleteFullModel() {
    if (engineChoice == 2 || activeTier == "full") setEngineChoice(1)
    withContext(Dispatchers.IO) {
      runCatching { fullModelFile().delete() }
      runCatching { fullPartFile().delete() }
      runCatching { verifiedMarker(fullModelFile()).delete() }
      fullDownloadProgress = 0
    }
  }

  // ---------- جلسة القراءة ----------

  suspend fun startPassage(
    scope: CoroutineScope,
    surah: Int,
    fromAyah: Int,
    toAyah: Int,
    onPosition: (event: TilawaEvent.Position) -> Unit,
    onChecker: (event: TilawaEvent.Checker) -> Unit,
    onError: (String) -> Unit,
    expectedWords: () -> List<ExpectedWord> = { emptyList() },
  ): Boolean = sessionMutex.withLock {
    stopSession()
    // قفل المسجل القديم شغال على منفّذ الخلفية؛ فتح AudioRecord
    // جديد قبل ما القديم يتحرر على أجهزة كتير يدي صمت/أصفار
    // والمحرك يبان واقف والنقطة برتقالية، والخروج والدخول ما
    // يحلش لأن السباق نفسه بيتكرر. نستنى القفل يخلص الأول.
    withContext(Dispatchers.IO) {
      runCatching {
        recorderExecutor.submit { }.get(
          FINISH_DRAIN_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS,
        )
      }
    }
    val gen = generation
    sessionProof = false
    audioFrames = 0

    // محرك ٤ مساعد فوق المحلي بس: من غير مفتاح، أو لو المحلي
    // نزل لبديل أندرويد، نرجع لمحرك ١ بدل جلسة ناقصة.
    if (engineChoice == 4 && (!gemini.hasKey || fallbackMode)) {
      store.readingEngineChoice = 1
    }
    // أحداث المحلي تأيّد مرشح Gemini المعلّق قبل ما تعدي
    // للبوابة؛ حدث Gemini المتحرر بيعدي مباشرة لنفس البوابة.
    val localOnPosition: (TilawaEvent.Position) -> Unit = { event ->
      if (engineChoice == 4) gemini.noteLocalPosition(event)
      onPosition(event)
    }

    if (fallbackMode) {
      return@withLock startAsrSession(gen, expectedWords, onPosition, onError)
    }

    var tier = if (engineChoice == 2) "full" else "lite"
    activeTier = tier
    while (true) {
      try {
        if (tilawa == null) {
          // تجهيز اتلغى/اتبدل قبل الجلسة: نجهز نفس المستوى هنا
          // بصمت، ولو وقع ننزل مستوى بدل ما المايك يموت.
          seedBundledAssets()
          createEngine(tier)
        }
        val engine = tilawa ?: throw IllegalStateException("engine unavailable")
        writeStage(tier, "session")
        val s = withContext(Dispatchers.Default) {
          engine.startMemorization(
            Passage(surah = surah, fromAyah = fromAyah, toAyah = toAyah),
            SessionPolicy(
              confirm = SessionPolicy.Confirm.AfterDelay(250L),
              minConfidence = 0.5,
              countSelfCorrections = false,
              // أصناف التجويد للتقرير فقط. بدائل الحروف
              // consonant_* بره عمدًا: كانت متفلترة في 1.0.65،
              // وتفعيلها فجأة ممكن يوقف قارئ صح بإنذار كاذب.
              // بوابة الكلمات والحروف الأصلية زي ما هي.
              pronunciation = SessionPolicy.Pronunciation.Only(
                listOf(
                  "ghunna", "qalqalah", "tafkheem",
                  "madd_natural", "long_vowel", "vowel_length",
                  "short_vowel", "missing_shadda",
                ),
              ),
            ),
          )
        }
        if (gen != generation) {
          clearStage()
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
                is TilawaEvent.Position -> {
                  markSessionProof()
                  // محرك 3 لوحده: مواضع Tilawa ما تعديش،
                  // FastConformer بس هو اللي يحرّك البوابة.
                  if (engineChoice != 3) localOnPosition(event)
                }
                is TilawaEvent.Checker -> onChecker(event)
                else -> {}
              }
            }
          } catch (e: Exception) {
            if (gen == generation) onError("")
          }
        }
        val started = withContext(Dispatchers.IO) {
          startRecorder(s, gen, onError)
        }
        if (!started) {
          stopSession()
          return@withLock false
        }
        // نموذجا قرآن محليان إضافيان على نفس PCM في الخلفية:
        // أي واحد يجيب التسلسل صح يعدي على نفس البوابة.
        if (engineChoice == 3 &&
          !EnsembleQuranAsr.fastDownloaded(context)) {
          // محرك 3 مش منزّل/اتمسح: نرجع لمحرك 1 قبل الجلسة
          // بدل قمع مواضع Tilawa وجلسة صامتة ما تتقدمش.
          store.readingEngineChoice = 1
        }
        if (engineChoice == 1 || engineChoice == 3 ||
          engineChoice == 4
        ) {
          ensemble.start(
            gen, if (engineChoice == 3) 3 else 1, expectedWords,
            { muted || System.currentTimeMillis() < muteUntilMs },
            localOnPosition,
            onFail = { failedGen, _ ->
              // فشل محرك 3 معلن: نرجع لمحرك 1 في نفس الجلسة،
              // فمواضع Tilawa تعدي والمساعدين يشتغلوا، بلا خروج.
              if (failedGen == generation && engineChoice == 3) {
                store.readingEngineChoice = 1
                ensemble.start(
                  gen, 1, expectedWords,
                  { muted || System.currentTimeMillis() < muteUntilMs },
                  localOnPosition,
                )
              }
            },
          )
        }
        // مساعد Gemini فوق محرك ١: فشله صامت والمحلي يكمل،
        // ومرشحه ما يوصلش البوابة إلا بتأييد محلي (انظر
        // GeminiTranscriptGate). الصوت بيوصله من نفس دافع
        // المايك بعد VAD، والكتم بيوقفه زي المحلي بالضبط.
        if (engineChoice == 4) {
          gemini.start(
            gen, expectedWords,
            { muted || System.currentTimeMillis() < muteUntilMs },
            onPosition,
          )
        }
        return@withLock true
      } catch (e: CancellationException) {
        clearStage()
        throw e
      } catch (e: Throwable) {
        clearStage()
        gemini.stop()
        runCatching { session?.dispose() }
        session = null
        runCatching { tilawa?.dispose() }
        tilawa = null
        store.tilawaFailedTier = tier
        if (tier == "full") {
          tier = "lite"
          activeTier = "lite"
          store.tilawaModelChoice = "lite"
          store.readingEngineChoice = 1
          continue
        }
        activeTier = "asr"
        fallbackMode = true
        store.tilawaModelChoice = "asr"
        store.readingEngineChoice = 1
        return@withLock startAsrSession(gen, expectedWords, onPosition, onError)
      }
    }
    @Suppress("UNREACHABLE_CODE")
    false
  }

  @SuppressLint("MissingPermission")
  private fun startRecorder(
    s: TilawaSession,
    gen: Int,
    onError: (String) -> Unit,
  ): Boolean {
    val minBuffer = AudioRecord.getMinBufferSize(
      SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
    )
    // بافر ثانيتين (1.0.69): البافر الأكبر ما بيضيفش تأخير،
    // القراءة بترجع أول ما إطار 50ms يجهز، وهو هامش ضد فيض
    // العينات لو خطوة استدلال طولت على جهاز ضعيف زي M31.
    val bufferBytes = maxOf(minBuffer * 2, RECORDER_BUFFER_BYTES)
    val rec = AudioRecord(
      MediaRecorder.AudioSource.VOICE_RECOGNITION,
      SAMPLE_RATE,
      AudioFormat.CHANNEL_IN_MONO,
      AudioFormat.ENCODING_PCM_16BIT,
      bufferBytes,
    )
    if (rec.state != AudioRecord.STATE_INITIALIZED) {
      runCatching { rec.release() }
      onError("معرفناش نشغّل الميكروفون، اتأكد من إذن الميكروفون وحاول تاني")
      return false
    }
    recorder = rec
    // المعدل الفعلي من الجهاز نفسه، ويتبعت للمحرك بصدق؛ SDK
    // بيعيد المعاينة داخليًا لو اختلف، فده مش Resampler من عندنا.
    val actualRate = rec.sampleRate.takeIf { it > 0 } ?: SAMPLE_RATE
    val frameSamples = (actualRate / 20).coerceAtLeast(160)
    diagActualRate = actualRate
    diagReadFrames = 0; diagPushedFrames = 0; diagVadDropped = 0
    diagPrerollPushed = 0; diagMutedFrames = 0; diagLateReads = 0
    diagPushCount = 0; diagPushTotalMs = 0; diagPushMaxMs = 0
    diagQueueWaitMaxMs = 0
    // تخفيف المعالجة المزدوجة (1.0.69): مصدر VOICE_RECOGNITION
    // مضبوط للتعرف أصلًا، وMicGain هو كسبنا الحتمي. AGC وNS
    // وAEC الصريحين يتقفلوا: اتنين AGC ضخ وتشبع، وNS بياكل
    // الحروف الواطية وذيول المد، وAEC مالوش صدى يلغيه لأن
    // التعرف مكتوم أثناء صوت الشيخ وذيله 400ms. كل مؤثر لوحده
    // في runCatching فاستثناء واحد ما يمنعش الباقي بصمت.
    val effectStates = mutableListOf<String>()
    fun configureEffect(
      name: String,
      available: Boolean,
      create: () -> android.media.audiofx.AudioEffect?,
    ) {
      if (!available) {
        effectStates.add("$name:unavailable")
        return
      }
      runCatching {
        create()?.also {
          it.enabled = false
          synchronized(audioEffects) { audioEffects.add(it) }
          effectStates.add("$name:off")
        } ?: effectStates.add("$name:null")
      }.onFailure { effectStates.add("$name:error") }
    }
    configureEffect("agc", AutomaticGainControl.isAvailable()) {
      AutomaticGainControl.create(rec.audioSessionId)
    }
    configureEffect("ns", NoiseSuppressor.isAvailable()) {
      NoiseSuppressor.create(rec.audioSessionId)
    }
    configureEffect("aec", AcousticEchoCanceler.isAvailable()) {
      AcousticEchoCanceler.create(rec.audioSessionId)
    }
    diagEffects = effectStates.joinToString(",")
    recording = true
    drainAudio = false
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
    val queue = AudioFrameQueue(QUEUE_FRAMES)
    audioQueue = queue
    val errorOnce = java.util.concurrent.atomic.AtomicBoolean(false)
    fun reportErrorOnce() {
      if (gen == generation && errorOnce.compareAndSet(false, true)) {
        onError("")
      }
    }
    // الدافع وحده يلمس الجلسة: سحب FIFO ودمج الموجود فعلًا عند
    // التراكم بس، فمفيش دفع متوازٍ ولا إعادة ترتيب ولا انتظار
    // مضاف لما نكون ملاحقين الصوت.
    pusherThread = Thread({
      runCatching {
        android.os.Process.setThreadPriority(
          android.os.Process.THREAD_PRIORITY_AUDIO,
        )
      }
      var consecutiveFailures = 0
      while (gen == generation && (recording || drainAudio || queue.depth > 0)) {
        val batch = runCatching {
          queue.takeCoalesced(COALESCE_MAX_SAMPLES, 100L)
        }.getOrDefault(emptyList())
        if (batch.isEmpty()) continue
        if (gen != generation) break
        val totalSamples = batch.sumOf { it.samples.size }
        val merged = FloatArray(totalSamples)
        var offset = 0
        for (frame in batch) {
          frame.samples.copyInto(merged, offset)
          offset += frame.samples.size
        }
        ensemble.accept(merged, batch.any { it.speech }, gen)
        // نفس الصوت لمساعد Gemini لو محرك ٤ شغال؛ accept بيرجع
        // فورًا لو مش شغال، ودافع المايك ما يستناش النت أبدًا.
        gemini.accept(merged, batch.any { it.speech }, gen, actualRate)
        val waitMs = (System.nanoTime() - batch.first().capturedAtNanos) /
          1_000_000L
        if (waitMs > diagQueueWaitMaxMs) diagQueueWaitMaxMs = waitMs
        if (!sessionProof && audioFrames == 0) {
          writeStage(activeTier, "first_audio")
        }
        val pushStart = System.nanoTime()
        pusherBusy = true
        val pushed = try {
          runCatching {
            runBlocking { s.pushAudio(merged, actualRate) }
          }.isSuccess
        } finally {
          pusherBusy = false
        }
        val pushMs = (System.nanoTime() - pushStart) / 1_000_000L
        diagPushCount++
        diagPushTotalMs += pushMs
        if (pushMs > diagPushMaxMs) diagPushMaxMs = pushMs
        if (!pushed) {
          consecutiveFailures++
          if (consecutiveFailures >= 20) {
            reportErrorOnce()
            break
          }
          continue
        }
        consecutiveFailures = 0
        diagPushedFrames += batch.size
        audioFrames += batch.size
        // 3 ثواني صوت عدت للمحرك من غير موت العملية = الجلسة
        // أثبتت نفسها حتى لو أول Position لسه ما وصلش.
        if (audioFrames >= 60) markSessionProof()
      }
    }, "iqra-audio-pusher").apply {
      isDaemon = true
      start()
    }
    readerThread = Thread({
      // القارئ أولوية صوت عاجلة ومهمته الالتقاط بس: قراءة وVAD
      // وMicGain وإيداع في الطابور. قراءة المايك ما تقفش طول ما
      // استدلال المحرك شغال (سبب لج M31 الأساسي).
      runCatching {
        android.os.Process.setThreadPriority(
          android.os.Process.THREAD_PRIORITY_URGENT_AUDIO,
        )
      }
      val shorts = ShortArray(frameSamples)
      val micGain = MicGain()
      val vad = VoiceActivityDetector()
      val preroll = java.util.ArrayDeque<AudioFrame>()
      var seq = 0L
      var consecutiveFailures = 0
      var lastReadNanos = 0L
      fun enqueue(frame: AudioFrame): Boolean {
        while (recording && gen == generation) {
          if (queue.offer(frame)) return true
          // الطابور مليان كله كلام: انتظار قصير بدل رمي كلام،
          // وبافر المسجل الكبير بيمتص الانتظار.
          runCatching { Thread.sleep(5L) }
        }
        return false
      }
      while (recording && gen == generation) {
        val read = runCatching { rec.read(shorts, 0, shorts.size) }
          .getOrDefault(-1)
        if (read <= 0) {
          if (!recording) break
          consecutiveFailures++
          if (consecutiveFailures >= 100) {
            reportErrorOnce()
            break
          }
          runCatching { Thread.sleep(10L) }
          continue
        }
        consecutiveFailures = 0
        val capturedAt = System.nanoTime()
        if (lastReadNanos > 0 &&
          (capturedAt - lastReadNanos) / 1_000_000L > 75L
        ) {
          diagLateReads++
        }
        lastReadNanos = capturedAt
        diagReadFrames++
        // قرار الكتم لحظة الالتقاط: صوت الشيخ ما يدخلش الطابور
        // ولا الـpre-roll، وكلام المستخدم الملتقط قبل الكتم يفضل
        // يدفع عادي من الطابور.
        if (muted || System.currentTimeMillis() < muteUntilMs) {
          diagMutedFrames++
          preroll.clear()
          if (vadNeedsResumeReset) {
            vad.reset(resumeWarmup = true)
            vadNeedsResumeReset = false
          }
          continue
        }
        val decision = vad.accept(shorts, read)
        val floats = micGain.process(
          shorts,
          read,
          holdGain = decision ==
            VoiceActivityDetector.Decision.DROP_SILENCE,
          speechHint = decision !=
            VoiceActivityDetector.Decision.DROP_SILENCE,
        )
        val frame = AudioFrame(
          seq = seq++,
          capturedAtNanos = capturedAt,
          samples = floats,
          speech = decision !=
            VoiceActivityDetector.Decision.DROP_SILENCE,
        )
        when (decision) {
          VoiceActivityDetector.Decision.DROP_SILENCE -> {
            diagVadDropped = vad.droppedSilenceFrames
            preroll.addLast(frame)
            while (preroll.size > VoiceActivityDetector.PREROLL_FRAMES) {
              preroll.removeFirst()
            }
          }
          VoiceActivityDetector.Decision.PUSH_PREROLL_THEN_CURRENT -> {
            while (preroll.isNotEmpty()) {
              if (!enqueue(preroll.removeFirst())) break
              diagPrerollPushed++
            }
            enqueue(frame)
          }
          VoiceActivityDetector.Decision.PUSH -> enqueue(frame)
        }
      }
    }, "iqra-microphone").apply {
      isDaemon = true
      start()
    }
    return true
  }

  private fun logAudioDiagnostics(queue: AudioFrameQueue?) {
    val avgPush = if (diagPushCount > 0) {
      diagPushTotalMs / diagPushCount
    } else {
      0L
    }
    audioDiagnostics =
      "rate=$diagActualRate read=$diagReadFrames pushed=$diagPushedFrames " +
        "vadDropped=$diagVadDropped preroll=$diagPrerollPushed " +
        "muted=$diagMutedFrames lateReads=$diagLateReads " +
        "queueMax=${queue?.maxDepth ?: 0} " +
        "queueEvictedSilence=${queue?.evictedSilenceFrames ?: 0} " +
        "queueWaitMaxMs=$diagQueueWaitMaxMs pushAvgMs=$avgPush " +
        "pushMaxMs=$diagPushMaxMs effects=$diagEffects"
    runCatching { Log.d("IqraAudio", audioDiagnostics) }
  }

  private fun stopRecorder(
    drain: Boolean = false,
    captured: CapturedRecorder? = null,
  ) {
    val c = captured ?: captureRecorder()
    // جلسة جديدة بدأت بعد جدولة القفل: ما نطفيش تسجيلها ولا
    // نصريفها، نقفل القديم الملتقط بس.
    val superseded = recorder != null && recorder !== c.rec
    if (!superseded) {
      recording = false
      drainAudio = drain
    }
    val rec = c.rec
    val reader = c.reader
    val pusher = c.pusher
    val queue = c.queue
    runCatching { rec?.stop() }
    if (reader != null && reader !== Thread.currentThread()) {
      reader.interrupt()
      runCatching { reader.join(1_000L) }
    }
    // التحرير بعد خروج القارئ، لا أثناء read جارٍ (1.0.72)
    c.effects.forEach { runCatching { it.release() } }
    runCatching { rec?.release() }
    var drained = !drain
    if (drain && queue != null) {
      // finish يصرّف الطابور والدفعة الجارية قبل end حتى لا
      // تضيع آخر كلمات ولا يسبق end دفعًا لسه شغال، بمهلة
      // قصوى فلا تعلق الواجهة لو الاستدلال متأخر جدًا.
      val deadline = System.currentTimeMillis() + FINISH_DRAIN_TIMEOUT_MS
      while ((queue.depth > 0 || pusherBusy) &&
        System.currentTimeMillis() < deadline
      ) {
        runCatching { Thread.sleep(10L) }
      }
      drained = queue.depth == 0 && !pusherBusy
    }
    if (!drained) queue?.clear()
    if (!superseded) drainAudio = false
    queue?.wake()
    if (pusher != null && pusher !== Thread.currentThread()) {
      // بعد تصريف ناجح مفيش دفع جارٍ، فالمقاطعة تصحي انتظار
      // الطابور بس. لو المهلة خلصت والدفع لسه شغال، ما نقاطعوش
      // ولا نعلّق الواجهة؛ الجيل/إنهاء الجلسة عند المستدعي.
      if (!pusherBusy) pusher.interrupt()
      runCatching { pusher.join(3_000L) }
    }
    logAudioDiagnostics(queue)
  }

  // ---------- بديل أندرويد الاحتياطي ----------

  private fun asrIntent(): Intent =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
      putExtra(
        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
      )
      putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
      putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
      putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
      putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
      putExtra(
        RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
        1_200L,
      )
      putExtra(
        RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
        700L,
      )
    }

  @SuppressLint("NewApi")
  private suspend fun startAsrSession(
    gen: Int,
    expectedWords: () -> List<ExpectedWord>,
    onPosition: (TilawaEvent.Position) -> Unit,
    onError: (String) -> Unit,
  ): Boolean = withContext(Dispatchers.Main) {
    // البديل للجواهر على الجهاز بس. تعرف الشبكة ممكن يبعت
    // الصوت لخدمة بره، فما نفتحوش كطريق أسهل أو أخطر.
    if (Build.VERSION.SDK_INT < 31 ||
      !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    ) {
      onError("معرفناش نشغّل الميكروفون، اتأكد من إذن الميكروفون وحاول تاني")
      return@withContext false
    }
    asrExpected = expectedWords
    asrOnPosition = onPosition
    asrOnError = onError
    asrStableKey = ""
    asrStableCount = 0
    muted = false
    muteUntilMs = 0L
    val recognizer = asrRecognizer ?: run {
      val created = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
      asrRecognizer = created
      created
    }
    recognizer.setRecognitionListener(object : RecognitionListener {
      override fun onReadyForSpeech(params: Bundle?) {}
      override fun onBeginningOfSpeech() {}
      override fun onRmsChanged(rmsdB: Float) {}
      override fun onBufferReceived(buffer: ByteArray?) {}
      override fun onEndOfSpeech() {}
      override fun onEvent(eventType: Int, params: Bundle?) {}

      override fun onError(error: Int) {
        if (gen != generation || !asrActive || muted) return
        when (error) {
          SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
          SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
          SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
            asrActive = false
            onError("معرفناش نشغّل الميكروفون، اتأكد من إذن الميكروفون وحاول تاني")
          }
          SpeechRecognizer.ERROR_NO_MATCH,
          SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
          SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
          SpeechRecognizer.ERROR_CLIENT,
          SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
          SpeechRecognizer.ERROR_NETWORK -> restartAsr(gen, 450L)
          else -> restartAsr(gen, 900L)
        }
      }

      override fun onResults(results: Bundle?) {
        handleAsrTranscript(gen, results, final = true)
      }

      override fun onPartialResults(partialResults: Bundle?) {
        // الجزئي بيتراجع وبيتغير، فما يحركش تقدم ولا جواهر.
        // القبول من النتيجة النهائية بس وبنفس التسلسل الصارم.
      }
    })
    asrActive = true
    asrStartedAtMs = System.currentTimeMillis()
    val started = runCatching {
      recognizer.startListening(asrIntent())
      true
    }.getOrDefault(false)
    if (!started) {
      asrActive = false
      onError("معرفناش نشغّل الميكروفون، اتأكد من إذن الميكروفون وحاول تاني")
      return@withContext false
    }
    true
  }

  private fun restartAsr(gen: Int, delayMs: Long) {
    mainHandler.postDelayed({
      if (gen != generation || !asrActive || muted) return@postDelayed
      val recognizer = asrRecognizer ?: return@postDelayed
      runCatching {
        recognizer.cancel()
        recognizer.startListening(asrIntent())
        asrStartedAtMs = System.currentTimeMillis()
      }
    }, delayMs)
  }

  private fun normalizeArabic(text: String): String {
    val out = StringBuilder()
    for (c in text.lowercase()) {
      when (c) {
        in '\u064B'..'\u065F', '\u0670', '\u0640' -> {}
        'إ', 'أ', 'آ', 'ٱ' -> out.append('ا')
        'ؤ' -> out.append('و')
        'ئ' -> out.append('ي')
        'ة' -> out.append('ه')
        'ى' -> out.append('ي')
        in '\u0621'..'\u064A' -> out.append(c)
        else -> out.append(' ')
      }
    }
    return out.toString().split(Regex("\\s+"))
      .filter { it.isNotBlank() }.joinToString(" ")
  }

  /**
   * مطابقة تسلسلية صارمة: لازم الكلام يبدأ بالكلمة اللي عليها
   * الدور، وبعدها اللي بعدها بالترتيب. قفز لقدام = صفر قبول.
   * مسموح بكلمتين زيادة قبلها بس، زي بسملة أو كلمة تنبيه،
   * وبعدها التسلسل لازم يكون حرفيًا بعد التوحيد.
   */
  private fun asrMatchCount(text: String, expected: List<ExpectedWord>): Int {
    if (expected.isEmpty()) return 0
    val tokens = normalizeArabic(text).split(" ").filter { it.isNotBlank() }
    val expectedTokens = expected.map { normalizeArabic(it.text) }
    var best = 0
    val maxOffset = minOf(2, (tokens.size - 1).coerceAtLeast(0))
    for (offset in 0..maxOffset) {
      if (tokens.getOrNull(offset) != expectedTokens.first()) continue
      var count = 0
      while (count < expectedTokens.size &&
        offset + count < tokens.size &&
        tokens[offset + count] == expectedTokens[count]
      ) {
        count++
      }
      best = maxOf(best, count)
    }
    return best
  }

  private fun handleAsrTranscript(gen: Int, bundle: Bundle?, final: Boolean) {
    if (gen != generation || !asrActive || muted ||
      System.currentTimeMillis() < muteUntilMs
    ) return
    val texts = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
      .orEmpty()
    if (texts.isEmpty()) {
      if (final) restartAsr(gen, 250L)
      return
    }
    val expected = runCatching { asrExpected() }.getOrDefault(emptyList())
    val best = texts.maxOfOrNull { asrMatchCount(it, expected) } ?: 0
    if (best <= 0) {
      asrStableKey = ""
      asrStableCount = 0
      if (final) restartAsr(gen, 250L)
      return
    }
    val first = expected.first()
    val last = expected[best - 1]
    val key = "${first.surah}:${first.ayah}:${first.word}->" +
      "${last.surah}:${last.ayah}:${last.word}:$best"
    if (key == asrStableKey) asrStableCount++ else {
      asrStableKey = key
      asrStableCount = 1
    }
    // دفاع إضافي لو اتنادى من أي طريق غير النهائي.
    if (!final) return
    asrStableKey = ""
    asrStableCount = 0
    val firstRef = WordRef(first.surah, first.ayah, first.word)
    val lastRef = WordRef(last.surah, last.ayah, last.word)
    val event = TilawaEvent.Position(
      timeMs = System.currentTimeMillis(),
      referenceVersion = "asr",
      state = "locked",
      expected = lastRef,
      observed = listOf(
        TilawaEvent.Candidate(
          word = lastRef,
          spanStart = firstRef,
          spanEnd = lastRef,
          confidence = 0.95,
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
    )
    markSessionProof()
    asrOnPosition?.invoke(event)
    // جلسة تعرف جديدة للكلمات اللي جاية، فالنص القديم ما
    // يتلخبطش مع اللي بعده ولا يعدي كلمة ما اتقالتش.
    restartAsr(gen, if (final) 180L else 120L)
  }

  private fun stopAsr() {
    asrActive = false
    asrStableKey = ""
    asrStableCount = 0
    val recognizer = asrRecognizer
    asrRecognizer = null
    if (recognizer != null) {
      val destroy = Runnable {
        runCatching { recognizer.cancel() }
        runCatching { recognizer.destroy() }
      }
      if (Looper.myLooper() == Looper.getMainLooper()) destroy.run()
      else mainHandler.post(destroy)
    }
  }

  /** كتم التعرف أثناء سماع صوت القارئ، والجلسة تفضل في مكانها. */
  fun pauseListening() {
    muted = true
    gemini.flush()
    vadNeedsResumeReset = true
    if (asrActive) {
      mainHandler.post { runCatching { asrRecognizer?.cancel() } }
    }
  }

  /** استئناف بعد صوت القارئ مع ذيل كتم 400ms لصدى السماعة. */
  fun resumeListening() {
    muteUntilMs = System.currentTimeMillis() + RESUME_TAIL_MS
    muted = false
    if (asrActive) restartAsr(generation, RESUME_TAIL_MS + 50L)
  }

  suspend fun finish(): List<TilawaEvent.Checker> {
    if (asrActive) {
      stopSession()
      return emptyList()
    }
    val s = session ?: return emptyList()
    withContext(Dispatchers.IO) { stopRecorder(drain = true) }
    runCatching { s.end() }
    val mistakes = runCatching { s.mistakes() }.getOrDefault(emptyList())
    stopSession()
    return mistakes
  }

  fun stopSession() {
    ensemble.stop()
    gemini.stop()
    generation++
    collectJob?.cancel()
    collectJob = null
    // القفل الفعلي للمسجل والجلسة على المنفّذ المرتب خارج
    // الخيط الرئيسي، بلقطة القديم بس فلا يمس جلسة جديدة بدأت
    // بعده. الواجهة تقف فورًا بالجيل الجديد وكتم الصوت.
    val captured = captureRecorder()
    val oldSession = session
    session = null
    recording = false
    recorderExecutor.execute {
      stopRecorder(captured = captured)
      runCatching { oldSession?.dispose() }
    }
    stopAsr()
    muted = false
    muteUntilMs = 0L
    sessionProof = false
    audioFrames = 0
    // إيقاف طبيعي بإيد المستخدم مش موت عملية، فعلامة المرحلة
    // تتمسح وما تنزّلش مستوى في الإقلاع اللي بعده على الفاضي.
    clearStage()
  }

  suspend fun dispose() {
    stopSession()
    // استنى قفل المسجل/الجلسة المجدول قبل قفل المحرك نفسه
    withContext(Dispatchers.IO) {
      runCatching {
        recorderExecutor.submit { }.get(
          FINISH_DRAIN_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS,
        )
      }
    }
    runCatching { tilawa?.dispose() }
    tilawa = null
    fallbackMode = store.tilawaModelChoice == "asr"
    activeTier = store.tilawaModelChoice
    prepareProgress = 0
    synchronized(this) { prepareJob = null }
    synchronized(Companion) { if (sharedInstance === this) sharedInstance = null }
  }

  companion object {
    private const val SAMPLE_RATE = 16_000
    private const val FRAME_SAMPLES = 800 // 50ms في الإطار
    private const val QUEUE_FRAMES = 40 // ثانيتين صوت كحد أقصى، صوت قديم ما يسممش المحرك
    private const val COALESCE_MAX_SAMPLES = 2_400 // 150ms عند التراكم
    private const val RECORDER_BUFFER_BYTES = 64_000 // ثانيتين PCM16
    private const val FINISH_DRAIN_TIMEOUT_MS = 3_000L
    private const val RESUME_TAIL_MS = 400L

    private const val LITE_BYTES = 24_869_045L
    private const val LITE_SHA256 =
      "532f6195f75e4801ce4f99797de891debc5dc6bde27d9cfc4d9a8ab87409533a"
    private const val MICROSCOPE_BYTES = 2_293_351L
    private const val MICROSCOPE_SHA256 =
      "419d9d508b8898e015043e64611961d63cbcee956f963f965b62f63827058013"
    private const val REF_BYTES = 8_517_268L
    private const val REF_SHA256 =
      "9e9cdfa8e6cf394306b0980d9a0db33040aa187fbb1ad2c797271eaf555ed077"
    private const val FULL_BYTES = 68_114_094L
    private const val FULL_SHA256 =
      "411d8e8b2767953c456bb0fe1daa937b7de8631f8e88e8fbed647c3b09c4f6b0"
    private const val FULL_CACHE_PATH =
      "tilawa-v3-full-c16-l256-int8@1/model.onnx"
    private const val FULL_URL =
      "https://github.com/yazinsai/tilawa/releases/download/models-v3/" +
        "tilawa-v3-full-c16-l256-int8-1.onnx"

    private val BUNDLED_ASSETS = listOf(
      BundledAsset(
        "tilawa-bundled/lite.onnx",
        "tilawa-v3-lite-c16-l256-int8@1/model.onnx",
        LITE_BYTES,
        LITE_SHA256,
      ),
      BundledAsset(
        "tilawa-bundled/microscope.onnx",
        "tilawa-v5-word-microscope-int8@1/model.onnx",
        MICROSCOPE_BYTES,
        MICROSCOPE_SHA256,
      ),
      BundledAsset(
        "tilawa-bundled/ref-v3.json",
        "reference/ref-v3.json",
        REF_BYTES,
        REF_SHA256,
      ),
    )

    @Volatile private var sharedInstance: TilawaController? = null

    fun shared(context: Context): TilawaController =
      sharedInstance ?: synchronized(this) {
        sharedInstance ?: TilawaController(context.applicationContext)
          .also { sharedInstance = it }
      }
  }
}
