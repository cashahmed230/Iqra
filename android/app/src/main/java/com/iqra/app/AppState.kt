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
import com.iqra.app.audio.mergeLocalTajweedReport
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

/** نوع الشبكة لقرار تنزيل full الاختياري: محسوبة = تحذير باقة. */
enum class NetKind { UNMETERED, METERED, OFFLINE }

class AppState(context: Context) {
  val appContext: Context = context.applicationContext
  init {
    // نسخة التطبيق الحقيقية من النظام من أول لحظة، عشان مقارنة
    // التحديث الإجباري والهيدر ما يستخدموش رقم ثابت قديم أبدًا
    runCatching {
      appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        .versionName?.takeIf { it.isNotBlank() }?.let { Api.appVersion = it }
    }
  }
  val store = Store(appContext)
  // قبل قراءة أي كاش: لو دي أول فتحة بعد تحديث فوق القديمة، كاش
  // العرض القديم يتمسح عشان التغييرات تبان فورًا من غير مسح التطبيق
  val justUpgraded: Boolean = runCatching { store.checkVersionUpgrade() }
    .getOrDefault(false)
  val db = IqraDb(appContext)
  private val scopeJob = SupervisorJob()
  val scope = CoroutineScope(scopeJob + Dispatchers.Main)
  private var networkCallback: ConnectivityManager.NetworkCallback? = null
  /** التطبيق في المقدمة؟ الاستطلاع لحظي 4 ثواني في المقدمة،
   *  وكل دقيقة في الخلفية للإشعارات بس فما يصحيش الراديو على
   *  الفاضي (1.0.61). الرجوع للمقدمة يزامن فورًا. */
  @Volatile var foreground: Boolean = true
    private set

  fun onForeground() {
    val wasBackground = !foreground
    foreground = true
    if (wasBackground && loggedIn && isOnline) {
      scope.launch {
        runCatching { flushPending() }
        runCatching { pollOnce() }
        runCatching { refreshConfig() }
      }
    }
  }

  fun onBackground() {
    foreground = false
  }

  /** خروج نهائي من الـActivity: نوقف الاستطلاع والكولباك فما تفضلش
   *  نسخ AppState قديمة عايشة تزاحم وتضاعف طلبات (1.0.58).
   *  تجهيز المحرك المشترك على نطاقه المستقل ما يتأثرش. */
  fun close() {
    runCatching {
      networkCallback?.let {
        appContext.getSystemService(ConnectivityManager::class.java)
          ?.unregisterNetworkCallback(it)
      }
    }
    networkCallback = null
    scopeJob.cancel()
  }
  val tilawa = TilawaController.shared(appContext)
  val reciterPlayer = ReciterPlayer(appContext)

  var me by mutableStateOf<Me?>(runCatching { store.cachedMe?.let { parseMe(it) } }.getOrNull())
  // تقرير التجويد الخاص بالحساب الحالي بس. يظهر محليًا فور
  // إتمام الآية، وبعدين رد الخادم يبقى المرجع عند المزامنة.
  var tajweedReport by mutableStateOf<JSONObject?>(
    runCatching {
      me?.username?.takeIf { it.isNotBlank() }?.let { store.tajweedReport(it) }
    }.getOrNull()
  )

  fun applyTajweedReport(
    report: JSONObject?,
    username: String = me?.username ?: store.username ?: "",
  ) {
    if (report == null || username.isBlank()) return
    val currentUsername = me?.username?.takeIf { it.isNotBlank() }
    if (currentUsername != null && currentUsername != username) return
    tajweedReport = report
    store.saveTajweedReport(username, report)
  }

  fun recordLocalTajweed(ayahReport: JSONObject) {
    val username = me?.username?.takeIf { it.isNotBlank() }
      ?: store.username?.takeIf { it.isNotBlank() } ?: return
    applyTajweedReport(
      mergeLocalTajweedReport(tajweedReport, ayahReport),
      username,
    )
  }

  private fun extractTajweedReport(json: JSONObject): JSONObject? =
    json.optJSONObject("tajweed_report")
      ?: json.optJSONObject("user")?.optJSONObject("tajweed_report")
      ?: json.optJSONObject("me")?.optJSONObject("tajweed_report")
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

  /**
   * بيانات موبايل أو أي شبكة محسوبة بالاستهلاك (هوت سبوت مثلًا)
   * = METERED فيظهر تأكيد قبل تنزيل full. الشك = نسأل، حماية
   * لباقة المستخدم. واي فاي عادية غير محسوبة تنزّل مباشرة.
   */
  fun netKind(): NetKind = runCatching {
    val cm = appContext.getSystemService(ConnectivityManager::class.java)
    val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
      ?: return NetKind.OFFLINE
    if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
      return NetKind.OFFLINE
    }
    val cellular =
      caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
    val metered =
      !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    if (cellular || metered) NetKind.METERED else NetKind.UNMETERED
  }.getOrDefault(NetKind.METERED)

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
      val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
          scope.launch { checkConnection() }
        }
        override fun onLost(network: Network) {
          if (!hasNetwork()) { isOnline = false; netChecked = true }
        }
      }
      networkCallback = callback
      cm?.registerNetworkCallback(
        NetworkRequest.Builder()
          .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
        callback,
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
  var updateRequired by mutableStateOf(runCatching {
    val minV = config?.optString("min_version").orEmpty()
    val cur = appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName.orEmpty()
    fun parts(x: String) = x.split(".").map { it.toIntOrNull() ?: 0 }
    minV.isNotBlank() && cur.isNotBlank() && run {
      val a = parts(cur); val b = parts(minV)
      (0 until maxOf(a.size, b.size)).any { i ->
        a.getOrElse(i) { 0 } != b.getOrElse(i) { 0 }
      }
    }
  }.getOrDefault(false))
  // تبويب شاشة حسابي: 0 حسابي، 1 سحب، 2 إثباتات. الضغط على عدّاد
  // الجواهر يفتح السحب مباشرة.
  var accountTab by mutableIntStateOf(0)
  var theme by mutableStateOf(runCatching { store.theme }.getOrDefault("dark"))
  var shape by mutableStateOf(runCatching { store.shape }.getOrDefault("emerald"))
  var reciter by mutableStateOf(runCatching { ReciterPlayer.normalizeFolder(store.reciter) }.getOrDefault("Alafasy_64kbps"))
  var language by mutableStateOf(runCatching { store.language }.getOrDefault("ar"))
  var font by mutableStateOf(runCatching { store.font }.getOrDefault("uthmanic"))
  var mushafDark by mutableStateOf(runCatching { store.mushafDark }.getOrDefault(false))
  // زوم المصحف بالمئة (أحمد 1.0.53): افتراضي 100 وثابت محفوظ محليًا وفي الحساب
  var mushafZoom by mutableIntStateOf(runCatching { store.mushafZoom }.getOrDefault(100))
  // زوم محلي لسه ما وصلش الخادم: الاستطلاع ما يدوسش عليه بقيمة قديمة
  private var mushafZoomPendingUntil = 0L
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
  var adminFeedback by mutableStateOf("")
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
  // المحرك المجهز أو نموذجه المحفوظ ما يتعرضش تحميله من الأول
  // كل خروج ودخول (أحمد 1.0.57): يدخل خفيف والتجهيز من الكاش
  // يكمل في الخلفية، وصفحة التحميل للتنزيل الفعلي أول مرة بس
  // رجوع لسلوك 1.0.39 (أحمد 1.0.58): صفحة الإقلاع تستنى تجهيز
  // المحرك الحقيقي مرة واحدة في كل عملية باردة حتى لو الكاش سليم،
  // فالمستخدم يوصل للمايك والمحرك جاهز والمايك يشتغل طلقة، بدل
  // دخول خفيف في 1.0.57 خلّى الانتظار يبان عند ضغطة المايك معلّق.
  // خروج ودخول بنفس العملية والمحرك جاهز: مفيش صفحة تحميل أصلًا.
  var bootLoading by mutableStateOf(!tilawa.isReady)
  var bootProgress by mutableIntStateOf(if (tilawa.isReady) 100 else 3)
  var bootMessage by mutableStateOf(
    if (tilawa.isReady) "جاهز" else "بنجهّز المصحف…"
  )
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
  // إشارة إيقاف من الخلفية (1.0.57): onStop بيقفل الجلسة فعليًا،
  // وشاشة القراءة تصفّر حالتها عند الرجوع فما تظهرش جلسة ميتة
  // كأن المايك لسه شغال ومعلّق
  var readingStopSignal by mutableIntStateOf(0)

  fun finishOnboarding() {
    store.onboardingSeen = true
    onboardingSeen = true
  }

  // جولة شرح على الخانات نفسها (أحمد 1.0.45): -1 يعني مفيش جولة شغالة.
  // بتتعلّم «اتشافت» من أول ما تبدأ، فلو خرج في النص ما ترجعش تزوله تاني.
  var tourStep by mutableIntStateOf(-1)

  fun startTour() {
    store.onboardingSeen = true
    onboardingSeen = true
    accountTab = 0
    screen = Screen.READING
    tourStep = 0
  }

  fun advanceTour() {
    when (tourStep) {
      0 -> { accountTab = 0; screen = Screen.ACCOUNT; tourStep = 1 }
      1 -> { screen = Screen.LEADERBOARD; tourStep = 2 }
      2 -> { screen = Screen.SETTINGS; tourStep = 3 }
      else -> cancelTour()
    }
  }

  // كتم إعلان فيديو لتنقل واحد بعد إنهاء الجولة (1.0.64) فما
  // يطلعش في وش المستخدم الجديد أول ما يرجع لخانة القراءة
  var suppressNextVideoAd: Boolean = false

  fun cancelTour() {
    tourStep = -1
    store.onboardingSeen = true
    onboardingSeen = true
    // إنهاء/إلغاء الجولة يرجع على طول لخانة القراءة (أحمد
    // 1.0.64) عشان يبدأ يقرأ، مش يفضل في الإعدادات
    accountTab = 0
    suppressNextVideoAd = true
    screen = Screen.READING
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
    // محرك جاهز في نفس العملية بعد خروج ودخول: لا صفحة تحميل
    // ولا تجهيز من الأول خالص (أحمد 1.0.57)
    if (tilawa.isReady) {
      bootProgress = 100
      bootMessage = "جاهز"
      bootLoading = false
      return
    }
    // SafeBoot للتشخيص بس (1.0.58): علامة باقية من خروج أثناء
    // التحميل من الكاش ما تلغيّش التجهيز، وإلا المحرك ما يبدأش
    // إلا عند ضغطة المايك وتتكرر الحلقة كل دخول زي 1.0.57.
    // التجهيز بيحصل مرة واحدة مشتركة بعد أول رسم مهما حصل.
    if (SafeBoot.tilawaNeedsRecheck) SafeBoot.clearTilawaRecheck()
    scope.launch {
      val startedAt = System.currentTimeMillis()
      var downloadSeen = false
      val phraseJob = launch {
        var index = 0
        while (bootLoading) {
          val phrases = bootPhrases()
          if (phrases.isNotEmpty()) bootPhrase = phrases[index % phrases.size]
          index++
          kotlinx.coroutines.delay(3_800L)
        }
      }
      // إيقاع العبارات لتنزيل أول مرة بس؛ النموذج المحفوظ يدخل
      // خفيف على طول والتجهيز من الكاش يكمل في الخلفية بلا نت
      val paceJob = launch {
        while (bootLoading && !downloadSeen) {
          val elapsed = System.currentTimeMillis() - startedAt
          val paced = (elapsed * 90L / 2_500L).toInt().coerceIn(3, 90)
          if (paced > bootProgress) bootProgress = paced
          kotlinx.coroutines.delay(100L)
        }
      }
      kotlinx.coroutines.delay(350)
      bootProgress = maxOf(bootProgress, 22)
      bootMessage = "بنجهّز محرك التلاوة…"

      // تنزيل فعلي شغال: نستنى اكتماله في المقدمة لحد ما الكاش
      // يثبت بعلامته، فما يخرجش المستخدم في النص ويرجع يلاقي
      // .part ناقص فيبدأ من الأول كل مرة (رجوع 1.0.56). فشل
      // عابر يتعاد مرة واحدة هنا. أما فتح نموذج محفوظ بلا تقدم
      // تنزيل فمهلته 25 ثانية وبعدها يدخل والتجهيز يكمل خلفيًا
      // على نفس الشغلانة المشتركة وضغطة المايك تنضم لها.
      var attempt = 0
      while (attempt < 2 && !tilawa.isReady) {
        attempt++
        var lastMoveAt = System.currentTimeMillis()
        var lastPct = -1
        val preparing = scope.async {
          runCatching {
            tilawa.ensureReadyPercent { pct ->
              if (pct in 1..99) downloadSeen = true
              if (pct != lastPct) {
                lastPct = pct
                lastMoveAt = System.currentTimeMillis()
              }
              if (downloadSeen) {
                val mapped = 22 + (pct.coerceIn(0, 100) * 70 / 100)
                if (mapped != bootProgress) bootProgress = mapped
                bootMessage = "بنجهّز محرك التلاوة…"
              }
            }
          }.isSuccess
        }
        while (!preparing.isCompleted) {
          // ما نحبسش المستخدم للأبد: تحميل من الكاش واقف 45 ثانية
          // أو تنزيل واقف 75 ثانية بلا أي حركة = ندخل والتجهيز
          // يكمل في الخلفية على نفس الشغلانة والمايك يعرض نسبته.
          val stallLimit = if (downloadSeen) 75_000L else 45_000L
          if (System.currentTimeMillis() - lastMoveAt > stallLimit) break
          kotlinx.coroutines.delay(250)
        }
        if (!preparing.isCompleted) break
        if (preparing.await()) break
        if (attempt < 2) kotlinx.coroutines.delay(2_000L)
      }

      if (!downloadSeen) {
        val elapsed = System.currentTimeMillis() - startedAt
        if (elapsed < 2_500L) kotlinx.coroutines.delay(2_500L - elapsed)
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
    AppTexts.language = language
    AppTexts.install(config)
    config?.optString("recaptcha_sitekey")?.let { RecaptchaPool.configure(it) }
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
        runCatching { refreshBroadcasts(notify = true) }
        kotlinx.coroutines.delay(2_000)
        runCatching { prefetchScreens() }
      }
    }
    // إذاعة الأدمن توصل فورًا أثناء فتح التطبيق: فحص دوري خفيف كل 15
    // ثانية، والجديد يظهر في الجرس ويطلع إشعار نظام. أول فحص بلا إشعار
    // عشان القديم ما يزحمش، واللي ييجي والتطبيق مقفول يظهر في الجرس
    // عند الفتح من نفس الفحص.
    Api.onUpdateRequired = { updateRequired = true }
    scope.launch { refreshConfig() }
    // استطلاع واحد خفيف كل 4 ثواني (أحمد 1.0.49): حسابي والإشعارات
    // وشارة الأدمن في طلب مشفر واحد بدل ستة طلبات متسلسلة كل 15
    // ثانية، فالرصيد والإشعار يوصلوا في لحظة ومن غير تقل. الإعدادات
    // الكبيرة كل دقيقة بس، وفحص الاتصال معاها.
    scope.launch {
      kotlinx.coroutines.delay(2_500)
      var cycle = 0
      while (true) {
        try {
          if (cycle % 15 == 0) {
            checkConnection()
            if (isOnline) refreshConfig()
          }
          if (loggedIn && isOnline) {
            if (store.pendingCompletions().isNotEmpty()) flushPending()
            pollOnce()
          }
          cycle++
        } catch (e: kotlinx.coroutines.CancellationException) {
          throw e
        } catch (t: Throwable) {
          // حلقة فحص لا تنهار بالتطبيق أبدًا مهما حدث
        }
        kotlinx.coroutines.delay(if (foreground) 4_000 else 60_000)
      }
    }
    runCatching {
      val cached = store.cachedBroadcasts
      if (cached != null) {
        val deleted = store.deletedBroadcastIds()
        broadcasts = List(cached.length()) { cached.optJSONObject(it) ?: JSONObject() }
          .filter { it.strOf("id", "_id") !in deleted }
        refreshUnread()
      }
    }
  }

  /** ممنوع التوست: الفعل بصري فقط، دي نبضة تأكيد صامتة */
  fun showToast(msg: String) {
    actionPulse++; adminFeedback = msg
    scope.launch { kotlinx.coroutines.delay(4500); if (adminFeedback == msg) adminFeedback = "" }
  }

  /** مقارنة موضعين: الأعلى ختمة ثم سورة ثم آية هو الأتقدم */
  private fun aheadOf(
    s1: Int, a1: Int, k1: Int, s2: Int, a2: Int, k2: Int,
  ): Boolean = k1 > k2 || (k1 == k2 && (s1 > s2 || (s1 == s2 && a1 > a2)))

  // نسخة الجواهر المحلية: أي كسب/إتمام مؤكد يزوّدها، فلو رد /api/me
  // اتبعت قبل الكسب ووصل بعده نعرف إنه أقدم ولا نرجع بالعدد للخلف.
  private var gemsVersion = 0L

  /** جواهر آيات مكتملة محليًا ولسه ما اتأكدتش على الخادم */
  private fun pendingDelta(): Long {
    val owner = me?.username?.takeIf { it.isNotBlank() }
      ?: store.username.orEmpty()
    return store.pendingCompletions()
      .filter {
        val itemOwner = it.optString("username")
        itemOwner.isBlank() || itemOwner == owner
      }
      .sumOf { it.optLong("correct_letters") }
  }

  fun applyMe(json: JSONObject, keepLocalGems: Boolean = false) {
    val parsed = parseMe(json)
    // لو الرد ناقص (زي رد إتمام آية) منكملش على القديم غلط
    var merged = if (parsed.username.isBlank() && me != null) {
      me!!.copy(
        gems = if (json.has("gems")) parsed.gems else me!!.gems,
        totalGems = if (json.has("total_gems")) parsed.totalGems else me!!.totalGems,
      )
    } else parsed
    // هوية الحساب قبل أي حساب محلي: نفس البريد برقم ID جديد بعد
    // حذف الأدمن لا يورث تقدمًا ولا جواهر معلقة ولا تجويدًا.
    var identityChanged = false
    if (merged.username.isNotBlank() && merged.userId > 0) {
      val createdRaw = json.optJSONObject("user")?.optString("created_at")
        ?: json.optString("created_at")
      val createdMs = com.iqra.app.data.parseServerMillis(createdRaw.orEmpty())
      val clearedOld = store.bindAccountIdentity(
        merged.username, merged.userId, createdMs)
      if (clearedOld != null) {
        identityChanged = true
        db.clearUser(clearedOld)
        if (merged.username != clearedOld) db.clearUser(merged.username)
        me = null
        tajweedReport = null
        broadcasts = emptyList(); unreadBroadcasts = 0
        pendingCount = 0
        leaderboardByPeriod = emptyMap(); leaderboardMeByPeriod = emptyMap()
        proofs = emptyList(); myWithdrawals = emptyList()
        adminStats = null; adminUsers = emptyList()
        adminWithdrawals = emptyList(); adminBroadcastsList = emptyList()
        adminBannedUsers = emptyList(); adminPendingWithdrawals = 0
        knownPendingIds.clear(); knownUserIds.clear()
        adminPendingPrimed = false; adminUsersPrimed = false
        adminPrefetchStarted = false
      }
    }
    // ثبات الجواهر: المعروض = مؤكد الخادم + جواهر الإتمامات المعلقة.
    // رد خادم قبل مزامنة آية مكتملة (250) لا يمحو كسبها المحلي (300)
    // ثم يرجع يزيد بعد المزامنة؛ العدد ثابت من لحظة الكسب. ولو الرد
    // أقدم من كسب حصل أثناء طلبه (keepLocalGems) لا ينقص المعروض أبدًا.
    // النقص المشروع (سحب/خصم أدمن) يصل في تحديث هادئ بلا كسب متزامن
    // فيُطبق كما هو، فالخادم يفضل هو المرجع.
    val localBefore = if (identityChanged) null else me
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
    // صورة البروفايل لا تختفي ولا ترجع لورا برد أقدم لنفس
    // المستخدم: رد /me بدأ قبل الرفع ورجع بعده كان بيكتب صورة
    // جوجل الافتراضية فوق المرفوعة الجديدة (أحمد 1.0.47)
    if (localBefore != null && merged.username == localBefore.username) {
      fun avatarVersion(u: String?): Long =
        u?.substringAfter("v=", "")?.takeWhile { it.isDigit() }
          ?.toLongOrNull() ?: 0L
      val localV = avatarVersion(localBefore.avatarUrl)
      val mergedV = avatarVersion(merged.avatarUrl)
      if (merged.avatarUrl == null ||
          (localV > 0 && mergedV < localV)) {
        merged = merged.copy(avatarUrl = localBefore.avatarUrl)
      }
    }
    if (merged.displayName.isBlank() && localBefore != null &&
      merged.username == localBefore.username) {
      merged = merged.copy(displayName = localBefore.displayName)
    }
    me = merged
    val incomingTajweed = extractTajweedReport(json)
    if (incomingTajweed != null) {
      applyTajweedReport(incomingTajweed, merged.username)
    } else if (merged.username.isNotBlank() &&
      merged.username != localBefore?.username
    ) {
      // تبديل حساب: تقرير اللي قبله ما يورثش للي بعده أبدًا.
      tajweedReport = store.tajweedReport(merged.username)
    }
    if (!merged.canAdmin && screen == Screen.ADMIN) screen = Screen.SETTINGS
    // الاستطلاع كل 4 ثواني: كتابة القرص بس لو حاجة اتغيرت فعلًا
    if (merged == localBefore) {
      parsed.theme?.let { theme = it; store.theme = it }
      parsed.shape?.let { shape = it; store.shape = it }
      parsed.reciter?.let { reciter = com.iqra.app.audio.ReciterPlayer.normalizeFolder(it); store.reciter = reciter }
      parsed.mushafDark?.let { mushafDark = it; store.mushafDark = it }
      if (System.currentTimeMillis() > mushafZoomPendingUntil) {
        parsed.mushafZoom?.let { mushafZoom = it; store.mushafZoom = it }
      }
      parsed.font?.let { font = it; store.font = it }
      return
    }
    store.cachedMe = JSONObject()
      .put("username", merged.username).put("display_name", merged.displayName).put("user_id", merged.userId).put("gems", merged.gems)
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
      val ms = com.iqra.app.data.parseServerMillis(created.orEmpty())
      if (ms > 0 && store.registeredAtMs != ms) {
        store.registeredAtMs = ms
        Reminder.schedule(appContext)
      }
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
    if (System.currentTimeMillis() > mushafZoomPendingUntil) {
      parsed.mushafZoom?.let { mushafZoom = it; store.mushafZoom = it }
    }
    parsed.font?.let { font = it; store.font = it }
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
      val minV = c.optString("min_version")
      fun parts(x: String) = x.split(".").map { it.toIntOrNull() ?: 0 }
      if (minV.isNotBlank()) {
        // النسخة الحقيقية من النظام: المساوية للحد الأدنى تعدي، والأقدم بس تقف
        val current = runCatching {
          appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
        }.getOrNull().orEmpty().ifBlank { Api.appVersion }
        Api.appVersion = current
        val a = parts(current); val b = parts(minV)
        // نفس الإصدار الحالي بس يدخل، أي مختلف يقف إجباري
        updateRequired = (0 until maxOf(a.size, b.size)).any { i ->
          a.getOrElse(i) { 0 } != b.getOrElse(i) { 0 }
        }
      }
      RecaptchaPool.configure(c.optString("recaptcha_sitekey"))
      // مهام مجدولة متعددة من الأدمن: تتزامن وتتجدول كل واحدة
      // عشوائيًا جوه مداها كل يوم (أحمد 1.0.48)
      c.optJSONObject("settings")?.let { s ->
        val arr = s.optJSONArray("scheduled_tasks")
        if (arr != null) {
          val oldTasks = Reminder.scheduledTasks(store)
            .associateBy { it.id }
          val next = runCatching {
            JSONObject(store.scheduledTaskNextJson)
          }.getOrDefault(JSONObject())
          val seen = mutableSetOf<String>()
          for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").ifBlank { "task-$i" }
            seen.add(id)
            val old = oldTasks[id]
            // مدى أو تشغيل اتغير = موعد جديد من المدى الجديد،
            // وتعديل العنوان/النص بس ما يبدلش الموعد المحفوظ
            if (old == null ||
                old.startHour != o.optInt("start_hour", 1) ||
                old.endHour != o.optInt("end_hour", 5) ||
                old.enabled != o.optBoolean("enabled", true)) {
              next.remove(id)
            }
          }
          // مهمة اتحذفت من الأدمن: موعدها يتشال ومنبهها يتلغي
          oldTasks.keys.filter { it !in seen }
            .forEach { next.remove(it) }
          store.scheduledTaskNextJson = next.toString()
          store.scheduledTasksJson = arr.toString()
          // مراية الأولى في الحقول القديمة لأي قارئ قديم
          val first = arr.optJSONObject(0)
          store.scheduledReminderEnabled =
            first?.optBoolean("enabled", false) ?: false
          if (first != null) {
            store.scheduledReminderTitle = first.optString("title")
            store.scheduledReminderBody = first.optString("body")
            store.scheduledReminderStartHour =
              first.optInt("start_hour", 1)
            store.scheduledReminderEndHour =
              first.optInt("end_hour", 5)
          }
        }
        Reminder.scheduleScheduled(appContext)
      }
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

  /** رقم واتساب الدعم من تحكمات الأدمن، ويتحول لصيغة دولية لرابط wa.me */
  val supportWhatsappIntl: String
    get() {
      val arabic = mapOf('٠' to '0','١' to '1','٢' to '2','٣' to '3','٤' to '4',
        '٥' to '5','٦' to '6','٧' to '7','٨' to '8','٩' to '9')
      var digits = settingsObj()?.optString("support_whatsapp").orEmpty()
        .map { arabic[it] ?: it }.filter { it.isDigit() }.joinToString("")
      if (digits.startsWith("0020")) digits = digits.drop(4)
      else if (digits.startsWith("20") && digits.length >= 12) digits = digits.drop(2)
      if (digits.startsWith("0")) digits = digits.drop(1)
      val valid = digits.length == 10 && digits[0] == '1' && digits[1] in "0125"
      return "20" + if (valid) digits else "1030523807"
    }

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
    scope.launch { pollOnce() }
    prefetchScreens()
  }

  fun logout(expired: Boolean = false) {
    readingActive = false
    store.clearSession()
    Api.token = null
    loggedIn = false
    me = null
    tajweedReport = null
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
    broadcasts = emptyList(); unreadBroadcasts = 0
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
    store.mushafZoom = mushafZoom
    store.font = font
    store.language = language
    com.iqra.app.ui.AppTexts.language = language
    scope.launch {
      runCatching { Api.saveSettings(theme, shape, reciter, mushafDark, font, mushafZoom) }
    }
  }

  /** تغيير زوم المصحف: يبان لحظيًا ويتحفظ محليًا وفي الحساب على طول */
  fun updateMushafZoom(percent: Int) {
    val v = percent.coerceIn(100, 250)
    if (v == mushafZoom) return
    mushafZoom = v
    store.mushafZoom = v
    mushafZoomPendingUntil = System.currentTimeMillis() + 15_000
    scope.launch {
      runCatching { Api.saveSettings(theme, shape, reciter, mushafDark, font, v) }
        .onSuccess { mushafZoomPendingUntil = 0L }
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
    val owner = me?.username?.takeIf { it.isNotBlank() }
      ?: store.username.orEmpty()
    for (item in list) {
      val key = item.optString("idempotency_key")
      val itemOwner = item.optString("username")
      if (itemOwner.isNotBlank() && owner.isNotBlank() &&
        itemOwner != owner) {
        // إتمام حساب قديم لا يتبعت بتوكن حساب تاني أبدًا.
        store.removePending(key)
        continue
      }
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
      .put("username", me!!.username).put("user_id", me!!.userId).put("gems", me!!.gems)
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
      .put("username", me!!.username).put("user_id", me!!.userId).put("gems", me!!.gems)
      .put("total_gems", me!!.totalGems).put("level", me!!.level)
      .put("level_bonus", me!!.levelBonus).put("is_admin", me!!.isAdmin)
      .put("banned", me!!.banned).put("avatar_url", me!!.avatarUrl ?: "")
      .put("position", JSONObject().put("surah", surah)
        .put("ayah", ayah).put("khatma", khatma))
  }

  fun applyCompleteResponse(res: JSONObject) {
    val current = me ?: return
    extractTajweedReport(res)?.let {
      applyTajweedReport(it, current.username)
    }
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
      .put("username", me!!.username).put("user_id", me!!.userId).put("gems", me!!.gems)
      .put("total_gems", me!!.totalGems).put("level", me!!.level)
      .put("level_bonus", me!!.levelBonus).put("is_admin", me!!.isAdmin)
      .put("banned", me!!.banned).put("avatar_url", me!!.avatarUrl ?: "")
      .put("position", JSONObject().put("surah", me!!.surah).put("ayah", me!!.ayah).put("khatma", me!!.khatma))
  }

  // ---- كاش الشاشات: عرض فوري + تحديث خلفي صامت، طلبات متوازية ----

  private var adminPrefetchStarted = false
  private val refreshingKeys = mutableSetOf<String>()
  private val refreshAgainKeys = mutableSetOf<String>()

  /** طلب واحد لكل مفتاح؛ طلب يوصل أثناء التنفيذ (زي تحديث بعد
   *  حفظ أدمن) ما يتلغيش: يتعاد مرة بعد ما الحالي يخلص، فالبيانات
   *  القديمة ما تكتبش فوق المحفوظ. الفشل يسيب الكاش كما هو. */
  private fun refreshOnce(key: String, force: Boolean = false,
                          block: suspend () -> Unit) {
    if (!loggedIn) return
    synchronized(refreshingKeys) {
      if (!refreshingKeys.add(key)) { refreshAgainKeys.add(key); return }
    }
    scope.launch {
      try {
        do {
          synchronized(refreshingKeys) { refreshAgainKeys.remove(key) }
          runCatching { block() }
        } while (synchronized(refreshingKeys) { key in refreshAgainKeys })
      } finally {
        synchronized(refreshingKeys) {
          refreshingKeys.remove(key); refreshAgainKeys.remove(key)
        }
      }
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
    if (me?.hasPerm("users") != true) return@refreshOnce
    val list = Api.adminUsers("").items("users")
    adminUsers = list
    persistList("admin_users", list)
    adminBannedUsers = Api.adminUsers("", banned = true).items("users")
    val ids = list.map { it.strOf("username", "user") }.filter { it.isNotBlank() }.toSet()
    if (adminUsersPrimed && me?.isAdmin != true) {
      (ids - knownUserIds).forEach { id ->
        Notifier.show(appContext, "مستخدم جديد في إقرأ", "سجل مستخدم جديد دلوقتي", 7300 + (id.hashCode() and 0x3ff))
      }
    }
    knownUserIds.clear(); knownUserIds.addAll(ids)
    adminUsersPrimed = true
  }

  fun refreshAdminWithdrawals() = refreshOnce("admin_withdrawals") {
    if (me?.hasPerm("withdrawals") != true) { adminPendingWithdrawals = 0; return@refreshOnce }
    val list = Api.adminWithdrawals().items("withdrawals").take(50)
    adminWithdrawals = list
    persistList("admin_withdrawals", list)
    val pending = Api.adminPendingWithdrawals().items("withdrawals")
    adminPendingWithdrawals = pending.size
    val ids = pending.map { it.strOf("id", "_id") }.filter { it.isNotBlank() }.toSet()
    if (adminPendingPrimed && me?.isAdmin != true) {
      (ids - knownPendingIds).forEach { id ->
        Notifier.show(appContext, "طلب سحب جديد", "فيه طلب سحب مستني مراجعتك في لوحة الأدمن", 7400 + (id.hashCode() and 0x3ff))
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
      .put("username", m.username).put("display_name", m.displayName)
      .put("email", m.email).put("user_id", m.userId).put("gems", m.gems)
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

  fun refreshAdminSettings(force: Boolean = false) =
    refreshOnce("admin_settings", force) {
      applyAdminSettings(Api.adminSettings())
    }

  /** تطبيق إعدادات راجعة من الخادم فورًا في الواجهة والكاش والإعدادات العامة */
  fun applyAdminSettings(response: JSONObject) {
    val inner = response.optJSONObject("settings") ?: response
    adminSettings = inner
    store.putCachedJson("admin_settings", inner)
    config?.let { c ->
      val merged = JSONObject(c.toString())
      val s = merged.optJSONObject("settings") ?: JSONObject()
      val keys = inner.keys()
      while (keys.hasNext()) { val k = keys.next(); s.put(k, inner.opt(k)) }
      merged.put("settings", s)
      config = merged
      store.cachedConfig = merged
    }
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
    val deleted = store.deletedBroadcastIds()
    unreadBroadcasts = broadcasts.count { b ->
      val id = b.strOf("id", "_id")
      id.isNotBlank() && id !in read && id !in deleted && !b.boolOf("read")
    }
  }

  /** تحديث فوري محلي لصفّي في الترتيب (اسم/صورة) بلا طلبات شبكة */
  fun patchMyLeaderboardRow(name: String? = null, avatar: String? = null) {
    val username = me?.username ?: return
    leaderboardByPeriod = leaderboardByPeriod.mapValues { (_, list) ->
      list.map { row ->
        if (row.strOf("username", "user") != username) row
        else JSONObject(row.toString()).apply {
          name?.let { put("display_name", it); put("name", it) }
          avatar?.let { put("avatar_url", it) }
        }
      }
    }
  }

  /** تطبيق رد مستخدم راجع من إجراء أدمن فورًا في القوائم وحسابي */
  fun applyAdminUserResult(userJson: JSONObject?) {
    val u = userJson ?: return
    val username = u.strOf("username")
    if (username.isBlank()) return
    fun patch(list: List<JSONObject>) = list.map { row ->
      if (row.strOf("username") == username)
        JSONObject(row.toString()).apply {
          val keys = u.keys()
          while (keys.hasNext()) { val k = keys.next(); put(k, u.opt(k)) }
        }
      else row
    }
    adminUsers = patch(adminUsers)
    adminBannedUsers = patch(adminBannedUsers)
    if (me?.username == username) applyMe(u)
  }


  /** بعد حذف مستخدم نهائيًا من الخادم: يختفي فورًا من كل كاش
   *  الأدمن والترتيب والإشعارات، وبعدين القوائم تتحدث من الخادم. */
  fun removeDeletedUserFromCaches(
    username: String,
    deletedWithdrawalIds: Set<String> = emptySet(),
  ) {
    val target = username.lowercase()
    fun notTarget(row: JSONObject) =
      row.strOf("username", "user").lowercase() != target &&
        row.strOf("email").lowercase() != target
    // صورة المحذوف تتمسح من كاش الجهاز، وإشعاراته من الدرج.
    (adminUsers + adminBannedUsers +
      leaderboardByPeriod.values.flatten())
      .filterNot(::notTarget)
      .map { it.strOf("avatar_url") }
      .filter { it.isNotBlank() }
      .forEach { raw ->
        val url = if (raw.startsWith("/")) {
          com.iqra.app.data.Api.BASE + raw
        } else raw
        com.iqra.app.ui.evictNetImage(appContext, url)
      }
    val removedBroadcastIds = (adminBroadcastsList + broadcasts)
      .filter { row ->
        row.strOf("target_username").lowercase() == target ||
          row.strOf("about_username").lowercase() == target
      }
      .map { it.strOf("id", "_id") }.toSet()
    Notifier.cancel(appContext, removedBroadcastIds)
    adminUsers = adminUsers.filter(::notTarget)
    adminBannedUsers = adminBannedUsers.filter(::notTarget)
    val removedWithdrawalIds = adminWithdrawals
      .filterNot(::notTarget).map { it.strOf("id", "_id") }.toSet()
    adminWithdrawals = adminWithdrawals.filter(::notTarget)
    knownPendingIds.removeAll(removedWithdrawalIds)
    adminPendingWithdrawals = adminWithdrawals.count {
      it.strOf("status") == "pending"
    }
    adminBroadcastsList = adminBroadcastsList.filter { row ->
      row.strOf("target_username").lowercase() != target &&
        row.strOf("about_username").lowercase() != target
    }
    broadcasts = broadcasts.filter { row ->
      row.strOf("target_username").lowercase() != target &&
        row.strOf("about_username").lowercase() != target
    }
    val cachedBroadcasts = JSONArray()
    broadcasts.forEach { cachedBroadcasts.put(it) }
    store.cachedBroadcasts = cachedBroadcasts
    refreshUnread()
    leaderboardByPeriod = leaderboardByPeriod.mapValues { (period, rows) ->
      val filtered = rows.filter(::notTarget).mapIndexed { index, row ->
        JSONObject(row.toString()).put("rank", index + 1)
      }
      persistList("lb_$period", filtered)
      filtered
    }
    if (deletedWithdrawalIds.isNotEmpty()) {
      proofs = proofs.filter {
        it.strOf("id", "_id") !in deletedWithdrawalIds
      }
      persistList("proofs", proofs)
    }
    // إحصائيات قديمة لا تفضل معروضة بعد حذف شامل.
    adminStats = null
    store.putCachedJson("admin_stats", null)
    knownUserIds.remove(target)
    persistList("admin_users", adminUsers)
    persistList("admin_withdrawals", adminWithdrawals)
    persistList("admin_broadcasts", adminBroadcastsList)
    refreshAdminAll()
    listOf("daily", "weekly", "monthly").forEach { refreshLeaderboard(it) }
    refreshProofs()
  }

  /** حالة طلب سحب تتحدث في القائمة والشارة في نفس اللحظة */
  fun patchWithdrawalStatus(id: String, status: String) {
    var wasPending = false
    adminWithdrawals = adminWithdrawals.map { row ->
      if (row.strOf("id", "_id") != id) row
      else {
        wasPending = row.strOf("status") == "pending"
        JSONObject(row.toString()).put("status", status)
      }
    }
    if (wasPending && status != "pending") {
      adminPendingWithdrawals = (adminPendingWithdrawals - 1).coerceAtLeast(0)
    } else if (!wasPending && status == "pending") {
      adminPendingWithdrawals += 1
    }
  }

  private val broadcastsMutex = kotlinx.coroutines.sync.Mutex()

  /** تطبيق قائمة إشعارات وصلت: الجديد الموجه ينبّه دائمًا،
   *  والإذاعات العامة القديمة تتبتلع مرة واحدة بس عند أول تجهيز
   *  لكل حساب (أحمد 1.0.49: أول إضافة رصيد كانت بتتبتلع صامتًا). */
  fun applyBroadcastItems(rawItems: List<JSONObject>, notify: Boolean = true) {
    val deleted = store.deletedBroadcastIds()
    val items = rawItems.filter {
      it.strOf("id", "_id") !in deleted
    }
    val seen = store.seenBroadcastIds()
    val fresh = items.filter {
      it.strOf("id", "_id").let { id -> id.isNotBlank() && id !in seen }
    }
    broadcasts = items
    val arr = JSONArray()
    items.forEach { arr.put(it) }
    store.cachedBroadcasts = arr
    refreshUnread()
    // الجرس مفتوح: اللي يوصل مقروء على طول، لا شارة ولا إشعار نظام
    if (screen == Screen.BROADCASTS) {
      if (unreadBroadcasts > 0) markAllBroadcastsRead()
      return
    }
    if (!notify || !loggedIn) return
    val primed = store.broadcastsPrimed
    fresh.forEach { b ->
      val targeted = b.strOf("kind").isNotBlank() ||
        b.strOf("target_username").isNotBlank()
      if (!primed && !targeted) {
        store.markBroadcastSeen(b.strOf("id", "_id"))
      } else {
        val shown = Notifier.show(
          appContext,
          b.strOf("title").ifBlank { "رسالة من إدارة إقرأ " },
          b.strOf("body", "message", "text"),
          b.strOf("id", "_id").hashCode(),
        )
        if (shown) store.markBroadcastSeen(b.strOf("id", "_id"))
      }
    }
    if (!primed) store.broadcastsPrimed = true
  }

  /** فتح الجرس (أحمد 1.0.53): الأرقام تتلغي على طول كأنه قرأ
   *  كل حاجة، من غير ما يضغط على كل رسالة نفسها */
  fun markAllBroadcastsRead() {
    val ids = broadcasts.map { it.strOf("id", "_id") }.filter { it.isNotBlank() }
    ids.forEach { id ->
      store.markBroadcastRead(id)
      store.markBroadcastSeen(id)
    }
    Notifier.cancel(appContext, ids)
    unreadBroadcasts = 0
    scope.launch { runCatching { Api.markAllBroadcastsRead() } }
  }

  /** حذف إشعار من عند المستخدم بس بتأكيد في الشاشة (أحمد 1.0.53) */
  fun deleteBroadcastMine(id: String) {
    if (id.isBlank()) return
    store.markBroadcastDeleted(id)
    store.markBroadcastSeen(id)
    Notifier.cancel(appContext, listOf(id))
    broadcasts = broadcasts.filter { it.strOf("id", "_id") != id }
    val arr = JSONArray()
    broadcasts.forEach { arr.put(it) }
    store.cachedBroadcasts = arr
    refreshUnread()
    scope.launch { runCatching { Api.deleteBroadcastMine(id) } }
  }

  /** حذف كل الإشعارات من عند المستخدم بس براحته (أحمد 1.0.53) */
  fun deleteAllBroadcastsMine() {
    val ids = broadcasts.map { it.strOf("id", "_id") }.filter { it.isNotBlank() }
    ids.forEach { id ->
      store.markBroadcastDeleted(id)
      store.markBroadcastSeen(id)
    }
    Notifier.cancel(appContext, ids)
    broadcasts = emptyList()
    store.cachedBroadcasts = JSONArray()
    unreadBroadcasts = 0
    scope.launch { runCatching { Api.deleteAllBroadcastsMine() } }
  }

  suspend fun refreshBroadcasts(notify: Boolean = true) {
    if (!broadcastsMutex.tryLock()) return
    try {
      runCatching {
        applyBroadcastItems(
          Api.broadcasts().items("broadcasts", "announcements"), notify)
      }
    } finally {
      broadcastsMutex.unlock()
    }
  }

  private var polling = false

  /** طلب واحد: حسابي + إشعارات + شارة سحب الأدمن، ويتطبق فورًا */
  suspend fun pollOnce() {
    if (!loggedIn || polling) return
    polling = true
    try {
      val versionAtStart = gemsVersion
      val res = Api.poll()
      res.optJSONObject("me")?.let {
        applyMe(it, keepLocalGems = gemsVersion != versionAtStart)
      }
      extractTajweedReport(res)?.let {
        applyTajweedReport(it, me?.username ?: store.username ?: "")
      }
      res.optJSONObject("broadcasts")?.let { inbox ->
        applyBroadcastItems(inbox.items("broadcasts", "announcements"))
      }
      if (me?.canAdmin == true) {
        adminPendingWithdrawals = res.optInt("admin_pending_withdrawals",
          adminPendingWithdrawals)
      }
    } catch (e: ApiException) {
      if (e.code == 401) logout(expired = true)
    } catch (e: Exception) {
      // فشل عابر: الكاش يفضل زي ما هو والدورة الجاية تحاول
    } finally {
      polling = false
    }
  }
}
