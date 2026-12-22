package com.iqra.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.iqra.app.audio.ReciterPlayer
import com.iqra.app.audio.TilawaController
import com.iqra.app.data.relativeTime
import com.iqra.app.data.Api
import com.iqra.app.data.ApiException
import com.iqra.app.data.IqraDb
import com.iqra.app.data.Me
import com.iqra.app.data.Quran
import com.iqra.app.data.SafeBoot
import com.iqra.app.data.Store
import com.iqra.app.data.boolOf
import com.iqra.app.data.items
import com.iqra.app.data.longOf
import com.iqra.app.data.parseMe
import com.iqra.app.data.strOf
import com.iqra.app.ui.AppTexts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

enum class Screen { READING, ACCOUNT, LEADERBOARD, BROADCASTS, SETTINGS, ADMIN }

class AppState(context: Context) {
  val appContext: Context = context.applicationContext
  val store = Store(appContext)
  // قبل قراءة أي كاش: لو دي أول فتحة بعد تحديث فوق القديمة، كاش
  // العرض القديم يتمسح عشان التغييرات تبان فورًا من غير مسح التطبيق
  val justUpgraded: Boolean = runCatching { store.checkVersionUpgrade() }
    .getOrDefault(false)
  val db = IqraDb(appContext)
  val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
  val tilawa = TilawaController(appContext)
  val reciterPlayer = ReciterPlayer(appContext)

  var me by mutableStateOf<Me?>(runCatching { store.cachedMe?.let { parseMe(it) } }.getOrNull())
  var config by mutableStateOf<JSONObject?>(runCatching { store.cachedConfig }.getOrNull())
  var loggedIn by mutableStateOf(runCatching { store.token != null }.getOrDefault(false))
  var loading by mutableStateOf(false)
  // قرار أحمد النهائي 1.0.25 يلغي أوفلاين 1.0.24: لازم نت،
  // ما عندوش نت البرنامج ما يفتحش وما يشتغلش خالص. الحكم بفحص
  // حقيقي للخادم لا بإشارة الجهاز بس (النت المهيس كان بيحسب غلط).
  var isOnline by mutableStateOf(true)
  var netChecked by mutableStateOf(false)
  var netChecking by mutableStateOf(false)
  // كشف مانع إعلانات إجباري (أحمد 1.0.33): حجب مؤكد بس يمنع،
  // وعدم ظهور الإعلان لسبب تاني (ضعف نت/منطقة جديدة) ما يمنعش.
  var adBlocked by mutableStateOf(false)
  var adBlockChecking by mutableStateOf(false)

  /** نطاق إعلان واحد يوصل = مفيش حجب. الحجب المؤكد: النطاقين
   *  محجوبين DNS (0.0.0.0 أو ما بيتحلش) وخادمنا شغال، مرتين. */
  private suspend fun probeAdBlock(): Boolean {
    suspend fun reachable(host: String): Boolean =
      kotlinx.coroutines.withContext(Dispatchers.IO) {
        runCatching {
          val addrs = java.net.InetAddress.getAllByName(host)
          if (addrs.isEmpty() || addrs.all {
              it.hostAddress == "0.0.0.0" || it.hostAddress == "::" }) {
            return@runCatching false
          }
          val conn = java.net.URL("https://$host/").openConnection()
            as java.net.HttpURLConnection
          conn.connectTimeout = 4000; conn.readTimeout = 4000
          conn.requestMethod = "HEAD"
          conn.instanceFollowRedirects = false
          conn.responseCode // أي رد HTTP يعني النطاق وصل
          conn.disconnect()
          true
        }.getOrDefault(false)
      }
    if (reachable("nap5k.com") || reachable("n6wxm.com")) return false
    kotlinx.coroutines.delay(800)
    return !(reachable("nap5k.com") || reachable("n6wxm.com"))
  }

  suspend fun checkAdBlock() {
    if (adBlockChecking || !isOnline) return
    adBlockChecking = true
    try { adBlocked = probeAdBlock() } finally { adBlockChecking = false }
  }
  private fun hasNetwork(): Boolean = runCatching {
    val cm = appContext.getSystemService(ConnectivityManager::class.java)
    val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
    caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
  }.getOrDefault(false)

  /** فحص اتصال حقيقي بالخادم؛ عند رجوعه تتزامن الإتمامات فورًا */
  suspend fun checkConnection(): Boolean {
    if (netChecking) return isOnline
    netChecking = true
    try {
      var ok = hasNetwork() && Api.health()
      if (!ok && hasNetwork()) { // مهيس لحظي: محاولة تانية قبل الحكم
        kotlinx.coroutines.delay(900)
        ok = Api.health()
      }
      val wasOffline = netChecked && !isOnline
      isOnline = ok
      if (ok) scope.launch { checkAdBlock() }
      netChecked = true
      if (ok && wasOffline && loggedIn) {
        flushPending(); syncOfflinePosition(); refreshMe()
      }
      return ok
    } finally { netChecking = false }
  }

  init {
    isOnline = hasNetwork()
    scope.launch { checkConnection() }
    runCatching {
      val cm = appContext.getSystemService(ConnectivityManager::class.java)
      cm?.registerNetworkCallback(
        NetworkRequest.Builder()
          .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
        object : ConnectivityManager.NetworkCallback() {
          override fun onAvailable(network: Network) {
            scope.launch { checkConnection() }
          }
          override fun onLost(network: Network) {
            if (!hasNetwork()) { isOnline = false; netChecked = true }
          }
        },
      )
    }
  }

  /** مزامنة موضع القراءة الأوفلاين للأمام فقط، بلا جواهر عنه،
   *  على دفعات 100 آية كما يشترط الخادم، ومن غير رجوع لورا. */
  suspend fun syncOfflinePosition() {
    if (!loggedIn || !store.offlinePositionPending) return
    val target = me ?: return
    runCatching {
      val next = Api.readingNext()
      var s = next.optInt("surah"); var a = next.optInt("ayah")
      var k = next.optInt("khatma", 1)
      var guard = 0
      while (aheadOf(target.surah, target.ayah, target.khatma, s, a, k) && guard++ < 100) {
        var stepS = s; var stepA = a; var stepK = k
        repeat(100) {
          if (aheadOf(target.surah, target.ayah, target.khatma, stepS, stepA, stepK)) {
            val n = Quran.nextPosition(stepS, stepA, stepK)
            stepS = n.first; stepA = n.second; stepK = n.third
          }
        }
        Api.syncPosition(stepS, stepA, stepK)
        s = stepS; a = stepA; k = stepK
      }
      store.offlinePositionPending = false
    }
  }
  var actionPulse by mutableIntStateOf(0)
  var screen by mutableStateOf(Screen.READING)
  // تبويب شاشة حسابي: 0 حسابي، 1 سحب، 2 إثباتات. الضغط على عدّاد
  // الجواهر يفتح السحب مباشرة.
  var accountTab by mutableIntStateOf(0)
  var theme by mutableStateOf(runCatching { store.theme }.getOrDefault("dark"))
  var shape by mutableStateOf(runCatching { store.shape }.getOrDefault("emerald"))
  var reciter by mutableStateOf(runCatching { ReciterPlayer.normalizeFolder(store.reciter) }.getOrDefault("Alafasy_64kbps"))
  var mushafDark by mutableStateOf(runCatching { store.mushafDark }.getOrDefault(false))
  var reminderEnabled by mutableStateOf(runCatching { store.reminderEnabled }.getOrDefault(true))
  var reminderIntervalHours by mutableIntStateOf(runCatching { store.reminderIntervalHours }.getOrDefault(1))
  var broadcasts by mutableStateOf<List<JSONObject>>(emptyList())
  var unreadBroadcasts by mutableIntStateOf(0)
  // كاش شاشات محفوظ على الجهاز: الشاشة تفتح بآخر نسخة فورًا بلا
  // دوّار ولا شاشة تحميل، والتحديث الخلفي الصامت يستبدلها.
  var leaderboardByPeriod by mutableStateOf<Map<String, List<JSONObject>>>(
    listOf("daily", "weekly", "monthly").associateWith { p ->
      runCatching { store.cachedArray("lb_$p") }.getOrNull()?.let { a ->
        List(a.length()) { a.optJSONObject(it) ?: JSONObject() }
      } ?: emptyList()
    }
  )
  var leaderboardMeByPeriod by mutableStateOf<Map<String, JSONObject?>>(
    listOf("daily", "weekly", "monthly").associateWith { p -> runCatching { store.cachedJson("lb_me_$p") }.getOrNull() }
  )
  var proofs by mutableStateOf<List<JSONObject>>(
    runCatching { store.cachedArray("proofs") }.getOrNull()?.let { a ->
      List(a.length()) { a.optJSONObject(it) ?: JSONObject() }
    } ?: emptyList()
  )
  var myWithdrawals by mutableStateOf<List<JSONObject>>(
    runCatching { store.cachedArray("my_withdrawals") }.getOrNull()?.let { a ->
      List(a.length()) { a.optJSONObject(it) ?: JSONObject() }
    } ?: emptyList()
  )
  var adminStats by mutableStateOf<JSONObject?>(runCatching { store.cachedJson("admin_stats") }.getOrNull())
  var adminUsers by mutableStateOf<List<JSONObject>>(
    runCatching { store.cachedArray("admin_users") }.getOrNull()?.let { a ->
      List(a.length()) { a.optJSONObject(it) ?: JSONObject() }
    } ?: emptyList()
  )
  var adminWithdrawals by mutableStateOf<List<JSONObject>>(
    runCatching { store.cachedArray("admin_withdrawals") }.getOrNull()?.let { a ->
      List(a.length()) { a.optJSONObject(it) ?: JSONObject() }
    } ?: emptyList()
  )
  var adminBroadcastsList by mutableStateOf<List<JSONObject>>(
    runCatching { store.cachedArray("admin_broadcasts") }.getOrNull()?.let { a ->
      List(a.length()) { a.optJSONObject(it) ?: JSONObject() }
    } ?: emptyList()
  )
  var adminSettings by mutableStateOf<JSONObject?>(runCatching { store.cachedJson("admin_settings") }.getOrNull())
  // شارة طلبات السحب المعلقة على خانة الأدمن (للأدمن فقط)
  var adminPendingWithdrawals by mutableIntStateOf(0)
  private val knownPendingIds = mutableSetOf<String>()
  var adminBannedUsers by mutableStateOf<List<JSONObject>>(emptyList())
  private val knownUserIds = mutableSetOf<String>()
  private var adminUsersPrimed = false
  private var adminPendingPrimed = false
  var gemBurst by mutableIntStateOf(0)
  var pendingCount by mutableIntStateOf(runCatching { store.pendingCompletions().size }.getOrDefault(0))
  var extrasReady by mutableIntStateOf(0)
  var quranReady by mutableStateOf(Quran.isLoaded)
  // حالة Compose حقيقية: تغييرها يعيد رسم الشاشة فورًا (سبب تعليق الشرح قبل كده)
  var onboardingSeen by mutableStateOf(runCatching { store.onboardingSeen }.getOrDefault(false))
  var tilawaProgress by mutableStateOf("")
  // صفحة تحميل أول الفتح (طلب أحمد 1.0.19): تظهر فورًا قبل الشرح
  // والدخول، وأثناءها يجهز محرك التلاوة في الخلفية حتى لا يستنى
  // المستخدم عند ضغطة الميكروفون. لا صفحة تحميل تانية بعدها.
  var bootLoading by mutableStateOf(true)
  var bootProgress by mutableIntStateOf(3)
  var bootMessage by mutableStateOf("بنجهّز المصحف…")
  var bootPhrase by mutableStateOf("تدبّر القرآن… ما تقراش وخلاص")
  private var bootStarted = false

  private fun bootPhrases(): List<String> {
    val arr = config?.optJSONArray("boot_phrases")
    val fromServer = if (arr == null) emptyList() else List(arr.length()) {
      arr.optString(it).trim()
    }.filter { it.isNotBlank() }
    return fromServer.ifEmpty {
      listOf(
        "تدبّر القرآن… ما تقراش وخلاص",
        "نيتك تقرأ لربنا، والمكافأة دعم وتحفيز ليك على الاستمرار",
        "كل حرف بتقراه بصدق له أجر، فخلي قلبك حاضر مع كل آية",
        "القرآن نور وهداية، اقرأ على مهلك وافهم المعنى",
        "آية واحدة بتدبر ممكن تغيّر يومك كله",
        "خلي نيتك رضا ربنا، وكل حاجة تانية تيجي بعده",
        "اقرأ وكأن الآيات بتكلمك أنت، لأنها فعلًا رسالة ليك",
        "الاستمرار القليل بصدق أحسن من الكتير من غير حضور قلب",
        "ربنا بيحب اللي يداوم على كتابه ولو بآيات قليلة كل يوم",
        "قبل ما تبدأ، جدد نيتك وخلي القراءة لربنا وحده",
      )
    }
  }
  // جلسة قراءة شغالة: التنقل السفلي يختفي والصفحة تاخد الشاشة كلها
  var readingActive by mutableStateOf(false)

  fun finishOnboarding() {
    store.onboardingSeen = true
    onboardingSeen = true
  }

  /**
   * تجهيز محرك التلاوة أثناء صفحة التحميل الأولى فقط.
   *
   * ترتيب الأمان مقصود حرفيًا: Compose يرسم الصفحة أولًا، ثم يستدعي
   * هذه الدالة من LaunchedEffect، فتنتظر قليلًا حتى يستقر أول رسم،
   * وبعدها فقط تبدأ التهيئة Native على خيط خلفي داخل TilawaController.
   * حارس SafeBoot يظل حول التهيئة كما هو؛ ولو الإقلاع السابق مات
   * داخل Native لا نعيد المحاولة تلقائيًا في هذا الإقلاع، بل ندخل
   * بالاحتياطي حتى لا تتكرر حلقة الانهيار. أي فشل/مهلة لا يحبس
   * المستخدم في صفحة التحميل، والتجهيز المتأخر يكمل في الخلفية.
   */
  fun startBootPreparation() {
    if (bootStarted) return
    bootStarted = true
    scope.launch {
      val startedAt = System.currentTimeMillis()
      var downloadSeen = false
      // عبارات تدبر تتبدل بهدوء وهو بيقرأ أثناء التحميل
      val phraseJob = launch {
        var index = 0
        while (bootLoading) {
          val phrases = bootPhrases()
          if (phrases.isNotEmpty()) bootPhrase = phrases[index % phrases.size]
          index++
          kotlinx.coroutines.delay(3_800L)
        }
      }
      // لو النموذج محمل قبل كده: الشريط يجري قدامه في 5-10 ثواني
      // (هدفنا 6.5) وهو يقرأ العبارات. أول مرة التنزيل الفعلي هو
      // اللي يقود النسبة، فلا نبض وهمي فوق تقدم التنزيل.
      val paceJob = launch {
        while (bootLoading && !downloadSeen) {
          val elapsed = System.currentTimeMillis() - startedAt
          val paced = (elapsed * 96L / 6_500L).toInt().coerceIn(3, 96)
          if (paced > bootProgress) bootProgress = paced
          kotlinx.coroutines.delay(100L)
        }
      }
      // الصفحة ظهرت بالفعل؛ مهلة قصيرة لاستقرار أول إطار قبل أي Native
      kotlinx.coroutines.delay(350)
      bootProgress = maxOf(bootProgress, 10)
      bootMessage = "بنجهّز المصحف…"

      // الموديل الخفيف (رجوع 1.0.28 بعد موت الميكروفون بالكامل): التجهيز يبدأ
      // بدري بالتوازي مع بيانات القرآن من صفحة التحميل، عشان
      // ضغطة الميكروفون بعدها تبقى طلقة بلا رسالة تجهيز.
      bootProgress = maxOf(bootProgress, 22)
      bootMessage = "بنجهّز محرك التلاوة…"

      run {
        val preparing = async {
          runCatching {
            tilawa.ensureReadyPercent { pct ->
              if (pct > 0) downloadSeen = true
              // تقدم التنزيل الحقيقي داخل نطاق الصفحة، مع بقاء هامش
              // لمرحلة فتح النموذج بعد اكتمال التنزيل.
              val mapped = 22 + (pct.coerceIn(0, 100) * 70 / 100)
              if (mapped > bootProgress) bootProgress = mapped
              bootMessage = "بنجهّز محرك التلاوة…"
            }
          }.isSuccess
        }
        // نستنى التجهيز طول ما التنزيل بيتحرك فعليًا (الموديل
        // الخفيف أول مرة ~33MB)؛ لو وقف التقدم 25 ثانية بلا حركة
        // ندخل والتجهيز يكمل في الخلفية، فلا حبس للمستخدم أبدًا.
        // النموذج الكبير وحده (أحمد 1.0.33): صفحة التحميل تستنى
        // بنسبة حقيقية لحد اكتمال التجهيز فعليًا، والميكروفون
        // ما يفتحش إلا على محرك جاهز.
        preparing.await()
        bootMessage = "جاهز"
      }

      if (!downloadSeen) {
        // النموذج كان محملًا: نكمل إيقاع 5-10 ثواني لقراءة العبارات
        val elapsed = System.currentTimeMillis() - startedAt
        if (elapsed < 6_500L) kotlinx.coroutines.delay(6_500L - elapsed)
      }
      paceJob.cancel()
      bootProgress = 100
      bootMessage = "جاهز"
      kotlinx.coroutines.delay(220)
      bootLoading = false
      phraseJob.cancel()
    }
  }

  val dark: Boolean get() = theme == "dark"

  init {
    // كلمات الأدمن المعدلة من آخر config محفوظ تظهر من أول رسم،
    // والافتراضي في الكود يفضل متاحًا لو الكاش تالف أو بلا تعديلات
    AppTexts.install(config)
    config?.optString("turnstile_sitekey")?.let { TurnstilePool.configure(it) }
    // استعادة فورية لأتقدم موضع محلي قبل أول رسم، حتى بلا نت
    runCatching { me?.let { m ->
      (store.loadProgress(m.username) ?: db.loadProgress(m.username))?.let { (s, a, k) ->
        if (aheadOf(s, a, k, m.surah, m.ayah, m.khatma)) {
          me = m.copy(surah = s, ayah = a, khatma = k)
        }
      }
    } }
    Api.token = store.token
    DeviceKey.init(appContext)
    if (loggedIn && !DeviceKey.registered) scope.launch {
      runCatching {
        Api.registerDeviceKey(DeviceKey.publicKeyBase64(), store.deviceId)
        DeviceKey.markRegistered(appContext)
      }
    }
    runCatching { Reminder.schedule(appContext) }
    // تحميل القرآن والتجويد والصفحات كله عن الخيط الرئيسي: أول رسم لحظي
    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
      // أي فشل تحميل بيانات لا ينهار بالإقلاع؛ الشاشة تفضل شغالة
      // والاحتياطي يعرض ما هو متاح، والمحاولة تتكرر عند الحاجة.
      runCatching { Quran.load(appContext) }
      runCatching { Quran.loadExtras(appContext) }
      kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
        quranReady = true
        extrasReady++
      }
    }
    // لا تهيئة Native هنا في منشئ الحالة قبل أول رسم. في 1.0.19
    // صفحة التحميل تظهر أولًا، ثم startBootPreparation تجهز Tilawa
    // على خيط خلفي بعد استقرار الرسم وبعيدًا عن عاصفة Prefetch.
    if (loggedIn) {
      // أول شاشة من الكاش فورًا؛ الشبكة بعد استقرار أول رسم وبالتسلسل
      // لا عاصفة طلبات متزامنة مع تحميل القرآن والمصحف عند الرجوع.
      scope.launch {
        kotlinx.coroutines.delay(1_200)
        runCatching { refreshMe() }
        runCatching { refreshConfig() }
        runCatching { flushPending() }
        runCatching { refreshBroadcasts(notify = false) }
        kotlinx.coroutines.delay(2_000)
        runCatching { prefetchScreens() }
      }
    }
    // إذاعة الأدمن توصل فورًا أثناء فتح التطبيق: فحص دوري خفيف كل 15
    // ثانية، والجديد يظهر في الجرس ويطلع إشعار نظام. أول فحص بلا إشعار
    // عشان القديم ما يزحمش، واللي ييجي والتطبيق مقفول يظهر في الجرس
    // عند الفتح من نفس الفحص.
    scope.launch {
      kotlinx.coroutines.delay(4_000)
      var first = true
      while (true) {
        try {
        checkConnection()
        if (loggedIn && isOnline) {
          // أي إتمام معلّق يتعاد تلقائيًا كل دورة لحد ما يتأكد،
          // فلا جواهر تضيع بسبب رفض/قطع لحظي (أحمد 1.0.30)
          if (store.pendingCompletions().isNotEmpty()) flushPending()
          // رصيد/ليفل/حظر من الأدمن ينعكس لحظيًا بلا خروج ودخول:
          // كان /api/me بيتجاب عند الفتح بس فالتعديل ما يظهرش إلا بعد رجوع
          if (!first) refreshMe()
          // كلمات/تحكمات الأدمن تنعكس فورًا دون تحديث التطبيق
          refreshConfig()
          refreshBroadcasts(notify = !first)
          // طلبات سحب جديدة للأدمن فقط: فحص سريع كل 15 ثانية أثناء
          // الفتح وعند الفتح، وإشعار نظام للجديد. بلا FCM: والتطبيق
          // مغلق تمامًا لا يصل إشعار فوري، لكن الشارة تظهر عند الفتح.
          if (me?.isAdmin == true) { refreshAdminWithdrawals(); refreshAdminUsers() }
          first = false
        }
        } catch (e: kotlinx.coroutines.CancellationException) {
          throw e
        } catch (t: Throwable) {
          // حلقة فحص لا تنهار بالتطبيق أبدًا مهما حدث
        }
        kotlinx.coroutines.delay(15_000)
      }
    }
    runCatching {
      val cached = store.cachedBroadcasts
      if (cached != null) {
        broadcasts = List(cached.length()) { cached.optJSONObject(it) ?: JSONObject() }
        refreshUnread()
      }
    }
  }

  /** ممنوع التوست: الفعل بصري فقط، دي نبضة تأكيد صامتة */
  fun showToast(msg: String) { actionPulse++ }

  /** مقارنة موضعين: الأعلى ختمة ثم سورة ثم آية هو الأتقدم */
  private fun aheadOf(
    s1: Int, a1: Int, k1: Int, s2: Int, a2: Int, k2: Int,
  ): Boolean = k1 > k2 || (k1 == k2 && (s1 > s2 || (s1 == s2 && a1 > a2)))

  // نسخة الجواهر المحلية: أي كسب/إتمام مؤكد يزوّدها، فلو رد /api/me
  // اتبعت قبل الكسب ووصل بعده نعرف إنه أقدم ولا نرجع بالعدد للخلف.
  private var gemsVersion = 0L

  /** جواهر آيات مكتملة محليًا ولسه ما اتأكدتش على الخادم */
  private fun pendingDelta(): Long =
    store.pendingCompletions().sumOf { it.optLong("correct_letters") }

  fun applyMe(json: JSONObject, keepLocalGems: Boolean = false) {
    val parsed = parseMe(json)
    // لو الرد ناقص (زي رد إتمام آية) منكملش على القديم غلط
    var merged = if (parsed.username.isBlank() && me != null) {
      me!!.copy(
        gems = if (json.has("gems")) parsed.gems else me!!.gems,
        totalGems = if (json.has("total_gems")) parsed.totalGems else me!!.totalGems,
      )
    } else parsed
    // ثبات الجواهر: المعروض = مؤكد الخادم + جواهر الإتمامات المعلقة.
    // رد خادم قبل مزامنة آية مكتملة (250) لا يمحو كسبها المحلي (300)
    // ثم يرجع يزيد بعد المزامنة؛ العدد ثابت من لحظة الكسب. ولو الرد
    // أقدم من كسب حصل أثناء طلبه (keepLocalGems) لا ينقص المعروض أبدًا.
    // النقص المشروع (سحب/خصم أدمن) يصل في تحديث هادئ بلا كسب متزامن
    // فيُطبق كما هو، فالخادم يفضل هو المرجع.
    val localBefore = me
    val pendingBelongs = merged.username.isNotBlank() &&
      merged.username == store.username
    if (json.has("gems") && (pendingBelongs || localBefore != null)) {
      val pending = if (pendingBelongs || localBefore?.username == merged.username) {
        pendingDelta()
      } else 0L
      val candGems = merged.gems + pending
      val candTotal = merged.totalGems + pending
      val sameUser = localBefore != null &&
        (merged.username.isBlank() || merged.username == localBefore.username)
      merged = merged.copy(
        gems = if (keepLocalGems && sameUser) {
          maxOf(candGems, localBefore!!.gems)
        } else candGems,
        totalGems = if (keepLocalGems && sameUser) {
          maxOf(candTotal, localBefore!!.totalGems)
        } else candTotal,
      )
    }
    // الموضع أحادي الاتجاه: تقدم محلي (آيات مكتملة لسه بتتزامن) لا
    // يرجع للخلف أبدًا بسبب رد خادم أقدم. سبب فقدان موضع أحمد قبل كده.
    val local = me
    val uname = merged.username.ifBlank { local?.username ?: "" }
    val stored = store.loadProgress(uname) ?: db.loadProgress(uname)
    val pendingNext = store.pendingCompletions()
      .filter { it.optString("username").isBlank() ||
        it.optString("username") == uname }
      .map { item ->
        val (ns, na, nk) = Quran.nextPosition(
          item.optInt("surah"), item.optInt("ayah"),
          item.optInt("khatma", merged.khatma))
        Triple(ns, na, nk)
      }
    val candidates = listOfNotNull(
      local?.let { Triple(it.surah, it.ayah, it.khatma) },
      stored,
    ) + pendingNext
    for ((s, a, k) in candidates) {
      if (aheadOf(s, a, k, merged.surah, merged.ayah, merged.khatma)) {
        merged = merged.copy(surah = s, ayah = a, khatma = k)
      }
    }
    // صورة البروفايل لا تختفي برد ناقص لنفس المستخدم
    if (merged.avatarUrl == null && localBefore != null &&
      merged.username == localBefore.username) {
      merged = merged.copy(avatarUrl = localBefore.avatarUrl)
    }
    me = merged
    if (!merged.canAdmin && screen == Screen.ADMIN) screen = Screen.SETTINGS
    store.cachedMe = JSONObject()
      .put("username", merged.username).put("gems", merged.gems)
      .put("total_gems", merged.totalGems).put("level", merged.level)
      .put("level_bonus", merged.levelBonus).put("is_admin", merged.isAdmin)
      .put("banned", merged.banned).put("avatar_url", merged.avatarUrl ?: "")
      .put("position", JSONObject().put("surah", merged.surah)
        .put("ayah", merged.ayah).put("khatma", merged.khatma))
    if (merged.username.isNotBlank()) {
      store.saveProgress(merged.username, merged.surah, merged.ayah, merged.khatma)
      db.saveProgress(merged.username, merged.surah, merged.ayah, merged.khatma, merged.gems, merged.totalGems)
    }
    // مرساة التذكير الثابت: وقت التسجيل من الخادم لو وصل
    runCatching {
      val created = json.optJSONObject("user")?.optString("created_at")
        ?: json.optString("created_at")
      val ms = runCatching {
        java.time.OffsetDateTime.parse(created).toInstant().toEpochMilli()
      }.getOrElse {
        runCatching { java.time.Instant.parse(created).toEpochMilli() }.getOrDefault(0L)
      }
      if (ms > 0) store.registeredAtMs = ms
      Reminder.schedule(appContext)
    }
    // أول ما نعرف إنه أدمن (من كاش أو رد خادم) نجهز لوحته في الخلفية
    if (merged.isAdmin && loggedIn && !adminPrefetchStarted) {
      adminPrefetchStarted = true
      refreshAdminAll()
    }
    parsed.theme?.let { theme = it; store.theme = it }
    parsed.shape?.let { shape = it; store.shape = it }
    parsed.reciter?.let { reciter = com.iqra.app.audio.ReciterPlayer.normalizeFolder(it); store.reciter = reciter }
    parsed.mushafDark?.let { mushafDark = it; store.mushafDark = it }
  }

  private var refreshingMe = false

  suspend fun refreshMe() {
    if (refreshingMe) return
    refreshingMe = true
    try {
      // نزامن الإتمامات المعلقة الأول: الخادم يبقى شامل كسبها قبل ما
      // نقرأ عدده، فلا يظهر عدد أقدم ثم يقفز بعد المزامنة.
      if (loggedIn && store.pendingCompletions().isNotEmpty()) flushPending()
      if (loggedIn) syncOfflinePosition()
      val versionAtStart = gemsVersion
      val fresh = Api.me()
      applyMe(fresh, keepLocalGems = gemsVersion != versionAtStart)
    } catch (e: ApiException) {
      if (e.code == 401) logout(expired = true)
      // غير كده نكمل بالكاش المحلي
    } catch (e: Exception) {
      // رد تالف/غير متوقع عند الإقلاع لا ينهار بالتطبيق؛ نكمل بالكاش
    } finally {
      refreshingMe = false
    }
  }

  suspend fun refreshConfig() {
    runCatching {
      val c = Api.config()
      config = c
      TurnstilePool.configure(c.optString("turnstile_sitekey"))
      store.cachedConfig = c
      AppTexts.install(c)
    }
  }

  fun settingsObj(): JSONObject? =
    config?.optJSONObject("settings") ?: config

  fun featureEnabled(key: String, default: Boolean = true): Boolean {
    val flags = settingsObj() ?: return default
    return flags.boolOf(key, default = default)
  }

  /** سعر التحويل والحدود من الخادم دايمًا، مش ثابتة في الكود */
  val gemsPerEgp: Long
    get() = settingsObj()?.optLong("gems_per_egp", 5_000)?.takeIf { it > 0 } ?: 5_000
  val minWithdrawGems: Long
    get() = settingsObj()?.optLong("min_withdraw_gems", 25_000)?.takeIf { it > 0 } ?: 25_000
  val dailyWithdrawEgpLimit: Long
    get() = settingsObj()?.optLong("daily_withdraw_egp_limit", 50)?.takeIf { it >= 0 } ?: 50
  val levelGems: Long
    get() = settingsObj()?.optLong("level_gems", 10_000)?.takeIf { it > 0 } ?: 10_000
  val minAccuracy: Double
    get() = settingsObj()?.optDouble("min_accuracy", 0.01)?.takeIf { it in 0.0..1.0 } ?: 0.01

  suspend fun afterAuth(json: JSONObject, username: String) {
    val token = json.strOf("token", "access_token")
    if (token.isNotBlank()) {
      store.token = token
      Api.token = token
    }
    store.username = username
    loggedIn = true
    val userJson = json.optJSONObject("user")
    if (userJson != null) applyMe(userJson)
    // تسجيل مفتاح توقيع الجهاز أولًا ثم باقي الطلبات موقعة
    scope.launch {
      runCatching {
        Api.registerDeviceKey(DeviceKey.publicKeyBase64(), store.deviceId)
        DeviceKey.markRegistered(appContext)
      }
      refreshMe()
    }
    scope.launch { refreshConfig() }
    scope.launch { flushPending() }
    scope.launch { refreshBroadcasts(notify = false) }
    prefetchScreens()
  }

  fun logout(expired: Boolean = false) {
    readingActive = false
    store.clearSession()
    Api.token = null
    loggedIn = false
    me = null
    adminPrefetchStarted = false
    leaderboardByPeriod = emptyMap()
    leaderboardMeByPeriod = emptyMap()
    proofs = emptyList()
    myWithdrawals = emptyList()
    adminStats = null
    adminUsers = emptyList()
    adminWithdrawals = emptyList()
    adminBroadcastsList = emptyList()
    adminSettings = null
    adminPendingWithdrawals = 0
    knownPendingIds.clear()
    adminPendingPrimed = false
    adminBannedUsers = emptyList()
    knownUserIds.clear()
    adminUsersPrimed = false
    screen = Screen.READING
    if (expired) actionPulse++
  }

  fun saveSettings() {
    store.theme = theme
    store.shape = shape
    store.reciter = reciter
    store.mushafDark = mushafDark
    scope.launch {
      runCatching { Api.saveSettings(theme, shape, reciter, mushafDark) }
    }
  }

  // مزامنة واحدة في أي لحظة: بدء التطبيق والواجهة والتحديث الدوري
  // كلهم يستدعون flushPending، وتسابقهم كان يرسل/يمسح نفس الإتمامات.
  private val flushMutex = kotlinx.coroutines.sync.Mutex()

  /** مزامنة آيات اتعملت أوفلاين */
  suspend fun flushPending() {
    if (!loggedIn) return
    var synced = 0
    flushMutex.withLock { synced = flushPendingLocked() }
    if (synced > 0) {
      actionPulse++
      refreshMe()
    }
  }

  private suspend fun flushPendingLocked(): Int {
    val list = store.pendingCompletions()
    if (list.isEmpty()) { pendingCount = 0; return 0 }
    var synced = 0
    for (item in list) {
      val key = item.optString("idempotency_key")
      // جهاز الإتمام المعلّق القديم لا يحجب الطابور بعد تغيير الجهاز
      item.put("device_id", store.deviceId)
      try {
        if (item.isNull("nonce") || item.optString("nonce").isBlank()) {
          val next = Api.readingNext()
          if (next.optInt("surah") == item.optInt("surah") &&
            next.optInt("ayah") == item.optInt("ayah")
          ) {
            item.put("nonce", next.strOf("nonce"))
          } else {
            // الخادم لسه ورا الإتمام ده: لا نرسل جسمًا ناقصًا يترفض
            // 422 ويحجب الطابور؛ يفضل محفوظًا ويتعاد في المزامنة الجاية
            break
          }
        }
        val res = Api.readingComplete(item)
        // حذف من المعلقة قبل تطبيق الرد: جواهرها بقت مؤكدة في عدد
        // الخادم، فلا تُضاف مرة ثانية فوقه في applyCompleteResponse.
        store.removePending(key)
        synced++
        applyCompleteResponse(res)
      } catch (e: ApiException) {
        if (e.code == 409) {
          // رفض موضع/nonce لا يعني ضياع الجواهر: لو الخادم واقف على
          // نفس الآية نعيد بـnonce جديد فورًا، ولو عدّاها خلاص اتحسبت،
          // ولو لسه وراها نحتفظ بالإتمام ولا نحذفه أبدًا بصمت.
          val recovered = runCatching {
            val next = Api.readingNext()
            val ns = next.optInt("surah"); val na = next.optInt("ayah")
            val itemS = item.optInt("surah"); val itemA = item.optInt("ayah")
            when {
              ns == itemS && na == itemA -> {
                item.put("nonce", next.strOf("nonce"))
                val res = Api.readingComplete(item)
                store.removePending(key)
                synced++; applyCompleteResponse(res); true
              }
              aheadOf(ns, na, 1, itemS, itemA, 1) -> {
                store.removePending(key); true // اتحسبت على الخادم
              }
              else -> false
            }
          }.getOrDefault(false)
          // غير المسترد يفضل في القائمة كما هو
        }
        // أي رفض/قطع آخر: الإتمام يفضل محفوظًا ويتعاد، ما يضيعش
        // جواهر آية اتقرت صح أبدًا (أحمد 1.0.25). ونقف هنا عشان
        // ترتيب الآيات ما يختلش بإرسال اللي بعدها قبلها.
        break
      } catch (e: Exception) {
        // عنصر معلق تالف لا يعطّل الإقلاع ولا باقي المزامنة؛ يفضل مكانه
      }
    }
    // لا نكتب القائمة كلها من نسخة قديمة: إتمام جديد دخل أثناء
    // المزامنة كان سيُمسح. الحذف تم عنصرًا عنصرًا عند تأكيده فقط.
    pendingCount = store.pendingCompletions().size
    return synced
  }

  /**
   * تقدم محلي فوري عند إتمام آية، قبل أي رد خادم: الموضع والجواهر
   * يتحدثان ويُحفظان على القرص، فالخروج والرجوع يكمل من نفس المكان.
   */
  fun localAdvance(surah: Int, ayah: Int, khatma: Int, gemsDelta: Long) {
    val current = me ?: return
    gemsVersion++
    val (ns, na, nk) = Quran.nextPosition(surah, ayah, khatma)
    val advanced = if (aheadOf(ns, na, nk, current.surah, current.ayah, current.khatma)) {
      current.copy(surah = ns, ayah = na, khatma = nk)
    } else current
    me = advanced.copy(
      gems = advanced.gems + gemsDelta,
      totalGems = advanced.totalGems + gemsDelta,
    )
    bumpLeaderboard(gemsDelta)
    store.saveProgress(me!!.username, me!!.surah, me!!.ayah, me!!.khatma)
    db.saveProgress(me!!.username, me!!.surah, me!!.ayah, me!!.khatma, me!!.gems, me!!.totalGems)
    store.cachedMe = JSONObject()
      .put("username", me!!.username).put("gems", me!!.gems)
      .put("total_gems", me!!.totalGems).put("level", me!!.level)
      .put("level_bonus", me!!.levelBonus).put("is_admin", me!!.isAdmin)
      .put("banned", me!!.banned).put("avatar_url", me!!.avatarUrl ?: "")
      .put("position", JSONObject().put("surah", me!!.surah)
        .put("ayah", me!!.ayah).put("khatma", me!!.khatma))
  }

  /**
   * تراجع مجمّع واحد عند إبطال آيات متعددة: الموضع يرجع لأول آية
   * مبطلة (بالختمة الصحيحة) والجواهر تُخصم مرة واحدة بمجموعها،
   * وكل المخازن (ذاكرة/تفضيلات/قاعدة/كاش me) تتزامن في نفس اللحظة.
   */
  fun localRevertBatch(surah: Int, ayah: Int, khatma: Int, gemsDelta: Long) {
    val current = me ?: return
    gemsVersion++
    me = current.copy(
      surah = surah, ayah = ayah, khatma = khatma,
      gems = (current.gems - gemsDelta).coerceAtLeast(0),
      totalGems = (current.totalGems - gemsDelta).coerceAtLeast(0),
    )
    bumpLeaderboard(-gemsDelta)
    store.forceProgress(me!!.username, surah, ayah, khatma)
    db.saveProgress(me!!.username, surah, ayah, khatma, me!!.gems, me!!.totalGems)
    store.cachedMe = JSONObject()
      .put("username", me!!.username).put("gems", me!!.gems)
      .put("total_gems", me!!.totalGems).put("level", me!!.level)
      .put("level_bonus", me!!.levelBonus).put("is_admin", me!!.isAdmin)
      .put("banned", me!!.banned).put("avatar_url", me!!.avatarUrl ?: "")
      .put("position", JSONObject().put("surah", surah)
        .put("ayah", ayah).put("khatma", khatma))
  }

  fun applyCompleteResponse(res: JSONObject) {
    val current = me ?: return
    val next = res.optJSONObject("next")
    val ns = next?.optInt("surah", current.surah) ?: current.surah
    val na = next?.optInt("ayah", current.ayah) ?: current.ayah
    val nk = next?.optInt("khatma", current.khatma) ?: current.khatma
    // رد خادم أقدم من تقدمنا المحلي لا يرجع بنا للخلف
    val keepLocal = aheadOf(
      current.surah, current.ayah, current.khatma, ns, na, nk,
    )
    gemsVersion++
    // المعروض = مؤكد الخادم + جواهر المعلقة الباقية (آيات بعدها لسه
    // بتتزامن)، فلا ينقص العدد لحظة تأكيد آية ولسه غيرها معلقة.
    val pending = pendingDelta()
    me = current.copy(
      gems = if (res.has("gems")) res.optLong("gems") + pending else current.gems,
      totalGems = if (res.has("total_gems")) {
        res.optLong("total_gems") + pending
      } else current.totalGems,
      surah = if (keepLocal) current.surah else ns,
      ayah = if (keepLocal) current.ayah else na,
      khatma = if (keepLocal) current.khatma else nk,
    )
    store.saveProgress(me!!.username, me!!.surah, me!!.ayah, me!!.khatma)
    db.saveProgress(me!!.username, me!!.surah, me!!.ayah, me!!.khatma, me!!.gems, me!!.totalGems)
    store.cachedMe = JSONObject()
      .put("username", me!!.username).put("gems", me!!.gems)
      .put("total_gems", me!!.totalGems).put("level", me!!.level)
      .put("level_bonus", me!!.levelBonus).put("is_admin", me!!.isAdmin)
      .put("banned", me!!.banned).put("avatar_url", me!!.avatarUrl ?: "")
      .put("position", JSONObject().put("surah", me!!.surah).put("ayah", me!!.ayah).put("khatma", me!!.khatma))
  }

  // ---- كاش الشاشات: عرض فوري + تحديث خلفي صامت، طلبات متوازية ----

  private var adminPrefetchStarted = false
  private val refreshingKeys = mutableSetOf<String>()

  /** طلب واحد لكل مفتاح في أي لحظة؛ الفشل يسيب الكاش المعروض كما هو */
  private fun refreshOnce(key: String, block: suspend () -> Unit) {
    if (!loggedIn) return
    synchronized(refreshingKeys) {
      if (!refreshingKeys.add(key)) return
    }
    scope.launch {
      try { runCatching { block() } }
      finally { synchronized(refreshingKeys) { refreshingKeys.remove(key) } }
    }
  }

  private fun persistList(key: String, list: List<JSONObject>) {
    val arr = JSONArray()
    list.forEach { arr.put(it) }
    store.putCachedArray(key, arr)
  }

  fun refreshLeaderboard(period: String) = refreshOnce("lb_$period") {
    val data = Api.leaderboard(period)
    val list = data.items("leaderboard", "users", "items").take(50)
    leaderboardByPeriod = leaderboardByPeriod + (period to list)
    persistList("lb_$period", list)
    val meObj = data.optJSONObject("me")
    leaderboardMeByPeriod = leaderboardMeByPeriod + (period to meObj)
    if (meObj != null) store.putCachedJson("lb_me_$period", meObj)
  }

  fun refreshProofs() = refreshOnce("proofs") {
    val list = Api.publicWithdrawals().items("withdrawals", "proofs").take(50)
    proofs = list
    persistList("proofs", list)
  }

  fun refreshMyWithdrawals() = refreshOnce("my_withdrawals") {
    val list = Api.myWithdrawals().items("withdrawals")
    myWithdrawals = list
    persistList("my_withdrawals", list)
  }

  fun refreshAdminStats() = refreshOnce("admin_stats") {
    val s = Api.adminStats()
    adminStats = s
    if (me?.isAdmin == true) adminPendingWithdrawals = s.optInt("pending_withdrawals")
    store.putCachedJson("admin_stats", s)
  }

  fun refreshAdminUsers() = refreshOnce("admin_users") {
    if (me?.isAdmin != true) return@refreshOnce
    val list = Api.adminUsers("").items("users")
    adminUsers = list
    persistList("admin_users", list)
    adminBannedUsers = Api.adminUsers("", banned = true).items("users")
    val ids = list.map { it.strOf("username", "user") }.filter { it.isNotBlank() }.toSet()
    if (adminUsersPrimed) {
      list.filter { it.strOf("username", "user") !in knownUserIds }.forEach { u ->
        Notifier.show(appContext, "مستخدم جديد سجل في إقرأ",
          "${u.strOf("username", "user")} عمل حساب جديد • ${relativeTime(u.strOf("created_at"))}",
          ("user_" + u.strOf("username", "user")).hashCode())
      }
    }
    knownUserIds.clear(); knownUserIds.addAll(ids)
    adminUsersPrimed = true
  }

  fun refreshAdminWithdrawals() = refreshOnce("admin_withdrawals") {
    if (me?.isAdmin != true) { adminPendingWithdrawals = 0; return@refreshOnce }
    val list = Api.adminWithdrawals().items("withdrawals").take(50)
    adminWithdrawals = list
    persistList("admin_withdrawals", list)
    val pending = Api.adminPendingWithdrawals().items("withdrawals")
    adminPendingWithdrawals = maxOf(pending.size, adminStats?.optInt("pending_withdrawals") ?: 0)
    val ids = pending.map { it.strOf("id", "_id") }.filter { it.isNotBlank() }.toSet()
    if (adminPendingPrimed) {
      pending.filter { it.strOf("id", "_id") !in knownPendingIds }.forEach { w ->
        Notifier.show(
          appContext,
          "طلب سحب جديد في إقرأ",
          "${w.strOf("username", "user")} طلب سحب ${w.longOf("amount_gems", "gems", "amount")} جوهرة • ${relativeTime(w.strOf("created_at"))}",
          ("wd_" + w.strOf("id", "_id")).hashCode(),
        )
      }
    }
    knownPendingIds.clear(); knownPendingIds.addAll(ids)
    adminPendingPrimed = true
  }

  /** تثبيت صورة بروفايل جديدة فورًا بعد رفعها */
  fun setAvatarUrl(url: String) {
    val m = me ?: return
    me = m.copy(avatarUrl = url)
    store.cachedMe = JSONObject()
      .put("username", m.username).put("gems", m.gems)
      .put("total_gems", m.totalGems).put("level", m.level)
      .put("level_bonus", m.levelBonus).put("is_admin", m.isAdmin)
      .put("banned", m.banned).put("avatar_url", url)
      .put("position", JSONObject().put("surah", m.surah)
        .put("ayah", m.ayah).put("khatma", m.khatma))
  }

  fun refreshAdminBroadcasts() = refreshOnce("admin_broadcasts") {
    val list = Api.adminBroadcasts().items("broadcasts")
    adminBroadcastsList = list
    persistList("admin_broadcasts", list)
  }

  fun refreshAdminSettings() = refreshOnce("admin_settings") {
    val s = Api.adminSettings()
    val inner = s.optJSONObject("settings") ?: s
    adminSettings = inner
    store.putCachedJson("admin_settings", inner)
  }

  /** كل طلبات الأدمن بالتوازي لا متسلسلة: زمن أبطأ طلب بس */
  fun refreshAdminAll() {
    refreshAdminStats()
    refreshAdminUsers()
    refreshAdminWithdrawals()
    refreshAdminBroadcasts()
    refreshAdminSettings()
  }

  /** تجهيز كل الشاشات في الخلفية بعد الدخول، كله بالتوازي */
  fun prefetchScreens() {
    if (!loggedIn) return
    listOf("daily", "weekly", "monthly").forEach { refreshLeaderboard(it) }
    refreshProofs()
    refreshMyWithdrawals()
    if (me?.isAdmin == true && !adminPrefetchStarted) {
      adminPrefetchStarted = true
      refreshAdminAll()
    }
  }

  /**
   * تحديث تفاؤلي لحظي لصف المستخدم في الترتيب المخزن (كل فترة) عند
   * كسب آية أو إبطالها: الجواهر تزيد/تنقص وإعادة ترتيب محلية، ففتح
   * الترتيب بعد الكسب يلاقيها مظبوطة فورًا قبل أي رد خادم.
   */
  private fun bumpLeaderboard(delta: Long) {
    val username = me?.username ?: return
    if (delta == 0L || username.isBlank()) return
    var changed = false
    val updated = leaderboardByPeriod.mapValues { (period, list) ->
      val idx = list.indexOfFirst { it.strOf("username", "user") == username }
      if (idx < 0) return@mapValues list
      changed = true
      val row = JSONObject(list[idx].toString())
      val field = listOf("gems", "earned", "score", "total_gems")
        .firstOrNull { row.has(it) && !row.isNull(it) } ?: "gems"
      row.put(field, (row.optLong(field) + delta).coerceAtLeast(0))
      val next = list.toMutableList()
      next[idx] = row
      next.sortedByDescending {
        it.longOf("gems", "total_gems", "earned", "score")
      }.take(50).also { persistList("lb_$period", it) }
    }
    if (changed) leaderboardByPeriod = updated
  }

  fun refreshUnread() {
    val read = store.readBroadcastIds()
    unreadBroadcasts = broadcasts.count { b ->
      val id = b.strOf("id", "_id")
      id.isNotBlank() && id !in read
    }
  }

  private val broadcastsMutex = kotlinx.coroutines.sync.Mutex()

  suspend fun refreshBroadcasts(notify: Boolean = true) {
    // استطلاع واحد فقط في أي لحظة مهما تعددت المستدعيات
    if (!broadcastsMutex.tryLock()) return
    try {
    runCatching {
      val res = Api.broadcasts()
      val items = res.items("broadcasts", "announcements")
      val seen = store.seenBroadcastIds()
      val fresh = items.filter { it.strOf("id", "_id").let { id -> id.isNotBlank() && id !in seen } }
      broadcasts = items
      val arr = JSONArray()
      items.forEach { arr.put(it) }
      store.cachedBroadcasts = arr
      items.forEach { store.markBroadcastSeen(it.strOf("id", "_id")) }
      refreshUnread()
      if (notify && loggedIn) {
        fresh.forEach { b ->
          Notifier.show(
            appContext,
            b.strOf("title").ifBlank { "رسالة من إدارة إقرأ " },
            b.strOf("body", "message", "text"),
            b.strOf("id", "_id").hashCode(),
          )
        }
      }
    }
    } finally {
      broadcastsMutex.unlock()
    }
  }
}
