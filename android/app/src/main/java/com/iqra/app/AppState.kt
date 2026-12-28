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
import com.iqra.app.audio.normalizeTajweedReportLatest10
import com.iqra.app.data.relativeTime
import com.iqra.app.data.broadcastDisplayBody
import com.iqra.app.data.broadcastDisplayTitle
import com.iqra.app.data.broadcastExpired
import com.iqra.app.data.broadcastExpiryMillis
import com.iqra.app.data.Api
import com.iqra.app.data.ApiException
import com.iqra.app.data.IqraDb
import com.iqra.app.data.DailyTaskKind
import com.iqra.app.data.DailyTaskState
import com.iqra.app.data.DailyTasksConfig
import com.iqra.app.data.clearedForReset
import com.iqra.app.data.mergeDailyTaskServerState
import com.iqra.app.data.MemorizationTaskState
import com.iqra.app.data.mergeMemorizationTaskServerState
import com.iqra.app.data.taskPeriodBaseKey
import com.iqra.app.data.reconcileServerPages
import com.iqra.app.data.DonationConfig
import com.iqra.app.data.dailyTaskStateForPeriod
import com.iqra.app.data.Me
import com.iqra.app.data.EncouragementTask
import com.iqra.app.data.FamilyProfilesState
import com.iqra.app.data.parseFamilyProfiles
import com.iqra.app.data.ManualExpense
import com.iqra.app.data.manualExpensesFromJson
import com.iqra.app.data.MemorizationCheckpoint
import com.iqra.app.data.MemorizationConfig
import com.iqra.app.data.MemorizationPreferences
import com.iqra.app.data.MemorizationSessionLog
import com.iqra.app.data.Quran
import com.iqra.app.data.SafeBoot
import com.iqra.app.data.Store
import com.iqra.app.data.boolOf
import com.iqra.app.data.items
import com.iqra.app.data.longOf
import com.iqra.app.data.parseMe
import com.iqra.app.data.parseServerMillis
import com.iqra.app.data.strOf
import com.iqra.app.ui.AppTexts
import com.iqra.app.ui.ChildLock
import com.iqra.app.ui.LeaderboardRewardConfig
import com.iqra.app.ui.MemorizationLeaderboardConfig
import com.iqra.app.ui.leaderboardPeriodEndMillis
import com.iqra.app.ui.leaderboardPeriodStartMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

enum class Screen { READING, TASKS, WIRDI, ACCOUNT, MEMORIZATION, LEADERBOARD, BROADCASTS, SETTINGS, ADMIN }

/** نوع الشبكة لقرار تنزيل full الاختياري: محسوبة = تحذير باقة. */
enum class NetKind { UNMETERED, METERED, OFFLINE }

class AppState(context: Context) {
  val appContext: Context = context.applicationContext
  // بوابة تسجيل مفتاح الجهاز: بعد مسح البرنامج المفتاح جديد
  // والخادم عنده القديم، فأي طلب موقّع قبل تسجيل الجديد
  // يترفض 401 ويخرج المستخدم أول مرة ويدخل تاني مرة.
  @Volatile private var deviceKeyRegistering = false

  init {
    // نسخة التطبيق الحقيقية من النظام من أول لحظة، عشان مقارنة
    // التحديث الإجباري والهيدر ما يستخدموش رقم ثابت قديم أبدًا.
    // النشر 1.0.73: مفيش تنكّر برقم أقدم، والخادم يقبلها صراحة.
    Api.appVersion = runCatching {
      appContext.packageManager
        .getPackageInfo(appContext.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "1.0.74" }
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
    val latest = normalizeTajweedReportLatest10(report) ?: report
    tajweedReport = latest
    store.saveTajweedReport(username, latest)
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
  // شاشة الحظر تظهر فورًا حتى لو الخادم رفض الدخول نفسه بـ403
  // من غير جلسة؛ ولو فيه جلسة محدودة الاستطلاع يفكها عند فك الحظر.
  var banGate by mutableStateOf(me?.banned == true)
  // حسابات عائلية بنفس الجيميل (1.0.74): null يعني لسه ما
  // اتجابتش أو الخادم ما يعرفش الميزة، وقسم «تبديل الحساب» في
  // الإعدادات ما يظهرش إلا لو الصلاحية مفعّلة أو فيه حسابات
  // إضافية فعلًا (FamilyProfilesState.visible).
  var familyProfiles by mutableStateOf<FamilyProfilesState?>(null)
  var familyBusy by mutableStateOf(false)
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
  var updateRequired by mutableStateOf(false)
  // تبويب شاشة حسابي: 0 حسابي، 1 تبرع، 2 شحن، 3 سحب، 4 إثبات سحب. الضغط على عدّاد
  // الجواهر يفتح السحب مباشرة.
  var accountTab by mutableIntStateOf(0)
  var theme by mutableStateOf(runCatching { store.theme }.getOrDefault("dark"))
  var shape by mutableStateOf(runCatching { store.shape }.getOrDefault("emerald"))
  var reciter by mutableStateOf(runCatching { ReciterPlayer.normalizeFolder(store.reciter) }.getOrDefault("Alafasy_64kbps"))
  var language by mutableStateOf(runCatching { store.language }.getOrDefault("ar"))
  var font by mutableStateOf(runCatching { store.font }.getOrDefault("naskh_medium"))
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
        normalizeLeaderboard(
          List(a.length()) { a.optJSONObject(it) ?: JSONObject() }
        )
      } ?: emptyList()
    }
  )
  var leaderboardMeByPeriod by mutableStateOf<Map<String, JSONObject?>>(
    listOf("daily", "weekly", "monthly").associateWith { p -> runCatching { store.cachedJson("lb_me_$p") }.getOrNull() }
  )
  // مكافآت الترتيب التجريبية: إعدادات الأدمن محفوظة محليًا لحد ما
  // الخادم يدعم مفاتيحها عند النشر، ولو الخادم بعتها تبقى هي المرجع.
  var leaderboardRewardConfig by mutableStateOf(
    LeaderboardRewardConfig.fromJson(
      runCatching { store.cachedJson("leaderboard_reward_config") }.getOrNull()
    ) ?: LeaderboardRewardConfig()
  )
  var donationConfig by mutableStateOf(
    DonationConfig.fromJson(
      runCatching { store.cachedJson("donation_config") }.getOrNull()
    ) ?: DonationConfig()
  )
  var dailyTasksConfig by mutableStateOf(
    DailyTasksConfig.fromJson(
      runCatching { store.cachedJson("daily_tasks_config") }.getOrNull()
    ) ?: DailyTasksConfig.fromJson(
      runCatching { store.cachedConfig?.optJSONObject("settings") }.getOrNull()
    ) ?: DailyTasksConfig()
  )
  var dailyTaskState by mutableStateOf(
    dailyTaskStateForPeriod(
      me?.dailyTasks ?: runCatching {
        me?.username?.takeIf { it.isNotBlank() }?.let { username ->
          DailyTaskState.fromJson(store.cachedJson("daily_tasks_state_$username"))
        }
      }.getOrNull(),
      System.currentTimeMillis(),
      dailyTasksConfig,
    )
  )
  var dailyTaskClaiming by mutableStateOf<Set<String>>(emptySet())
  var dailyTaskResetting by mutableStateOf(false)
  // مفتاح فترة ما قبل تصفير الأدمن «على الضبط» على جهاز
  // الأدمن نفسه: أي رد قديم بالمفتاح ده بعد نجاح التصفير
  // يتجاهل، فالاستلامات القديمة ما ترجعش بالدمج العادي
  // حتى لو رد التصفير ما جابش period_key الجديد ولسه
  // مستنيين الاستطلاع اللي بعده يجيبه.
  private var dailyTaskResetGuardKey: String = ""
  var memorizationTasksConfig by mutableStateOf(
    com.iqra.app.data.MemorizationTasksConfig.fromJson(
      runCatching { store.cachedJson("memorization_tasks_config") }.getOrNull()
    ) ?: com.iqra.app.data.MemorizationTasksConfig.fromJson(
      runCatching { store.cachedConfig?.optJSONObject("settings") }.getOrNull()
    ) ?: com.iqra.app.data.MemorizationTasksConfig()
  )
  var memorizationTaskClaiming by mutableStateOf<Set<String>>(emptySet())
  // حالة مهام الحفظ والمراجعة من الخادم: period_key بتاعها
  // بيتصفر مع «على الضبط» لجيل #rN زي مهام القراءة بالضبط،
  // فالاستلامات والتقدم قبل التصفير ما يرجعوش محليًا.
  var memorizationTaskState by mutableStateOf(
    me?.memorizationTasks ?: runCatching {
      me?.username?.takeIf { it.isNotBlank() }?.let { username ->
        MemorizationTaskState.fromJson(
          store.cachedJson("memorization_tasks_state_$username"))
      }
    }.getOrNull() ?: MemorizationTaskState()
  )
  private var memorizationTaskResetGuardKey: String = ""
  var wirdiConfig by mutableStateOf(
    com.iqra.app.data.WirdiConfig.fromJson(
      runCatching { store.cachedJson("wirdi_config") }.getOrNull()
    ) ?: com.iqra.app.data.WirdiConfig.fromJson(
      runCatching { store.cachedConfig?.optJSONObject("settings") }.getOrNull()
    ) ?: com.iqra.app.data.WirdiConfig()
  )
  // حفظ ومراجعة: تحكم أدمن في الخانة كلها، وسجل محلي لكل حساب
  // لحد خادم النشر. لا جواهر ولا خبرة ولا ليفل من الوضع ده.
  var memorizationConfig by mutableStateOf(
    MemorizationConfig.fromJson(
      runCatching { store.cachedJson("memorization_config") }.getOrNull(),
      MemorizationConfig(maxDurationDays = donationConfig.maxDurationDays),
    ) ?: MemorizationConfig.fromJson(
      runCatching { store.cachedConfig?.optJSONObject("settings") }.getOrNull(),
      MemorizationConfig(maxDurationDays = donationConfig.maxDurationDays),
    ) ?: MemorizationConfig(
      maxDurationDays = donationConfig.maxDurationDays,
    )
  )
  // ترتيب الحفظ والمراجعة بالتفاح: تحكم مستقل وكاش لكل فترة،
  // وتفاحي المحلي من آيات مكتملة بالبوابة لحد خادم النشر.
  var memorizationLeaderboardConfig by mutableStateOf(
    MemorizationLeaderboardConfig.fromJson(
      runCatching {
        store.cachedJson("memorization_leaderboard_config")
      }.getOrNull(),
    ) ?: MemorizationLeaderboardConfig.fromJson(
      runCatching { store.cachedConfig?.optJSONObject("settings") }
        .getOrNull(),
    ) ?: MemorizationLeaderboardConfig(),
  )
  var memorizationLeaderboardByPeriod by
    mutableStateOf<Map<String, List<JSONObject>>>(
      listOf("daily", "weekly", "monthly").associateWith { p ->
        runCatching { store.cachedArray("mem_lb_$p") }.getOrNull()
          ?.let { a ->
            normalizeMemorizationLeaderboard(
              List(a.length()) { a.optJSONObject(it) ?: JSONObject() },
            )
          } ?: emptyList()
      },
    )
  var memorizationLeaderboardMeByPeriod by
    mutableStateOf<Map<String, JSONObject?>>(
      listOf("daily", "weekly", "monthly").associateWith { p ->
        runCatching { store.cachedJson("mem_lb_me_$p") }.getOrNull()
      },
    )
  var memorizationLeaderboardMetaByPeriod by
    mutableStateOf<Map<String, JSONObject?>>(
      listOf("daily", "weekly", "monthly").associateWith { p ->
        runCatching { store.cachedJson("mem_lb_meta_$p") }.getOrNull()
      },
    )
  // أحداث تفاح محلية: كل حدث آية مكتملة بمعرّف فريد، فإعادة
  // الإرسال أو إعادة فتح الجلسة ما تزودش التفاح مرتين. الإبطال
  // في نفس الجلسة يشيل حدثه. الخادم عند النشر هو المرجع.
  var memorizationAppleEvents by mutableStateOf<List<JSONObject>>(
    runCatching { store.cachedArray("memorization_apple_events") }
      .getOrNull()?.let { a ->
        List(a.length()) { a.optJSONObject(it) ?: JSONObject() }
      } ?: emptyList(),
  )
  // سجل الأب المحلي: يظهر بعد أول مهمة ويفضل بعد ما الجارية
  // تختفي، مربوط بالحساب فالابن ما يشوفش سجل أبوه.
  var fatherEncouragementHistory by
    mutableStateOf<List<EncouragementTask>>(emptyList())
  var fatherHistoryLoadedFor by mutableStateOf<String?>(null)
  var memorizationLogs by mutableStateOf<List<MemorizationSessionLog>>(emptyList())
  var adminMemorizationLogs by mutableStateOf<List<MemorizationSessionLog>>(emptyList())
  var memorizationActive by mutableStateOf(false)
  var memorizationProgressPercent by mutableIntStateOf(0)
  var memorizationRemainingRepetitions by mutableIntStateOf(3)
  var memorizationApplePulse by mutableIntStateOf(0)
  var memorizationWatermelonPulse by mutableIntStateOf(0)
  // مركز أيقونة التفاحة/البطيخة في الشريط العلوي بإحداثيات
  // الشاشة الفيزيائية (positionInRoot)، عشان الفاكهة الطايرة
  // تنتهي فوق أيقونتها نفسها بالضبط مهما كان مقاس الشاشة.
  var memorizationAppleIconCenterInRoot by
    mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
  var memorizationWatermelonIconCenterInRoot by
    mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
  private val memorizationSyncInFlight =
    java.util.Collections.synchronizedSet(mutableSetOf<String>())
  var leaderboardRewardMetaByPeriod by mutableStateOf<Map<String, JSONObject?>>(
    listOf("daily", "weekly", "monthly").associateWith { p ->
      runCatching { store.cachedJson("lb_reward_meta_$p") }.getOrNull()
    }
  )
  // دعم أول 3 في الترتيبين: مرة واحدة لكل شخص في كل فترة وكل
  // ترتيب، ويقدر يدعم التلاتة كلهم. المفتاح فيه بداية الفترة
  // فيتصفر لوحده مع تجديدها. الخادم عند النشر هو المرجع.
  var leaderboardSupportGiven by mutableStateOf<Set<String>>(
    runCatching { store.cachedJson("leaderboard_support_given") }
      .getOrNull()?.optJSONArray("keys")?.let { a ->
        List(a.length()) { a.optString(it) }.filter { it.isNotBlank() }
          .toSet()
      } ?: emptySet(),
  )
  var leaderboardSupportCounts by mutableStateOf<Map<String, Long>>(
    runCatching { store.cachedJson("leaderboard_support_counts") }
      .getOrNull()?.let { obj ->
        val map = mutableMapOf<String, Long>()
        val keys = obj.keys()
        while (keys.hasNext()) {
          val k = keys.next(); map[k] = obj.optLong(k)
        }
        map
      } ?: emptyMap(),
  )
  // متابعة من الترتيب: مفتاح "المتابِع:المتابَع" محليًا لحد
  // خادم النشر، والإشعار عند انتهاء قراءة المتابَع بس.
  var followedUsers by mutableStateOf<Set<String>>(
    runCatching { store.cachedJson("followed_users") }
      .getOrNull()?.optJSONArray("keys")?.let { a ->
        List(a.length()) { a.optString(it) }.filter { it.isNotBlank() }
          .toSet()
      } ?: emptySet(),
  )
  fun isFollowing(target: String): Boolean =
    "${me?.username.orEmpty()}:$target" in followedUsers
  fun setFollowing(target: String, follow: Boolean): Boolean {
    val meName = me?.username.orEmpty()
    if (meName.isBlank() || target.isBlank() || target == meName) return false
    val key = "$meName:$target"
    followedUsers = if (follow) followedUsers + key else followedUsers - key
    store.putCachedJson(
      "followed_users",
      JSONObject().put("keys", JSONArray().also { arr ->
        followedUsers.forEach { arr.put(it) }
      }),
    )
    return true
  }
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
  var adminManualExpenses by mutableStateOf<List<ManualExpense>>(emptyList())
  private var adminManualExpensesOwner = ""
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
  var adminPersonDonations by mutableStateOf<List<JSONObject>>(
    runCatching { store.cachedArray("admin_person_donations") }.getOrNull()?.let { a ->
      List(a.length()) { a.optJSONObject(it) ?: JSONObject() }
    } ?: emptyList()
  )
  var adminDonationStats by mutableStateOf<JSONObject?>(
    runCatching { store.cachedJson("admin_donation_stats") }.getOrNull()
  )
  var adminPendingDonations by mutableIntStateOf(0)
  private val knownAdminDonationIds = mutableSetOf<String>()
  private var adminDonationsPrimed = false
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
    return fromServer.ifEmpty { Reminder.defaultBootPhrases }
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
    if (loggedIn && !DeviceKey.registered) {
      deviceKeyRegistering = true
      scope.launch {
        try {
          repeat(5) { attempt ->
            if (!DeviceKey.registered) {
              runCatching {
                Api.registerDeviceKey(
                  DeviceKey.publicKeyBase64(), store.deviceId)
                DeviceKey.markRegistered(appContext)
              }
              if (!DeviceKey.registered && attempt < 4) {
                kotlinx.coroutines.delay(700L * (attempt + 1))
              }
            }
          }
        } finally {
          deviceKeyRegistering = false
        }
        if (DeviceKey.registered) {
          runCatching { refreshMe() }
          runCatching { pollOnce() }
          prefetchScreens()
        }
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
        runCatching { refreshFamilyProfiles() }
        kotlinx.coroutines.delay(2_000)
        runCatching { prefetchScreens() }
      }
    }
    // إذاعة الأدمن توصل فورًا أثناء فتح التطبيق: فحص دوري خفيف كل 15
    // ثانية، والجديد يظهر في الجرس ويطلع إشعار نظام. أول فحص بلا إشعار
    // عشان القديم ما يزحمش، واللي ييجي والتطبيق مقفول يظهر في الجرس
    // عند الفتح من نفس الفحص.
    Api.onUpdateRequired = {
      // 426 من الخادم = النسخة دي ما عادتش مقبولة: نقفل على
      // شاشة التحديث ونوقف أي جلسة قراءة شغالة فورًا.
      updateRequired = true
      readingStopSignal++
    }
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
          .filter { !broadcastExpired(it) }
          .filter { it.strOf("id", "_id") !in deleted }
        refreshUnread()
      }
    }
    // كاش ترتيب فترة خلصت (امبارح بعد نص الليل مثلًا) ما يتعرضش
    // على إنه ترتيب النهاردة لحد ما التحديث ينجح.
    runCatching { pruneExpiredLeaderboardCache() }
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
    // صاحب الجلسة المحفوظة هو المرجع: لحظة تبديل حساب عائلي
    // store.username بقى الجديد وme لسه القديم، فجواهر معلقة
    // اللي ماشي ما تتزودش على رصيد اللي جاي.
    val owner = store.username?.takeIf { it.isNotBlank() }
      ?: me?.username.orEmpty()
    return store.pendingCompletions()
      .filter {
        val itemOwner = it.optString("username")
        itemOwner.equals(owner, ignoreCase = true) ||
          (itemOwner.isBlank() && owner == me?.username)
      }
      // نفس الآية مكررة في طابور قديم تتحسب مرة واحدة بس،
      // زي ما الخادم بيصرفها مرة واحدة بمفتاح الآية.
      .distinctBy {
        "${it.optInt("khatma", 1)}:${it.optInt("surah")}:${it.optInt("ayah")}"
      }
      .sumOf { it.optLong("correct_letters") }
  }

  private fun pendingDonationsArray(
    donations: List<com.iqra.app.data.PendingDonation>,
  ): JSONArray = JSONArray().also { arr ->
    donations.forEach { d ->
      arr.put(JSONObject()
        .put("id", d.id)
        .put("donor_name", d.donorName)
        .put("recipient_name", d.recipientName)
        .put("amount_gems", d.amountGems)
        .put("required_pages", d.requiredPages)
        .put("completed_pages", d.completedPages)
        .put("duration_days", d.durationDays)
        .put("created_at", d.createdAtMs)
        .put("expires_at", d.expiresAtMs))
    }
  }

  private fun hasOutgoingDonations(json: JSONObject): Boolean {
    val userObj = json.optJSONObject("user")
      ?: json.optJSONObject("me") ?: json
    val keys = listOf(
      "outgoing_donations", "my_pending_donations",
      "sent_donations", "donations_in_progress",
      "active_sent_donations",
    )
    return keys.any { userObj.has(it) || json.has(it) }
  }

  private fun hasEncouragementTasks(
    json: JSONObject,
    incoming: Boolean,
  ): Boolean {
    val userObj = json.optJSONObject("user")
      ?: json.optJSONObject("me") ?: json
    val keys = if (incoming) {
      listOf(
        "incoming_encouragements", "encouragement_tasks_received",
        "child_encouragement_tasks", "memorization_tasks_received",
        "received_encouragement_tasks",
      )
    } else {
      listOf(
        "outgoing_encouragements", "encouragement_tasks_sent",
        "child_encouragement_tasks_sent", "memorization_tasks_sent",
        "sent_encouragement_tasks",
      )
    }
    return keys.any { userObj.has(it) || json.has(it) }
  }

  fun applyMe(json: JSONObject, keepLocalGems: Boolean = false) {
    // أوامر لوحة القفل من الأدمن (قفل/فتح/تغيير كلمة سر/تعطيل/
    // إزالة) توصل مع حسابي والاستطلاع وتتطبق فورًا على الجهاز
    json.optJSONObject("child_lock")?.let {
      runCatching { ChildLock.applyRemote(appContext, it) }
    }
    val parsed = parseMe(json)
    // لو الرد ناقص (زي رد إتمام آية) منكملش على القديم غلط
    var merged = if (parsed.username.isBlank() && me != null) {
      me!!.copy(
        gems = if (json.has("gems")) parsed.gems else me!!.gems,
        totalGems = if (json.has("total_gems")) parsed.totalGems else me!!.totalGems,
        readingXpGems = parsed.readingXpGems ?: me!!.effectiveReadingXpGems,
        banned = if (json.has("banned") || json.has("is_banned")) parsed.banned else me!!.banned,
        banReason = if (json.has("ban_reason") || json.has("reason")) parsed.banReason else me!!.banReason,
        totalWithdrawnGems = parsed.totalWithdrawnGems
          ?: me!!.totalWithdrawnGems,
        totalProgramDonationsGems = parsed.totalProgramDonationsGems
          ?: me!!.totalProgramDonationsGems,
        pendingDonations = if (
          json.has("pending_donations") || json.has("donation_challenges")
        ) parsed.pendingDonations else me!!.pendingDonations,
        outgoingDonations = if (hasOutgoingDonations(json)) {
          parsed.outgoingDonations
        } else me!!.outgoingDonations,
        dailyTasks = parsed.dailyTasks ?: me!!.dailyTasks,
        memorizationTasks = parsed.memorizationTasks
          ?: me!!.memorizationTasks,
        incomingEncouragements = if (
          hasEncouragementTasks(json, incoming = true)
        ) parsed.incomingEncouragements else me!!.incomingEncouragements,
        outgoingEncouragements = if (
          hasEncouragementTasks(json, incoming = false)
        ) parsed.outgoingEncouragements else me!!.outgoingEncouragements,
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
        leaderboardByPeriod = listOf("daily", "weekly", "monthly")
          .associateWith { emptyList() }
        leaderboardMeByPeriod = listOf("daily", "weekly", "monthly")
          .associateWith { null }
        leaderboardRewardMetaByPeriod =
          listOf("daily", "weekly", "monthly").associateWith { null }
        proofs = emptyList(); myWithdrawals = emptyList()
        adminStats = null; adminUsers = emptyList()
        adminWithdrawals = emptyList(); adminBroadcastsList = emptyList()
        adminBannedUsers = emptyList(); adminPendingWithdrawals = 0
        adminPersonDonations = emptyList(); adminDonationStats = null
        adminPendingDonations = 0; knownAdminDonationIds.clear()
        dailyTaskState = dailyTaskStateForPeriod(
          null, System.currentTimeMillis(), dailyTasksConfig)
        dailyTaskClaiming = emptySet()
        dailyTaskResetGuardKey = ""
        memorizationTaskState = MemorizationTaskState()
        memorizationTaskClaiming = emptySet()
        memorizationTaskResetGuardKey = ""
        memorizationLogs = emptyList()
        adminMemorizationLogs = emptyList()
        memorizationActive = false
        memorizationProgressPercent = 0
        adminDonationsPrimed = false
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
      val sameUser = localBefore != null &&
        (merged.username.isBlank() || merged.username == localBefore.username)
      // رصيد الخادم هو المرجع الوحيد للجواهر القابلة للسحب.
      // مكافآت مهام التجريبية المحلية القديمة لا تتزود فوقه أبدًا
      // عند النشر، فلا يظهر رصيد وهمي الخادم ما يعرفوش.
      if (!identityChanged && sameUser) refreshDailyTaskPeriod()
      val candGems = merged.gems + pending
      val candTotal = merged.totalGems + pending
      // المعلقة دي قراءة بس، فهي وحدها اللي تزود خبرة الليفل.
      // أي زيادة رصيد من مكافأة/أدمن/تبرع ما تدخلش هنا.
      val candXp = if (merged.readingXpGems == null && sameUser) {
        // خادم قديم بلا حقل خبرة: نحافظ على خبرة القراءة المحلية
        // كما هي، فزيادة رصيد مكافأة/أدمن/تبرع لا تتحول لخبرة.
        localBefore!!.effectiveReadingXpGems
      } else {
        merged.effectiveReadingXpGems + pending
      }
      merged = merged.copy(
        gems = if (keepLocalGems && sameUser) {
          maxOf(candGems, localBefore!!.gems)
        } else candGems,
        totalGems = if (keepLocalGems && sameUser) {
          maxOf(candTotal, localBefore!!.totalGems)
        } else candTotal,
        readingXpGems = if (merged.readingXpGems == null && sameUser) {
          maxOf(candXp, localBefore!!.effectiveReadingXpGems)
        } else candXp,
      )
    }
    if (merged.readingXpGems == null && localBefore != null &&
      merged.username == localBefore.username) {
      merged = merged.copy(
        readingXpGems = localBefore.effectiveReadingXpGems)
    }
    // الموضع أحادي الاتجاه: تقدم محلي (آيات مكتملة لسه بتتزامن) لا
    // يرجع للخلف أبدًا بسبب رد خادم أقدم. سبب فقدان موضع أحمد قبل كده.
    val local = me
    val uname = merged.username.ifBlank { local?.username ?: "" }
    val stored = store.loadProgress(uname) ?: db.loadProgress(uname)
    val pendingNext = store.pendingCompletions()
      .filter {
        val itemOwner = it.optString("username")
        itemOwner == uname ||
          (itemOwner.isBlank() && uname == local?.username)
      }
      .map { item ->
        val (ns, na, nk) = Quran.nextPosition(
          item.optInt("surah"), item.optInt("ayah"),
          item.optInt("khatma", merged.khatma))
        Triple(ns, na, nk)
      }
    val candidates = listOfNotNull(
      // موضع الحساب اللي ماشي ما يورثش للحساب اللي جاي أبدًا:
      // تبديل حساب عائلي كان هيحط الطفل عند موضع أبوه لو أتقدم.
      local?.takeIf { it.username == uname }
        ?.let { Triple(it.surah, it.ayah, it.khatma) },
      stored,
    ) + pendingNext
    for ((s, a, k) in candidates) {
      if (aheadOf(s, a, k, merged.surah, merged.ayah, merged.khatma)) {
        merged = merged.copy(surah = s, ayah = a, khatma = k)
      }
    }
    if (localBefore != null && merged.username == localBefore.username) {
      merged = merged.copy(
        totalWithdrawnGems = merged.totalWithdrawnGems
          ?: localBefore.totalWithdrawnGems,
        totalProgramDonationsGems = merged.totalProgramDonationsGems
          ?: localBefore.totalProgramDonationsGems,
      )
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
    val userObj = json.optJSONObject("user") ?: json.optJSONObject("me") ?: json
    val hasPendingDonations = userObj.has("pending_donations") ||
      userObj.has("donation_challenges") || json.has("pending_donations") ||
      json.has("donation_challenges")
    if (!hasPendingDonations && localBefore != null &&
      merged.username == localBefore.username) {
      merged = merged.copy(pendingDonations = localBefore.pendingDonations)
    }
    if (!hasOutgoingDonations(json) && localBefore != null &&
      merged.username == localBefore.username) {
      merged = merged.copy(outgoingDonations = localBefore.outgoingDonations)
    }
    if (!hasEncouragementTasks(json, incoming = true) &&
      localBefore != null && merged.username == localBefore.username) {
      merged = merged.copy(
        incomingEncouragements = localBefore.incomingEncouragements,
      )
    }
    if (!hasEncouragementTasks(json, incoming = false) &&
      localBefore != null && merged.username == localBefore.username) {
      merged = merged.copy(
        outgoingEncouragements = localBefore.outgoingEncouragements,
      )
    }
    if (merged.username.isNotBlank() &&
      (localBefore == null || merged.username == localBefore.username)) {
      // parsed.dailyTasks بس دليل إن الخادم بعت حالة مهام فعلًا؛
      // الحالة المحلية الموروثة في merged لا تؤكد الخادم.
      if (parsed.dailyTasks != null) {
        mergeServerDailyTasks(parsed.dailyTasks)
      } else {
        refreshDailyTaskPeriod()
      }
      if (parsed.memorizationTasks != null) {
        mergeServerMemorizationTasks(parsed.memorizationTasks)
      }
      merged = merged.copy(
        dailyTasks = dailyTaskState,
        memorizationTasks = memorizationTaskState,
      )
    } else if (merged.username.isNotBlank()) {
      // تبديل حساب (عائلي بنفس الجيميل أو دخول حساب تاني): حالة
      // مهام اللي ماشي ما تفضلش معروضة للي جاي ولا تتكتب في
      // كاشه. نبدأ من حالة اللي جاي المحفوظة باسمه (أو فاضية)
      // وبعدين ندمج حالة الخادم فوقها زي أي دخول جديد.
      dailyTaskResetGuardKey = ""
      memorizationTaskResetGuardKey = ""
      dailyTaskState = dailyTaskStateForPeriod(
        runCatching {
          DailyTaskState.fromJson(
            store.cachedJson("daily_tasks_state_${merged.username}"))
        }.getOrNull(),
        System.currentTimeMillis(), dailyTasksConfig,
      ).copy(
        ownerUsername = merged.username,
        ownerUserId = merged.userId,
      )
      memorizationTaskState = (runCatching {
        MemorizationTaskState.fromJson(
          store.cachedJson("memorization_tasks_state_${merged.username}"))
      }.getOrNull() ?: MemorizationTaskState())
        .copy(ownerUsername = merged.username)
      if (parsed.dailyTasks != null) {
        mergeServerDailyTasks(parsed.dailyTasks)
      }
      if (parsed.memorizationTasks != null) {
        mergeServerMemorizationTasks(parsed.memorizationTasks)
      }
      dailyTaskClaiming = emptySet()
      memorizationTaskClaiming = emptySet()
      merged = merged.copy(
        dailyTasks = dailyTaskState,
        memorizationTasks = memorizationTaskState,
      )
    }
    me = merged
    if (merged.username.isNotBlank() &&
      merged.username != localBefore?.username) {
      loadMemorizationLogs(merged.username)
    }
    if (merged.banned && localBefore?.banned != true) {
      // الحظر وصل أثناء جلسة: المايك يقف فعلًا مش الشاشة بس
      readingStopSignal++
      readingActive = false
    }
    banGate = merged.banned
    val incomingTajweed = extractTajweedReport(json)
    if (incomingTajweed != null) {
      applyTajweedReport(incomingTajweed, merged.username)
    } else if (merged.username.isNotBlank() &&
      merged.username != localBefore?.username
    ) {
      // تبديل حساب: تقرير اللي قبله ما يورثش للي بعده أبدًا.
      tajweedReport = normalizeTajweedReportLatest10(store.tajweedReport(merged.username))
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
      .put("total_gems", merged.totalGems).put("reading_xp_gems", merged.effectiveReadingXpGems).put("level", merged.level)
      .put("level_bonus", merged.levelBonus).put("is_admin", merged.isAdmin)
      .put("banned", merged.banned).put("ban_reason", merged.banReason).put("avatar_url", merged.avatarUrl ?: "")
      .put("pending_donations", pendingDonationsArray(merged.pendingDonations))
      .put("outgoing_donations", pendingDonationsArray(merged.outgoingDonations))
      .put(
        "incoming_encouragements",
        EncouragementTask.listToJson(merged.incomingEncouragements),
      )
      .put(
        "outgoing_encouragements",
        EncouragementTask.listToJson(merged.outgoingEncouragements),
      )
      .put("daily_tasks", dailyTaskState.toJson())
      .put("memorization_tasks", memorizationTaskState.toJson())
      .put("total_withdrawn_gems", merged.totalWithdrawnGems ?: JSONObject.NULL)
      .put("total_program_donations_gems", merged.totalProgramDonationsGems ?: JSONObject.NULL)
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

  /** رد خادم صريح بالحظر: نقفل التطبيق على شاشة الحظر فورًا
   *  ونحفظ السبب، من غير مسح الحساب أو الجواهر. */
  fun handleBannedException(e: ApiException): Boolean {
    if (!e.banned) return false
    val current = me
    val username = current?.username?.takeIf { it.isNotBlank() }
      ?: store.username.orEmpty()
    me = (current ?: Me(username = username)).copy(
      banned = true,
      banReason = e.banReason.ifBlank { current?.banReason.orEmpty() },
    )
    banGate = true
    readingActive = false
    readingStopSignal++
    store.cachedMe = JSONObject()
      .put("username", me!!.username)
      .put("display_name", me!!.displayName)
      .put("user_id", me!!.userId)
      .put("gems", me!!.gems)
      .put("total_gems", me!!.totalGems)
      .put("reading_xp_gems", me!!.effectiveReadingXpGems)
      .put("level", me!!.level)
      .put("level_bonus", me!!.levelBonus)
      .put("is_admin", me!!.isAdmin)
      .put("banned", true)
      .put("ban_reason", me!!.banReason)
      .put("avatar_url", me!!.avatarUrl ?: "")
      .put("pending_donations", pendingDonationsArray(me!!.pendingDonations))
      .put("outgoing_donations", pendingDonationsArray(me!!.outgoingDonations))
      .put(
        "incoming_encouragements",
        EncouragementTask.listToJson(me!!.incomingEncouragements),
      )
      .put(
        "outgoing_encouragements",
        EncouragementTask.listToJson(me!!.outgoingEncouragements),
      )
      .put("daily_tasks", dailyTaskState.toJson())
      .put("memorization_tasks", memorizationTaskState.toJson())
      .put("total_withdrawn_gems", me!!.totalWithdrawnGems ?: JSONObject.NULL)
      .put("total_program_donations_gems", me!!.totalProgramDonationsGems ?: JSONObject.NULL)
      .put("position", JSONObject().put("surah", me!!.surah)
        .put("ayah", me!!.ayah).put("khatma", me!!.khatma))
    return true
  }


  /**
   * 401 واحدة عابرة ما تخرجش الحساب (أحمد 2026-12-28): استلام
   * الهدية كان بيطلق refreshMe واستطلاعًا متوازيين، و401 عابرة
   * من أي واحد فيهم كانت بتطرد المستخدم لشاشة الدخول رغم إن
   * جلسته سليمة. نتأكد بطلب /me تاني بعد مهلة قصيرة، والخروج
   * بس لو التأكيد نفسه رجع 401 (جلسة قديمة/جهاز تاني فعلًا).
   */
  @Volatile private var confirming401 = false
  private suspend fun confirm401ThenLogout() {
    if (confirming401) return
    confirming401 = true
    try {
      kotlinx.coroutines.delay(900)
      if (!loggedIn) return
      try {
        val fresh = Api.me()
        applyMe(fresh)
        return
      } catch (e: ApiException) {
        if (handleBannedException(e) ||
            (e.code != 401 && !(e.code == 409 && e.sessionResetRequired))) return
        // 401 بسبب مفتاح جهاز قديم عند الخادم (تحديث/مسح/حساب
        // تاني على نفس التليفون) ما تطردش المستخدم: نقطة تسجيل
        // المفتاح معفية من التوقيع، فنعيد تسجيل مفتاح الجهاز
        // الحالي بالتوكن نفسه ونتأكد تاني. الخروج بس لو الجهاز
        // مربوط بحساب/جهاز تاني فعلًا أو التأكيد التاني فشل.
        if (!e.deviceMismatch) {
          val healed = runCatching {
            Api.registerDeviceKey(
              DeviceKey.publicKeyBase64(), store.deviceId)
            DeviceKey.markRegistered(appContext)
            applyMe(Api.me())
            true
          }.getOrDefault(false)
          if (healed) return
        }
        logout(expired = true)
      } catch (_: Exception) {
        // عابر: الجلسة تفضل زي ما هي والدورة الجاية تحاول
      }
    } finally {
      confirming401 = false
    }
  }

  suspend fun refreshMe() {
    if (refreshingMe || deviceKeyRegistering) return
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
      if (!handleBannedException(e) && (e.code == 401 ||
            (e.code == 409 && e.sessionResetRequired))) confirm401ThenLogout()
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
        val cur = parts(current); val min = parts(minV)
        val n = maxOf(cur.size, min.size)
        updateRequired = (0 until n).firstNotNullOfOrNull { i ->
          val a = cur.getOrElse(i) { 0 }; val b = min.getOrElse(i) { 0 }
          if (a != b) a < b else null
        } ?: false
        if (updateRequired) readingStopSignal++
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
      Reminder.syncBootPhraseConfig(
        appContext, c.optJSONObject("settings") ?: c)
      DonationConfig.fromJson(
        c.optJSONObject("settings") ?: c, donationConfig,
      )?.let { cfg ->
        donationConfig = cfg
        store.putCachedJson("donation_config", cfg.toJson())
        if (memorizationConfig.maxDurationDays != cfg.maxDurationDays) {
          memorizationConfig = memorizationConfig.copy(
            maxDurationDays = cfg.maxDurationDays,
          ).normalized()
          store.putCachedJson(
            "memorization_config", memorizationConfig.toJson(),
          )
        }
      }
      LeaderboardRewardConfig.fromJson(c.optJSONObject("settings"))?.let { cfg ->
        leaderboardRewardConfig = cfg
        store.putCachedJson("leaderboard_reward_config", cfg.toJson())
      }
      MemorizationLeaderboardConfig.fromJson(
        c.optJSONObject("settings"),
      )?.let { cfg -> saveMemorizationLeaderboardConfig(cfg) }
      com.iqra.app.data.MemorizationTasksConfig.fromJson(
        c.optJSONObject("settings") ?: c,
      )?.let { cfg ->
        memorizationTasksConfig = cfg
        store.putCachedJson("memorization_tasks_config", cfg.toJson())
      }
      com.iqra.app.data.WirdiConfig.fromJson(
        c.optJSONObject("settings") ?: c,
      )?.let { cfg ->
        wirdiConfig = cfg
        store.putCachedJson("wirdi_config", cfg.toJson())
        Reminder.schedulePrayer(appContext)
      }
      DailyTasksConfig.fromJson(c.optJSONObject("settings") ?: c, dailyTasksConfig)?.let { cfg ->
        dailyTasksConfig = cfg
        store.putCachedJson("daily_tasks_config", cfg.toJson())
        refreshDailyTaskPeriod()
      }
      MemorizationConfig.fromJson(
        c.optJSONObject("settings") ?: c, memorizationConfig,
      )?.let { cfg ->
        memorizationConfig = cfg
        store.putCachedJson("memorization_config", cfg.toJson())
        if (donationConfig.maxDurationDays != cfg.maxDurationDays) {
          donationConfig = donationConfig.copy(
            maxDurationDays = cfg.maxDurationDays,
          ).normalized()
          store.putCachedJson("donation_config", donationConfig.toJson())
        }
        if (!cfg.enabled && screen == Screen.MEMORIZATION) {
          memorizationActive = false
          screen = Screen.READING
        }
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
    // تسجيل مفتاح توقيع الجهاز يخلص الأول قبل أي طلب تاني:
    // بعد مسح البرنامج المفتاح جديد، والطلبات المتوازية قبله
    // كانت بتترفض بتوقيع قديم وتخرج المستخدم أول مرة.
    deviceKeyRegistering = true
    try {
      var registered = false
      repeat(3) { attempt ->
        if (!registered) {
          registered = runCatching {
            Api.registerDeviceKey(
              DeviceKey.publicKeyBase64(), store.deviceId)
            DeviceKey.markRegistered(appContext)
            true
          }.getOrDefault(false)
          if (!registered && attempt < 2) {
            kotlinx.coroutines.delay(500L * (attempt + 1))
          }
        }
      }
    } finally {
      deviceKeyRegistering = false
    }
    scope.launch { refreshMe() }
    scope.launch { refreshConfig() }
    scope.launch { flushPending() }
    scope.launch { pollOnce() }
    scope.launch { refreshFamilyProfiles() }
    prefetchScreens()
  }

  // ---- حسابات عائلية بنفس الجيميل (1.0.74) ----

  /**
   * جلب حالة الحسابات العائلية من الخادم. أي فشل (خادم لسه ما
   * يعرفش الميزة، نت عابر) يخفي القسم بهدوء من غير ما يمس
   * الجلسة، والاستطلاع/فتح الإعدادات هيحاول تاني.
   */
  suspend fun refreshFamilyProfiles() {
    if (!loggedIn) return
    runCatching {
      familyProfiles = parseFamilyProfiles(Api.familyProfiles())
    }.onFailure {
      if (it is ApiException && it.code == 404) familyProfiles = null
    }
  }

  fun loadFamilyProfiles() {
    scope.launch { refreshFamilyProfiles() }
  }

  /**
   * إضافة شخص جديد للعيلة بالاسم. يرجع null لو نجحت، أو رسالة
   * الخطأ بالمصري عشان تظهر في مكانها في الإعدادات (ممنوع
   * رسائل طايرة). بعد الإضافة القائمة تتحدث من الخادم فورًا.
   */
  suspend fun addFamilyProfile(displayName: String): String? {
    val name = displayName.trim()
    if (name.length < 2) return "اكتب اسم الشخص الأول"
    if (familyBusy) return null
    familyBusy = true
    return try {
      val res = Api.createFamilyProfile(name)
      // الرد ممكن يبقى حالة العيلة كاملة أو الحساب الجديد بس؛
      // في الحالتين نجيب الحالة من الخادم فالقائمة تبقى صح.
      if (res.has("profiles")) {
        familyProfiles = parseFamilyProfiles(res)
      } else {
        refreshFamilyProfiles()
      }
      actionPulse++
      null
    } catch (e: Exception) {
      e.message ?: "معرفناش نضيف الشخص، حاول تاني"
    } finally {
      familyBusy = false
    }
  }

  /**
   * التبديل لحساب عائلي تاني فورًا من غير تسجيل خروج جوجل:
   * الخادم يرجع توكن الحساب الجديد وحالته زي دخول جوجل،
   * فبنبدل التوكن والهوية ونعيد تحميل حالة التطبيق كلها
   * (جواهر وموضع واسم وترتيب وإشعارات ومهام وحفظ) للحساب
   * الجديد، من غير ما بيانات اللي ماشي تتمسح من الجهاز.
   * يرجع null لو نجح، أو رسالة الخطأ والجلسة تفضل زي ما هي.
   */
  suspend fun switchFamilyProfile(username: String): String? {
    if (familyBusy) return null
    if (username.isBlank() || username == me?.username) return null
    familyBusy = true
    try {
      // جلسة قراءة شغالة تقف، وآخر كلمة وإتمامات اللي ماشي
      // تتثبت وتتزامن بتوكنه قبل ما التوكن يتبدل، فحق حد ما
      // يضيعش ولا يتحسب لغيره.
      readingActive = false
      readingStopSignal++
      memorizationActive = false
      runCatching { store.flushWordProgress() }
      val oldUsername = me?.username.orEmpty()
      runCatching { flushPending() }
      // إتمام قديم بلا صاحب مكتوب: صاحبه هو اللي ماشي، يتختم
      // باسمه قبل التبديل فما يتحسبش للي جاي ولا يضيع.
      if (oldUsername.isNotBlank()) {
        runCatching {
          val pending = store.pendingCompletions()
          if (pending.any { it.optString("username").isBlank() }) {
            store.savePending(pending.map { item ->
              if (item.optString("username").isBlank()) {
                JSONObject(item.toString()).put("username", oldUsername)
              } else item
            })
          }
        }
        // تفاح حفظ قديم بلا صاحب مكتوب: صاحبه اللي ماشي، يتختم
        // باسمه فما يتحسبش في ترتيب اللي جاي ولا يتبعت بتوكنه.
        runCatching {
          if (memorizationAppleEvents.any {
              it.optString("username").isBlank()
            }) {
            memorizationAppleEvents = memorizationAppleEvents.map {
              if (it.optString("username").isBlank()) {
                JSONObject(it.toString()).put("username", oldUsername)
              } else it
            }
            persistList(
              "memorization_apple_events", memorizationAppleEvents)
          }
        }
        // موضع اللي ماشي يفضل محفوظًا باسمه في قاعدة الجهاز
        me?.let { old ->
          runCatching {
            db.saveProgress(old.username, old.surah, old.ayah,
              old.khatma, old.gems, old.totalGems)
          }
        }
      }
      val res = Api.switchFamilyProfile(username)
      val token = res.strOf("token", "access_token")
      val userJson = res.optJSONObject("user") ?: res.optJSONObject("me")
      if (token.isBlank() || userJson == null) {
        return "معرفناش نبدّل الحساب، حاول تاني"
      }
      val newUsername = userJson.strOf("username").ifBlank { username }
      val newUserId = userJson.longOf("user_id")
      // الهوية تتنقل من غير مسح بيانات أي حساب، وكاش عرض اللي
      // ماشي بس هو اللي يتمسح (Store.bindFamilyIdentity).
      store.bindFamilyIdentity(newUsername, newUserId)
      store.token = token
      Api.token = token
      store.username = newUsername
      loggedIn = true
      // حالة الشاشات بتاعة اللي ماشي تتمسح من الذاكرة قبل ما
      // حالة اللي جاي تتطبق، فلا ترتيب ولا إشعار ولا سحب من
      // حساب يظهر لحظة في حساب تاني.
      broadcasts = emptyList(); unreadBroadcasts = 0
      leaderboardByPeriod = listOf("daily", "weekly", "monthly")
        .associateWith { emptyList() }
      leaderboardMeByPeriod = listOf("daily", "weekly", "monthly")
        .associateWith { null }
      leaderboardRewardMetaByPeriod =
        listOf("daily", "weekly", "monthly").associateWith { null }
      memorizationLeaderboardByPeriod =
        listOf("daily", "weekly", "monthly")
          .associateWith { emptyList() }
      memorizationLeaderboardMeByPeriod =
        listOf("daily", "weekly", "monthly")
          .associateWith { null }
      memorizationLeaderboardMetaByPeriod =
        listOf("daily", "weekly", "monthly")
          .associateWith { null }
      proofs = emptyList(); myWithdrawals = emptyList()
      adminStats = null; adminUsers = emptyList()
      adminWithdrawals = emptyList(); adminBroadcastsList = emptyList()
      adminSettings = null; adminBannedUsers = emptyList()
      adminPendingWithdrawals = 0; adminPendingDonations = 0
      adminPersonDonations = emptyList(); adminDonationStats = null
      adminMemorizationLogs = emptyList()
      adminManualExpenses = emptyList()
      adminManualExpensesOwner = ""
      fatherEncouragementHistory = emptyList()
      fatherHistoryLoadedFor = null
      knownPendingIds.clear(); knownUserIds.clear()
      knownAdminDonationIds.clear()
      adminPendingPrimed = false; adminUsersPrimed = false
      adminDonationsPrimed = false
      adminPrefetchStarted = false
      tajweedReport = null
      // حالة اللي جاي كاملة: جواهر وموضع واسم وإعدادات ومهام
      // وحفظ، وapplyMe بيبدل المهام والتجويد وسجل الحفظ باسمه.
      applyMe(userJson)
      if (screen == Screen.ADMIN && me?.canAdmin != true) {
        screen = Screen.SETTINGS
      }
      actionPulse++
      // إعادة تحميل كل حاجة من الخادم بتوكن اللي جاي: حسابي
      // والترتيبين والإثباتات والسحوبات والإشعارات وقائمة العيلة.
      scope.launch { refreshMe() }
      scope.launch { refreshConfig() }
      scope.launch { flushPending() }
      scope.launch { pollOnce() }
      scope.launch { refreshBroadcasts(notify = false) }
      scope.launch { refreshFamilyProfiles() }
      prefetchScreens()
      return null
    } catch (e: Exception) {
      if (e is ApiException) handleBannedException(e)
      return e.message ?: "معرفناش نبدّل الحساب، حاول تاني"
    } finally {
      familyBusy = false
    }
  }

  fun logout(expired: Boolean = false) {
    readingActive = false
    store.clearSession()
    Api.token = null
    loggedIn = false
    banGate = false
    me = null
    familyProfiles = null
    tajweedReport = null
    adminPrefetchStarted = false
    // مفاتيح الفترات تفضل موجودة دايمًا: خريطة فاضية كانت تخلي
    // bumpLeaderboard ما يسجلش أول قراءة بعد الدخول خالص.
    leaderboardByPeriod = listOf("daily", "weekly", "monthly")
      .associateWith { emptyList() }
    leaderboardMeByPeriod = listOf("daily", "weekly", "monthly")
      .associateWith { null }
    leaderboardRewardMetaByPeriod =
      listOf("daily", "weekly", "monthly").associateWith { null }
    proofs = emptyList()
    myWithdrawals = emptyList()
    adminStats = null
    adminUsers = emptyList()
    adminWithdrawals = emptyList()
    adminBroadcastsList = emptyList()
    adminSettings = null
    adminPendingWithdrawals = 0
    dailyTaskClaiming = emptySet()
    memorizationLogs = emptyList()
    adminMemorizationLogs = emptyList()
    memorizationActive = false
    memorizationProgressPercent = 0
    dailyTaskState = dailyTaskStateForPeriod(
      null, System.currentTimeMillis(), dailyTasksConfig)
    adminPersonDonations = emptyList(); adminDonationStats = null
    adminPendingDonations = 0; knownAdminDonationIds.clear()
    adminDonationsPrimed = false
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
    if (!loggedIn || deviceKeyRegistering) return
    var synced = 0
    flushMutex.withLock { synced = flushPendingLocked() }
    if (synced > 0) {
      actionPulse++
      refreshMe()
      // القراءة اللي لسه متزامنة لازم تبان في الترتيب من الخادم
      // على طول، مش تستنى فتح الشاشة أو تحديثها الدوري.
      listOf("daily", "weekly", "monthly")
        .forEach { refreshLeaderboard(it) }
    }
  }

  /**
   * ترميم إتمام معلّق من نسخة قديمة (تحديث من 1.0.72 مثلًا)
   * لصيغة الخادم الحالي، من غير حذف ولا إعادة تثبيت: حقول
   * ناقصة/قيم بره حدود التحقق كانت ترفض أول إتمام 422 وتحجب
   * الطابور كله وراه، فالرصيد المحلي يبان أكبر من رصيد الخادم
   * ومفيش قراءة جديدة تتحسب. البوابة أصلًا ما بتكملش آية إلا
   * كلمة كلمة بالترتيب، فالدقة الكاملة هي عقد الإتمام الشرعي.
   */
  private fun normalizePendingItem(
    raw: JSONObject,
    owner: String,
  ): JSONObject {
    val item = JSONObject(raw.toString())
    if (item.optString("username").isBlank()) {
      item.put("username", owner)
    }
    if (item.optString("idempotency_key").length !in 8..128) {
      item.put("idempotency_key", java.util.UUID.randomUUID().toString())
    }
    // تجويد بصيغة تالفة من نسخة قديمة يرفض الجسم كله 422،
    // وهو تقرير ملاحظات بس فشيله ما يمسش جواهر ولا موضع.
    if (item.has("tajweed") && !item.isNull("tajweed") &&
      item.optJSONObject("tajweed") == null) {
      item.remove("tajweed")
    }
    if (item.optInt("khatma", 0) < 1) {
      item.put("khatma", me?.khatma?.takeIf { it >= 1 } ?: 1)
    }
    val engine = item.optString("engine").lowercase()
    if (engine !in setOf("lite", "full", "asr")) {
      item.put("engine", "lite")
    }
    val accuracy = item.optDouble("accuracy", 0.0)
    if (!accuracy.isFinite() || accuracy < 0.9 || accuracy > 100.0) {
      item.put("accuracy", if (engine == "asr") 0.95 else 1.0)
    } else if (accuracy > 1.0) {
      // دقة قديمة مكتوبة نسبة مئوية (95 بدل 0.95): الخادم
      // بيقسمها، فتطبيعها هنا يمنع خصم جواهر بلا سبب.
      item.put("accuracy", accuracy / 100.0)
    }
    val surah = item.optInt("surah")
    val ayah = item.optInt("ayah")
    var letters = item.optInt("correct_letters", 0)
    if (letters <= 0 && Quran.isLoaded &&
      surah in 1..114 && ayah >= 1) {
      letters = Quran.ayahLetters(surah, ayah) -
        if (Quran.basmalaOffset(surah, ayah) > 0) {
          Quran.lettersOf("بسم الله الرحمن الرحيم")
        } else 0
      if (letters > 0) item.put("correct_letters", letters)
    }
    val minDuration = maxOf(450L, letters.toLong() * 55L)
    if (item.optLong("duration_ms", 0L) < minDuration) {
      item.put("duration_ms", minDuration)
    } else if (item.optLong("duration_ms", 0L) > 86_400_000L) {
      item.put("duration_ms", 86_400_000L)
    }
    // جهاز الإتمام المعلّق القديم لا يحجب الطابور بعد تغيير الجهاز
    item.put("device_id", store.deviceId)
    return item
  }

  /**
   * ترتيب إرسال طابور متراكم: الآيات المتتالية تتقسم مجموعات
   * 20 (حد فجوة الخادم)، وآخر كل مجموعة يتبعت الأول ثم باقيها.
   * الإرسال بالترتيب العادي كان كل إتمام فيه يصطدم بـnonce
   * لسه صادر من إتمام اللي قبله فيترفض بمدة الإصدار ويتأخر
   * الصرف دقائق، والخادم أصلًا يقبل فجوة لحد 20 ويرقّع صفحات
   * اللي في النص بصفر جواهر لحد ما إتماماتها الحقيقية توصل
   * فتتحسب مرة واحدة بمفتاح كل آية. المجموعة المتتالية بس هي
   * اللي تتعامل كده، فمفيش قفز فوق آيات ما اتقرتش.
   */
  private fun orderPendingForSync(
    items: List<JSONObject>,
  ): List<JSONObject> {
    val sorted = items.sortedWith(
      compareBy<JSONObject> { it.optInt("khatma", 1) }
        .thenBy { it.optInt("surah") }
        .thenBy { it.optInt("ayah") }
    ).distinctBy {
      "${it.optInt("khatma", 1)}:${it.optInt("surah")}:${it.optInt("ayah")}"
    }
    fun isNext(a: JSONObject, b: JSONObject): Boolean {
      val s = a.optInt("surah"); val ay = a.optInt("ayah")
      val k = a.optInt("khatma", 1)
      if (s !in 1..114) return false
      val count = com.iqra.app.data.AYAH_COUNTS[s - 1]
      val (ns, na, nk) = when {
        ay < count -> Triple(s, ay + 1, k)
        s < 114 -> Triple(s + 1, 1, k)
        else -> Triple(1, 1, k + 1)
      }
      return b.optInt("surah") == ns && b.optInt("ayah") == na &&
        b.optInt("khatma", 1) == nk
    }
    val out = mutableListOf<JSONObject>()
    var i = 0
    while (i < sorted.size) {
      var j = i
      while (j + 1 < sorted.size && isNext(sorted[j], sorted[j + 1])) j++
      var chunkStart = i
      while (chunkStart <= j) {
        val chunkEnd = minOf(chunkStart + 19, j)
        out.add(sorted[chunkEnd])
        for (t in chunkStart until chunkEnd) out.add(sorted[t])
        chunkStart = chunkEnd + 1
      }
      i = j + 1
    }
    return out
  }

  /** إرسال إتمام واحد مع استرداد nonce/مدة الإصدار، وحفظ أي
   *  nonce جديد على القرص قبل إعادة المحاولة. */
  private suspend fun sendPendingItem(item: JSONObject) {
    val key = item.optString("idempotency_key")
    val letters = item.optInt("correct_letters", 0)
    val issuedWaitMs = (maxOf(400L, letters.toLong() * 20L) + 250L)
      .coerceAtMost(30_000L)
    var attempt = 0
    while (true) {
      try {
        val res = Api.readingComplete(item)
        // حذف من المعلقة قبل تطبيق الرد: جواهرها بقت مؤكدة في
        // عدد الخادم، فلا تُضاف مرة ثانية فوقه.
        store.removePending(key)
        applyCompleteResponse(res)
        return
      } catch (e: ApiException) {
        attempt++
        when {
          // nonce بايظ/متبدل: الخادم واقف على نفس الآية، ناخد
          // الـnonce الحالي ونحفظه ونستنى مدة إصداره ثم نعيد.
          // لو الخادم عدّى الآية ما نحذفش الإتمام: تقدم الموضع
          // وحده مش دليل صرف (مزامنة موضع/ترقيع صفحات)، والإتمام
          // نفسه هو اللي يثبت للخادم إنها اتقرت فيصرفها أو يرد
          // إنها مصروفة قبل كده.
          e.code == 409 && attempt <= 2 -> {
            val next = Api.readingNext()
            val samePosition =
              next.optInt("surah") == item.optInt("surah") &&
                next.optInt("ayah") == item.optInt("ayah") &&
                next.optInt("khatma", item.optInt("khatma", 1)) ==
                  item.optInt("khatma", 1)
            if (!samePosition) throw e
            item.put("nonce", next.strOf("nonce"))
            store.updatePending(item)
            kotlinx.coroutines.delay(issuedWaitMs)
          }
          // مدة إصدار الـnonce: استنى واعيد نفس الإتمام بدل ما
          // يقف الطابور كله وراه لحد الاستطلاع الجاي.
          e.code == 422 && attempt <= 2 -> {
            kotlinx.coroutines.delay(issuedWaitMs)
          }
          else -> throw e
        }
      }
    }
  }

  private suspend fun flushPendingLocked(): Int {
    val owner = me?.username?.takeIf { it.isNotBlank() }
      ?: store.username.orEmpty()
    if (owner.isBlank()) {
      pendingCount = store.pendingCompletions().size
      return 0
    }
    // إتمامات حساب تاني على نفس الجهاز تفضل مكانها لحد ما
    // صاحبها يرجع؛ لا تتبعت بتوكن غيره ولا تتمسح ولا تحجب
    // إتمامات الحساب الحالي اللي وراها.
    val mine = store.pendingCompletions().filter {
      val itemOwner = it.optString("username")
      itemOwner.isBlank() || itemOwner.equals(owner, ignoreCase = true)
    }
    if (mine.isEmpty()) {
      pendingCount = store.pendingCompletions().size
      return 0
    }
    val normalized = mine.map { normalizePendingItem(it, owner) }
    mine.zip(normalized).forEach { (raw, item) ->
      if (raw.optString("idempotency_key") ==
        item.optString("idempotency_key")) {
        store.updatePending(item)
      } else {
        // مفتاح قديم ناقص اتبدل: شيل النسخة القديمة بموضعها
        // وضيف المرممة، فالحذف بعد الصرف يمسكها بمفتاحها الجديد.
        store.removePendingPosition(
          owner, item.optInt("surah"), item.optInt("ayah"),
          item.optInt("khatma", 1))
        store.addPending(item)
      }
    }
    var synced = 0
    for (item in orderPendingForSync(normalized)) {
      // إتمام اتبعت من عامل القراءة أثناء المزامنة واتشال من
      // الطابور: إعادة إرساله بنفس مفتاحه ترجع نتيجة الخادم
      // الأولى بلا صرف تاني، فمفيش داعي نعيد قراءة الطابور
      // كله قبل كل إتمام ونبطأ تصريف طابور كبير.
      try {
        sendPendingItem(item)
        synced++
      } catch (e: ApiException) {
        // رفض خاص بالإتمام ده (موضع بعيد/تحقق): يفضل محفوظًا
        // ويتعاد في مزامنة جاية، وباقي الطابور يكمل فقراءة
        // جديدة ما تقفش ورا إتمام قديم عالق.
        if (e.code == 409 || e.code == 422) continue
        // قطع شبكة/جلسة/تحديث إجباري/حد معدل: وقف هنا،
        // والطابور كله محفوظ كما هو للمحاولة الجاية.
        break
      } catch (e: Exception) {
        // عنصر تالف لا يعطّل باقي المزامنة؛ يفضل مكانه.
        continue
      }
    }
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
      readingXpGems = advanced.effectiveReadingXpGems + gemsDelta,
    )
    bumpLeaderboard(gemsDelta)
    recordDailyTaskReading(surah, ayah)
    store.saveProgress(me!!.username, me!!.surah, me!!.ayah, me!!.khatma)
    db.saveProgress(me!!.username, me!!.surah, me!!.ayah, me!!.khatma, me!!.gems, me!!.totalGems)
    store.cachedMe = JSONObject()
      .put("username", me!!.username).put("user_id", me!!.userId).put("gems", me!!.gems)
      .put("total_gems", me!!.totalGems).put("reading_xp_gems", me!!.effectiveReadingXpGems).put("level", me!!.level)
      .put("level_bonus", me!!.levelBonus).put("is_admin", me!!.isAdmin)
      .put("banned", me!!.banned).put("ban_reason", me!!.banReason).put("avatar_url", me!!.avatarUrl ?: "")
      .put("pending_donations", pendingDonationsArray(me!!.pendingDonations))
      .put("outgoing_donations", pendingDonationsArray(me!!.outgoingDonations))
      .put(
        "incoming_encouragements",
        EncouragementTask.listToJson(me!!.incomingEncouragements),
      )
      .put(
        "outgoing_encouragements",
        EncouragementTask.listToJson(me!!.outgoingEncouragements),
      )
      .put("daily_tasks", dailyTaskState.toJson())
      .put("memorization_tasks", memorizationTaskState.toJson())
      .put("total_withdrawn_gems", me!!.totalWithdrawnGems ?: JSONObject.NULL)
      .put("total_program_donations_gems", me!!.totalProgramDonationsGems ?: JSONObject.NULL)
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
      readingXpGems = (current.effectiveReadingXpGems - gemsDelta).coerceAtLeast(0),
    )
    bumpLeaderboard(-gemsDelta)
    store.forceProgress(me!!.username, surah, ayah, khatma)
    db.saveProgress(me!!.username, surah, ayah, khatma, me!!.gems, me!!.totalGems)
    store.cachedMe = JSONObject()
      .put("username", me!!.username).put("user_id", me!!.userId).put("gems", me!!.gems)
      .put("total_gems", me!!.totalGems).put("reading_xp_gems", me!!.effectiveReadingXpGems).put("level", me!!.level)
      .put("level_bonus", me!!.levelBonus).put("is_admin", me!!.isAdmin)
      .put("banned", me!!.banned).put("ban_reason", me!!.banReason).put("avatar_url", me!!.avatarUrl ?: "")
      .put("pending_donations", pendingDonationsArray(me!!.pendingDonations))
      .put("outgoing_donations", pendingDonationsArray(me!!.outgoingDonations))
      .put(
        "incoming_encouragements",
        EncouragementTask.listToJson(me!!.incomingEncouragements),
      )
      .put(
        "outgoing_encouragements",
        EncouragementTask.listToJson(me!!.outgoingEncouragements),
      )
      .put("daily_tasks", dailyTaskState.toJson())
      .put("memorization_tasks", memorizationTaskState.toJson())
      .put("total_withdrawn_gems", me!!.totalWithdrawnGems ?: JSONObject.NULL)
      .put("total_program_donations_gems", me!!.totalProgramDonationsGems ?: JSONObject.NULL)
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
      readingXpGems = if (res.has("reading_xp_gems")) {
        res.optLong("reading_xp_gems") + pending
      } else current.effectiveReadingXpGems,
      surah = if (keepLocal) current.surah else ns,
      ayah = if (keepLocal) current.ayah else na,
      khatma = if (keepLocal) current.khatma else nk,
    )
    store.saveProgress(me!!.username, me!!.surah, me!!.ayah, me!!.khatma)
    db.saveProgress(me!!.username, me!!.surah, me!!.ayah, me!!.khatma, me!!.gems, me!!.totalGems)
    store.cachedMe = JSONObject()
      .put("username", me!!.username).put("user_id", me!!.userId).put("gems", me!!.gems)
      .put("total_gems", me!!.totalGems).put("reading_xp_gems", me!!.effectiveReadingXpGems).put("level", me!!.level)
      .put("level_bonus", me!!.levelBonus).put("is_admin", me!!.isAdmin)
      .put("banned", me!!.banned).put("ban_reason", me!!.banReason).put("avatar_url", me!!.avatarUrl ?: "")
      .put("pending_donations", pendingDonationsArray(me!!.pendingDonations))
      .put("outgoing_donations", pendingDonationsArray(me!!.outgoingDonations))
      .put(
        "incoming_encouragements",
        EncouragementTask.listToJson(me!!.incomingEncouragements),
      )
      .put(
        "outgoing_encouragements",
        EncouragementTask.listToJson(me!!.outgoingEncouragements),
      )
      .put("daily_tasks", dailyTaskState.toJson())
      .put("memorization_tasks", memorizationTaskState.toJson())
      .put("total_withdrawn_gems", me!!.totalWithdrawnGems ?: JSONObject.NULL)
      .put("total_program_donations_gems", me!!.totalProgramDonationsGems ?: JSONObject.NULL)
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

  /**
   * ترتيب بلا رقم مكرر (طلب أحمد): المتعادلون في الجواهر يترتبوا
   * بوقت الوصول للرقم (reached_at من الخادم، والأقدم أولًا)، ولو
   * نفس الوقت فبمعرّف سجل الوصول reached_ledger_id، وبعده ترتيب
   * الخادم الأصلي ثابتًا. الرقم المعروض تسلسلي 16 ثم 17، مش
   * رتبة تنافسية 16 و16. الخادم الحالي لا يبعت وقت الوصول بعد،
   * فالتطبيق يرقّم تسلسليًا ويحافظ على ترتيب الخادم لحد ما تعديل
   * الخادم الموثق للنشر يبعت reached_at/reached_ledger_id.
   */
  private fun normalizeLeaderboard(rows: List<JSONObject>): List<JSONObject> {
    fun gems(row: JSONObject) =
      row.longOf("gems", "total_gems", "earned", "score")
    fun reachedMs(row: JSONObject): Long {
      val direct = row.optLong("reached_at_ms", 0L)
      if (direct > 0) return direct
      val parsed = parseServerMillis(row.strOf("reached_at"))
      return if (parsed > 0) parsed else Long.MAX_VALUE
    }
    // صف واحد لكل مستخدم: تكرار من خادم/كاش قديم كان بيكسر
    // مفاتيح قائمة Compose ويخرج البرنامج في الأسبوع/الشهر
    val byUser = LinkedHashMap<String, JSONObject>()
    rows.forEach { row ->
      val username = row.strOf("username", "user")
      if (username.isBlank()) return@forEach
      val prev = byUser[username.lowercase()]
      if (prev == null || gems(row) > gems(prev) ||
        (gems(row) == gems(prev) && reachedMs(row) < reachedMs(prev))) {
        byUser[username.lowercase()] = row
      }
    }
    return byUser.values.toList().withIndex()
      .sortedWith(
        compareByDescending<IndexedValue<JSONObject>> { gems(it.value) }
          .thenBy { reachedMs(it.value) }
          .thenBy { it.value.strOf("reached_ledger_id") }
          .thenBy { it.index }
      )
      .take(50)
      .mapIndexed { index, indexed ->
        JSONObject(indexed.value.toString()).put("rank", index + 1)
      }
  }

  private fun renumberLeaderboard(rows: List<JSONObject>): List<JSONObject> =
    rows.take(50).mapIndexed { index, row ->
      JSONObject(row.toString()).put("rank", index + 1)
    }

  fun refreshLeaderboard(period: String) = refreshOnce("lb_$period") {
    // فترة خلصت: الكاش القديم يتشال قبل الجلب، فلو الجلب فشل
    // الشاشة تفضل فاضية بصف «أنت» بدل ترتيب امبارح على إنه النهاردة.
    pruneExpiredLeaderboardCache()
    val username = me?.username.orEmpty()
    // صفي المحلي في نفس الفترة (قراءة لسه بتتزامن): رد خادم اتاخد
    // قبل ما القراءة توصله كان بيكتب فوقه ويخفيها من الترتيب،
    // رغم إن رصيدي المحلي زاد بيها خلاص.
    val cachedMyGems = if (username.isBlank() ||
      leaderboardCacheExpired(period)) 0L else maxOf(
      leaderboardMeByPeriod[period]
        ?.takeIf {
          it.strOf("username", "user").equals(username, ignoreCase = true)
        }
        ?.longOf("gems", "total_gems", "earned", "score") ?: 0L,
      leaderboardByPeriod[period].orEmpty().firstOrNull {
        it.strOf("username", "user").equals(username, ignoreCase = true)
      }?.longOf("gems", "total_gems", "earned", "score") ?: 0L,
    )
    val data = Api.leaderboard(period)
    var list = normalizeLeaderboard(
      data.items("leaderboard", "users", "items")
    )
    var meObj = data.optJSONObject("me")?.let { JSONObject(it.toString()) }
    if (username.isNotBlank()) {
      val serverMyGems = maxOf(
        meObj?.longOf("gems", "total_gems", "earned", "score") ?: 0L,
        list.firstOrNull {
          it.strOf("username", "user").equals(username, ignoreCase = true)
        }?.longOf("gems", "total_gems", "earned", "score") ?: 0L,
      )
      // المعروض = مؤكد الخادم + قراءة معلقة لسه ما اتزامنتش،
      // وبحد أدنى صفي المحلي لنفس الفترة، زي الرصيد بالظبط.
      // الرصيد الكلي (مهام/أدمن/مكافآت) ما يدخلش هنا أبدًا:
      // الترتيب بجواهر قراءة الفترة بس.
      val myGems = maxOf(serverMyGems + pendingDelta(), cachedMyGems)
      if (myGems > 0L) {
        val baseRow = list.firstOrNull {
          it.strOf("username", "user").equals(username, ignoreCase = true)
        } ?: meObj ?: JSONObject()
        val row = JSONObject(baseRow.toString())
          .put("username", username)
          .put("display_name", me?.displayName?.takeIf { it.isNotBlank() }
            ?: baseRow.strOf("display_name"))
          .put("avatar_url", me?.avatarUrl
            ?: baseRow.strOf("avatar_url"))
          .put("gems", myGems)
        if ((me?.level ?: 0L) > 0L) row.put("level", me!!.level)
        list = renumberLeaderboard(
          (list.filterNot {
            it.strOf("username", "user")
              .equals(username, ignoreCase = true)
          } + row).sortedByDescending {
            it.longOf("gems", "total_gems", "earned", "score")
          }
        )
        meObj = JSONObject((meObj ?: row).toString())
          .put("username", username)
          .put("gems", myGems)
        val listedIndex = list.indexOfFirst {
          it.strOf("username", "user").equals(username, ignoreCase = true)
        }
        if (listedIndex >= 0) {
          meObj.put("rank", listedIndex + 1)
        } else if (meObj.isNull("rank")) {
          meObj.remove("rank")
        }
      } else if (meObj != null) {
        val listedIndex = list.indexOfFirst {
          it.strOf("username", "user").equals(username, ignoreCase = true)
        }
        if (listedIndex >= 0) meObj.put("rank", listedIndex + 1)
      }
    }
    leaderboardByPeriod = leaderboardByPeriod + (period to list)
    persistList("lb_$period", list)
    val rewardMeta = JSONObject()
    // هوية الفترة وحدودها من الخادم بتتخزن مع الكاش، عشان كاش
    // فترة خلصت (امبارح/الأسبوع اللي فات) ما يتعرضش ولا يتزود
    // عليه كأنه الفترة الحالية — ده كان بيخفي ناس من الترتيب.
    listOf("period_total_gems", "total_period_gems", "period_gems",
      "reward_pool_gems", "period_ends_at", "period_end_at",
      "period_start_at", "period_key", "server_now").forEach { key ->
      if (data.has(key) && !data.isNull(key)) rewardMeta.put(key, data.opt(key))
    }
    rewardMeta.put("cached_at_ms", System.currentTimeMillis())
    data.optJSONObject("reward")?.let { reward ->
      val keys = reward.keys()
      while (keys.hasNext()) { val k = keys.next(); rewardMeta.put(k, reward.opt(k)) }
    }
    if (rewardMeta.length() > 0) {
      leaderboardRewardMetaByPeriod =
        leaderboardRewardMetaByPeriod + (period to rewardMeta)
      store.putCachedJson("lb_reward_meta_$period", rewardMeta)
    }
    LeaderboardRewardConfig.fromJson(
      data.optJSONObject("reward_config") ?: data.optJSONObject("settings")
    )?.let { cfg ->
      leaderboardRewardConfig = cfg
      store.putCachedJson("leaderboard_reward_config", cfg.toJson())
    }
    leaderboardMeByPeriod = leaderboardMeByPeriod + (period to meObj)
    store.putCachedJson("lb_me_$period", meObj)
    resyncPendingSupports("reading", period, list)
  }

  fun leaderboardSupportKey(
    board: String,
    period: String,
    recipient: String,
  ): String {
    val start = leaderboardPeriodStartMillis(
      period, System.currentTimeMillis(),
      dailyTasksConfig.leaderboardDailyResetHourCairo,
    )
    return "${me?.username.orEmpty()}:$board:$period:$start:$recipient"
  }

  fun hasSupported(
    board: String,
    period: String,
    recipient: String,
  ): Boolean =
    leaderboardSupportKey(board, period, recipient) in
      leaderboardSupportGiven

  fun supportCount(
    board: String,
    period: String,
    recipient: String,
    serverCount: Long,
  ): Long = maxOf(
    serverCount,
    leaderboardSupportCounts[
      leaderboardSupportKey(board, period, recipient)] ?: 0L,
  )

  /**
   * دعم مرة واحدة لكل شخص في الفترة والترتيب، ويقدر يدعم
   * التلاتة كلهم. دعم النفس ممنوع، والتكرار ما يزودش القلب.
   */
  fun recordLeaderboardSupport(
    board: String,
    period: String,
    recipient: String,
    serverCount: Long,
  ): Boolean {
    if (recipient.isBlank() || recipient == me?.username) return false
    val key = leaderboardSupportKey(board, period, recipient)
    if (key in leaderboardSupportGiven) return false
    // مفيش سقف أشخاص (1.0.74): أول 3 بيتبدلوا في الفترة، ودعم
    // اللي دخل أول 3 جديد لازم يشتغل من ضغطة واحدة. القيد الوحيد
    // مرة واحدة لكل شخص في الفترة والترتيب، زي الخادم بالظبط.
    leaderboardSupportGiven = leaderboardSupportGiven + key
    leaderboardSupportCounts = leaderboardSupportCounts +
      (key to (maxOf(serverCount, leaderboardSupportCounts[key] ?: 0L) + 1))
    store.putCachedJson(
      "leaderboard_support_given",
      JSONObject().put(
        "keys",
        JSONArray().also { arr ->
          leaderboardSupportGiven.forEach { arr.put(it) }
        },
      ),
    )
    store.putCachedJson(
      "leaderboard_support_counts",
      JSONObject().also { obj ->
        leaderboardSupportCounts.forEach { (k, v) -> obj.put(k, v) }
      },
    )
    return true
  }

  fun loadFatherEncouragementHistory() {
    val username = me?.username.orEmpty()
    if (username.isBlank() || fatherHistoryLoadedFor == username) return
    fatherHistoryLoadedFor = username
    val local = store.accountJson(
      "father_encouragement_history", username,
    )?.optJSONArray("tasks")?.let {
      EncouragementTask.listFromJson(it)
    } ?: emptyList()
    fatherEncouragementHistory = mergeFatherHistory(
      local + (me?.encouragementHistory ?: emptyList()) +
        (me?.outgoingEncouragements ?: emptyList()),
    )
    persistFatherHistory()
  }

  private fun mergeFatherHistory(
    tasks: List<EncouragementTask>,
  ): List<EncouragementTask> =
    tasks.filter { it.id.isNotBlank() }
      .groupBy { it.id }
      .values.map { group ->
        // الأحدث حالة يكسب: منتهية على جارية، ولوج أكتر.
        group.maxWithOrNull(
          compareBy<EncouragementTask> { !it.isPending }
            .thenBy { it.logs.size }
            .thenBy { it.lastActivityAtMs },
        ) ?: group.first()
      }
      .sortedByDescending { maxOf(it.createdAtMs, it.lastActivityAtMs) }
      .take(200)

  private fun persistFatherHistory() {
    val username = me?.username.orEmpty()
    if (username.isBlank()) return
    store.putAccountJson(
      "father_encouragement_history", username,
      JSONObject().put(
        "tasks",
        EncouragementTask.listToJson(fatherEncouragementHistory),
      ),
    )
  }

  fun rememberFatherEncouragement(task: EncouragementTask) {
    loadFatherEncouragementHistory()
    fatherEncouragementHistory = mergeFatherHistory(
      fatherEncouragementHistory + task,
    )
    persistFatherHistory()
  }

  /** حذف مهمة قديمة من سجل الأب بس، والجارية ما تتمسحش. */
  fun deleteFatherHistoryTask(taskId: String) {
    val task = fatherEncouragementHistory.firstOrNull { it.id == taskId }
    if (task == null || task.isPending) return
    fatherEncouragementHistory =
      fatherEncouragementHistory.filter { it.id != taskId }
    persistFatherHistory()
    scope.launch {
      runCatching { Api.deleteEncouragementHistory(taskId) }
    }
  }

  fun deleteFinishedFatherHistory() {
    val finished = fatherEncouragementHistory.filter { !it.isPending }
    if (finished.isEmpty()) return
    fatherEncouragementHistory =
      fatherEncouragementHistory.filter { it.isPending }
    persistFatherHistory()
    scope.launch {
      finished.forEach { task ->
        runCatching { Api.deleteEncouragementHistory(task.id) }
      }
    }
  }

  /** عدد الدعم المؤكد من الخادم هو المرجع، فالعدد ما يزودش محليًا. */
  fun applyServerSupportCount(
    board: String,
    period: String,
    recipient: String,
    serverCount: Long,
  ) {
    if (serverCount <= 0) return
    val key = leaderboardSupportKey(board, period, recipient)
    leaderboardSupportCounts = leaderboardSupportCounts + (key to serverCount)
    store.putCachedJson(
      "leaderboard_support_counts",
      JSONObject().also { obj ->
        leaderboardSupportCounts.forEach { (k, v) -> obj.put(k, v) }
      },
    )
  }

  private val supportResyncInFlight = mutableSetOf<String>()

  /**
   * دعم اتسجل محليًا وما وصلش الخادم (قطع نت/عطل عابر) يتبعت
   * لوحده مع تحديث الترتيب لو الشخص لسه في أول 3، فالقلب ما
   * يبقاش شكلي والزرار ما يموتش لآخر الفترة.
   */
  fun resyncPendingSupports(board: String, period: String, rows: List<JSONObject>) {
    rows.take(3).forEach { row ->
      val recipient = row.strOf("username", "user")
      if (recipient.isBlank() || recipient == me?.username) return@forEach
      if (row.optBoolean("supported_by_me", false)) return@forEach
      if (!hasSupported(board, period, recipient)) return@forEach
      val key = leaderboardSupportKey(board, period, recipient)
      synchronized(supportResyncInFlight) {
        if (!supportResyncInFlight.add(key)) return@forEach
      }
      scope.launch {
        try {
          val res = Api.supportLeaderboard(board, period, recipient)
          applyServerSupportCount(
            board, period, recipient, res.longOf("support_count"))
        } catch (e: com.iqra.app.data.ApiException) {
          if (e.code in setOf(400, 403, 409, 422)) {
            rollbackLeaderboardSupport(board, period, recipient)
          }
        } catch (_: Exception) {
        } finally {
          synchronized(supportResyncInFlight) {
            supportResyncInFlight.remove(key)
          }
        }
      }
    }
  }

  /** رفض صريح من الخادم يرجع الدعم المحلي، فالعدد ما يبقاش غلط. */
  fun rollbackLeaderboardSupport(
    board: String,
    period: String,
    recipient: String,
  ) {
    val key = leaderboardSupportKey(board, period, recipient)
    if (key !in leaderboardSupportGiven) return
    leaderboardSupportGiven = leaderboardSupportGiven - key
    val count = (leaderboardSupportCounts[key] ?: 1L) - 1
    leaderboardSupportCounts = if (count > 0) {
      leaderboardSupportCounts + (key to count)
    } else {
      leaderboardSupportCounts - key
    }
    store.putCachedJson(
      "leaderboard_support_given",
      JSONObject().put(
        "keys",
        JSONArray().also { arr ->
          leaderboardSupportGiven.forEach { arr.put(it) }
        },
      ),
    )
    store.putCachedJson(
      "leaderboard_support_counts",
      JSONObject().also { obj ->
        leaderboardSupportCounts.forEach { (k, v) -> obj.put(k, v) }
      },
    )
  }

  fun saveMemorizationLeaderboardConfig(
    cfg: MemorizationLeaderboardConfig,
  ) {
    val normalized = cfg.normalized()
    memorizationLeaderboardConfig = normalized
    store.putCachedJson(
      "memorization_leaderboard_config", normalized.toJson(),
    )
  }

  /** ترتيب تفاح بلا رقم مكرر: الأسبق وصولًا للعدد يتقدم. */
  private fun normalizeMemorizationLeaderboard(
    rows: List<JSONObject>,
  ): List<JSONObject> {
    fun apples(row: JSONObject) =
      row.longOf("apples", "apple_count", "ayahs", "score")
    fun reachedMs(row: JSONObject): Long {
      val direct = row.optLong("reached_at_ms", 0L)
      if (direct > 0) return direct
      val parsed = parseServerMillis(row.strOf("reached_at"))
      return if (parsed > 0) parsed else Long.MAX_VALUE
    }
    // صف واحد لكل مستخدم مهما وصل من الخادم أو الكاش القديم:
    // تكرار نفس المستخدم في الأسبوع/الشهر كان بيكسر مفاتيح
    // قائمة Compose ويخرج البرنامج. الأكبر تفاحًا يكسب.
    val byUser = LinkedHashMap<String, JSONObject>()
    rows.filter { apples(it) > 0 }.forEach { row ->
      val username = row.strOf("username", "user")
      if (username.isBlank()) return@forEach
      val prev = byUser[username.lowercase()]
      if (prev == null || apples(row) > apples(prev) ||
        (apples(row) == apples(prev) &&
          reachedMs(row) < reachedMs(prev))) {
        byUser[username.lowercase()] = row
      }
    }
    return byUser.values.toList().withIndex()
      .sortedWith(
        compareByDescending<IndexedValue<JSONObject>> { apples(it.value) }
          .thenBy { reachedMs(it.value) }
          .thenBy { it.value.strOf("reached_ledger_id") }
          .thenBy { it.index },
      )
      .take(50)
      .mapIndexed { index, indexed ->
        JSONObject(indexed.value.toString()).put("rank", index + 1)
      }
  }

  fun refreshMemorizationLeaderboard(period: String) =
    refreshOnce("mem_lb_$period") {
      // تفاحي يطلع للخادم قبل جلب الترتيب، فاللي شايفه أنا هو
      // اللي شايفاه كل التليفونات من نفس بيانات الخادم
      syncMemorizationApplesLocked()
      val data = Api.memorizationLeaderboard(period)
      val list = normalizeMemorizationLeaderboard(
        data.items("leaderboard", "users", "items"),
      )
      memorizationLeaderboardByPeriod =
        memorizationLeaderboardByPeriod + (period to list)
      persistList("mem_lb_$period", list)
      val meta = JSONObject()
      listOf(
        "period_total_gems", "total_period_gems", "period_gems",
        "reward_pool_gems", "period_ends_at", "period_total_apples",
      ).forEach { key ->
        if (data.has(key) && !data.isNull(key)) meta.put(key, data.opt(key))
      }
      data.optJSONObject("reward")?.let { reward ->
        val keys = reward.keys()
        while (keys.hasNext()) {
          val k = keys.next(); meta.put(k, reward.opt(k))
        }
      }
      if (meta.length() > 0) {
        memorizationLeaderboardMetaByPeriod =
          memorizationLeaderboardMetaByPeriod + (period to meta)
        store.putCachedJson("mem_lb_meta_$period", meta)
      }
      MemorizationLeaderboardConfig.fromJson(
        data.optJSONObject("reward_config")
          ?: data.optJSONObject("settings"),
      )?.let { saveMemorizationLeaderboardConfig(it) }
      val meObj = data.optJSONObject("me")?.let { raw ->
        val listedIndex = list.indexOfFirst {
          it.strOf("username", "user") == raw.strOf("username", "user")
        }
        if (listedIndex >= 0) {
          JSONObject(raw.toString()).put("rank", listedIndex + 1)
        } else raw
      }
      memorizationLeaderboardMeByPeriod =
        memorizationLeaderboardMeByPeriod + (period to meObj)
      if (meObj != null) store.putCachedJson("mem_lb_me_$period", meObj)
      resyncPendingSupports("memorization", period, list)
    }

  /**
   * تسجيل تفاحة آية مكتملة بالبوابة محليًا بمعرّف فريد.
   * نفس المعرّف ما يتسجلش مرتين، والأحداث القديمة بره الشهر
   * الحالي تتنضف. ده عرض محلي لحد خادم النشر، مش صرف جواهر.
   */
  fun recordMemorizationApple(
    eventId: String,
    surah: Int,
    ayah: Int,
    modeId: String,
    sessionId: String = "",
    roundIndex: Int = 0,
  ) {
    if (eventId.isBlank()) return
    if (memorizationAppleEvents.any { it.optString("id") == eventId }) {
      return
    }
    val now = System.currentTimeMillis()
    val monthStart = leaderboardPeriodStartMillis(
      "monthly", now,
      dailyTasksConfig.leaderboardDailyResetHourCairo,
    )
    val event = JSONObject()
      .put("id", eventId)
      .put("username", me?.username.orEmpty())
      .put("surah", surah)
      .put("ayah", ayah)
      .put("mode", modeId)
      .put("session_id", sessionId.ifBlank { "session-$eventId" })
      .put("round_index", roundIndex)
      .put("synced", false)
      .put("ts", now)
    memorizationAppleEvents = (memorizationAppleEvents + event)
      .filter { it.optLong("ts", 0L) >= monthStart }
      .takeLast(20_000)
    persistList("memorization_apple_events", memorizationAppleEvents)
    // التفاحة تطلع للخادم على طول (1.0.74) عشان الترتيب يبقى
    // واحد عند كل التليفونات والمكافآت تتصرف من بيانات حقيقية
    syncMemorizationApples()
  }

  private val appleSyncMutex = kotlinx.coroutines.sync.Mutex()
  private var appleSyncAgain = false

  /** مزامنة التفاح غير المرسل دفعات، ومنع التكرار بمعرّف الحدث. */
  fun syncMemorizationApples() {
    if (!loggedIn) return
    scope.launch { syncMemorizationApplesLocked() }
  }

  private suspend fun syncMemorizationApplesLocked() {
    if (!appleSyncMutex.tryLock()) {
      appleSyncAgain = true
      return
    }
    try {
      do {
        appleSyncAgain = false
        val username = me?.username.orEmpty()
        if (username.isBlank()) return
        val pending = memorizationAppleEvents.filter { event ->
          !event.optBoolean("synced", false) &&
            (event.optString("username").isBlank() ||
              event.optString("username") == username)
        }
        if (pending.isEmpty()) return
        for (batch in pending.chunked(200)) {
          val arr = JSONArray()
          batch.forEach { event ->
            arr.put(JSONObject()
              .put("event_id", event.optString("id"))
              .put("session_id",
                event.optString("session_id")
                  .ifBlank { "legacy-${event.optString("id")}" })
              .put("round_index", event.optInt("round_index", 0))
              .put("surah", event.optInt("surah", 0))
              .put("ayah", event.optInt("ayah", 0))
              .put("mode", event.optString("mode")
                .ifBlank { "memorize" })
              .put("client_completed_at_ms", event.optLong("ts", 0L)))
          }
          val res = runCatching {
            Api.submitMemorizationApples(arr)
          }.getOrNull() ?: return
          val okIds = res.items("results")
            .filter { it.optBoolean("ok", false) }
            .map { it.optString("event_id") }.toSet()
          if (okIds.isEmpty()) return
          memorizationAppleEvents = memorizationAppleEvents.map { event ->
            if (event.optString("id") in okIds) {
              JSONObject(event.toString()).put("synced", true)
                .put("username", username)
            } else event
          }
          persistList("memorization_apple_events", memorizationAppleEvents)
        }
      } while (appleSyncAgain)
    } finally {
      appleSyncMutex.unlock()
    }
  }

  /** إبطال آية في نفس الجلسة يشيل تفاحتها المحلية. */
  fun removeMemorizationApple(eventId: String) {
    if (memorizationAppleEvents.none { it.optString("id") == eventId }) {
      return
    }
    memorizationAppleEvents =
      memorizationAppleEvents.filter { it.optString("id") != eventId }
    persistList("memorization_apple_events", memorizationAppleEvents)
  }

  /** تفاحي المحلي في الفترة بحدود مصر زي ترتيب القراءة. */
  fun myMemorizationApples(period: String): Long {
    val now = System.currentTimeMillis()
    val hour = dailyTasksConfig.leaderboardDailyResetHourCairo
    val start = leaderboardPeriodStartMillis(period, now, hour)
    val end = leaderboardPeriodEndMillis(period, now, hour)
    val username = me?.username.orEmpty()
    return memorizationAppleEvents.count { event ->
      val ts = event.optLong("ts", 0L)
      ts in start until end &&
        (username.isBlank() ||
          event.optString("username").isBlank() ||
          event.optString("username") == username)
    }.toLong()
  }

  /** وقت وصولي لعدد تفاحي الحالي، لترتيب المتعادلين. */
  fun myMemorizationAppleReachedMs(period: String): Long {
    val now = System.currentTimeMillis()
    val hour = dailyTasksConfig.leaderboardDailyResetHourCairo
    val start = leaderboardPeriodStartMillis(period, now, hour)
    val end = leaderboardPeriodEndMillis(period, now, hour)
    val username = me?.username.orEmpty()
    return memorizationAppleEvents
      .filter { event ->
        val ts = event.optLong("ts", 0L)
        ts in start until end &&
          (username.isBlank() || event.optString("username").isBlank() ||
            event.optString("username") == username)
      }
      .maxOfOrNull { it.optLong("ts", 0L) } ?: Long.MAX_VALUE
  }

  fun refreshProofs() = refreshOnce("proofs") {
    val withdrawals = Api.publicWithdrawals()
      .items("withdrawals", "proofs")
    // تبرعات البرنامج تظهر في نفس إثباتات السحب/التبرع. خادم قديم
    // لسه ما يعرفش المسار: الإثباتات القديمة تفضل شغالة كما هي.
    val donations = runCatching {
      Api.publicDonations().items("donations", "proofs", "items")
    }.getOrDefault(emptyList()).map { row ->
      if (row.strOf("kind", "type").isBlank()) {
        JSONObject(row.toString()).put("kind", "program_donation")
      } else row
    }
    val list = (withdrawals + donations)
      .distinctBy { row ->
        row.strOf("kind", "type") + ":" +
          row.strOf("id", "_id", "donation_id", "withdrawal_id")
            .ifBlank { row.toString() }
      }
      .sortedByDescending { row ->
        parseServerMillis(row.strOf("created_at", "date", "paid_at"))
      }
      .take(50)
    proofs = list
    persistList("proofs", list)
  }

  /** بطاقة تبرع برنامج جديدة تظهر فورًا في الإثباتات بعد نجاح الخادم. */
  fun prependProgramDonationProof(row: JSONObject) {
    val normalized = if (row.strOf("kind", "type").isBlank()) {
      JSONObject(row.toString()).put("kind", "program_donation")
    } else row
    val id = normalized.strOf("id", "_id", "donation_id")
    proofs = (listOf(normalized) + proofs.filter {
      id.isBlank() || it.strOf("id", "_id", "donation_id") != id
    }).take(50)
    persistList("proofs", proofs)
  }

  fun refreshMyWithdrawals() = refreshOnce("my_withdrawals") {
    val list = Api.myWithdrawals().items("withdrawals")
    myWithdrawals = list
    persistList("my_withdrawals", list)
  }

  fun loadAdminManualExpenses() {
    val owner = me?.username.orEmpty()
    if (owner.isBlank()) {
      adminManualExpenses = emptyList()
      adminManualExpensesOwner = ""
      return
    }
    if (adminManualExpensesOwner == owner) return
    adminManualExpensesOwner = owner
    adminManualExpenses = manualExpensesFromJson(
      store.cachedArray("admin_manual_expenses_$owner")?.toString())
  }

  private fun persistAdminManualExpenses() {
    val owner = me?.username.orEmpty()
    if (owner.isBlank()) return
    val a = JSONArray()
    adminManualExpenses.forEach { a.put(it.toJson()) }
    store.putCachedArray("admin_manual_expenses_$owner", a)
  }

  fun addAdminManualExpense(amountPiasters: Long, reason: String): Boolean {
    loadAdminManualExpenses()
    if (amountPiasters <= 0L) return false
    val now = System.currentTimeMillis()
    val item = ManualExpense(
      id = java.util.UUID.randomUUID().toString(),
      amountPiasters = amountPiasters,
      reason = reason.trim().take(300),
      createdAtMillis = now,
      updatedAtMillis = now,
    )
    adminManualExpenses = listOf(item) + adminManualExpenses
    persistAdminManualExpenses()
    return true
  }

  fun editAdminManualExpense(
    id: String,
    amountPiasters: Long,
    reason: String,
  ): Boolean {
    loadAdminManualExpenses()
    if (amountPiasters <= 0L || adminManualExpenses.none { it.id == id }) {
      return false
    }
    val now = System.currentTimeMillis()
    adminManualExpenses = adminManualExpenses.map {
      if (it.id == id) it.copy(
        amountPiasters = amountPiasters,
        reason = reason.trim().take(300),
        updatedAtMillis = now,
      ) else it
    }
    persistAdminManualExpenses()
    return true
  }

  fun deleteAdminManualExpense(id: String) {
    loadAdminManualExpenses()
    adminManualExpenses = adminManualExpenses.filterNot { it.id == id }
    persistAdminManualExpenses()
  }

  fun deleteAllAdminManualExpenses() {
    loadAdminManualExpenses()
    adminManualExpenses = emptyList()
    persistAdminManualExpenses()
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
      .put("total_gems", m.totalGems).put("reading_xp_gems", m.effectiveReadingXpGems).put("level", m.level)
      .put("level_bonus", m.levelBonus).put("is_admin", m.isAdmin)
      .put("banned", m.banned).put("ban_reason", m.banReason).put("avatar_url", url)
      .put("pending_donations", pendingDonationsArray(m.pendingDonations))
      .put("outgoing_donations", pendingDonationsArray(m.outgoingDonations))
      .put("total_withdrawn_gems", m.totalWithdrawnGems ?: JSONObject.NULL)
      .put("total_program_donations_gems", m.totalProgramDonationsGems ?: JSONObject.NULL)
      .put("position", JSONObject().put("surah", m.surah)
        .put("ayah", m.ayah).put("khatma", m.khatma))
  }

  private fun adminDonationTerminalExpired(row: JSONObject): Boolean {
    val status = row.strOf("status").lowercase()
    if (status !in setOf(
        "completed", "paid", "done", "expired", "refunded",
        "cancelled", "canceled",
      )) return false
    val completedMs = parseServerMillis(
      row.strOf(
        "completed_at", "paid_at", "refunded_at", "expired_at",
        "cancelled_at", "updated_at", "created_at",
      ),
    )
    return completedMs > 0 &&
      System.currentTimeMillis() - completedMs > 30L * 24 * 60 * 60 * 1000
  }

  private fun applyAdminDonationRows(
    rows: List<JSONObject>,
    notifyNew: Boolean,
  ) {
    val visible = rows.filter { !adminDonationTerminalExpired(it) }
    adminPersonDonations = visible
    persistList("admin_person_donations", visible)
    adminPendingDonations = visible.count {
      it.strOf("status").lowercase() in setOf("pending", "active", "")
    }
    val ids = visible.map { it.strOf("id", "_id", "donation_id") }
      .filter { it.isNotBlank() }.toSet()
    if (notifyNew && adminDonationsPrimed && me?.hasPerm("donations") == true) {
      visible.filter { row ->
        val id = row.strOf("id", "_id", "donation_id")
        id.isNotBlank() && id !in knownAdminDonationIds &&
          row.strOf("status").lowercase() in setOf("pending", "active", "")
      }.forEach { row ->
        val donor = row.strOf("donor_name", "donor_display_name")
          .ifBlank { "متبرع" }
        val donorEmail = row.strOf("donor_email", "from_email")
        val recipient = row.strOf("recipient_name", "recipient_display_name")
          .ifBlank { "مستلم" }
        val recipientEmail = row.strOf("recipient_email", "to_email")
        val amount = row.longOf("amount_gems", "gems", "amount")
        val pages = row.longOf("required_pages", "pages_required")
        Notifier.show(
          appContext,
          "🧡 تبرع جديد من شخص لشخص",
          "$donor ($donorEmail) اتبرع لـ$recipient ($recipientEmail) " +
            "بـ${com.iqra.app.data.fmt(amount)} جوهرة مقابل قراءة " +
            "${com.iqra.app.data.fmt(pages)} صفحة. الحالة: معلق.",
          7500 + (row.strOf("id", "_id", "donation_id").hashCode() and 0x3ff),
        )
      }
    }
    knownAdminDonationIds.clear()
    knownAdminDonationIds.addAll(ids)
    adminDonationsPrimed = true
  }

  fun refreshAdminDonations(query: String = "") =
    refreshOnce("admin_donations", force = query.isNotBlank()) {
      if (me?.hasPerm("donations") != true) {
        adminPendingDonations = 0
        return@refreshOnce
      }
      val response = Api.adminDonations(query)
      val rows = response.items("donations", "person_donations", "items")
      response.optJSONObject("stats")?.let { stats ->
        adminDonationStats = stats
        store.putCachedJson("admin_donation_stats", stats)
      }
      // البحث لا يبدل قائمة الإشعارات المعروفة ولا يطلق إشعارات قديمة.
      if (query.isBlank()) {
        applyAdminDonationRows(rows, notifyNew = true)
      } else {
        adminPersonDonations = rows.filter {
          !adminDonationTerminalExpired(it)
        }
      }
    }

  fun removeAdminDonationLocal(id: String) {
    adminPersonDonations = adminPersonDonations.filter {
      it.strOf("id", "_id", "donation_id") != id
    }
    persistList("admin_person_donations", adminPersonDonations)
    adminPendingDonations = adminPersonDonations.count {
      it.strOf("status").lowercase() in setOf("pending", "active", "")
    }
  }

  fun clearTerminalAdminDonationsLocal() {
    adminPersonDonations = adminPersonDonations.filter {
      it.strOf("status").lowercase() in setOf("pending", "active", "")
    }
    persistList("admin_person_donations", adminPersonDonations)
  }

  fun refreshAdminBroadcasts() = refreshOnce("admin_broadcasts") {
    val list = Api.adminBroadcasts().items("broadcasts")
      .filter { !broadcastExpired(it) }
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
    Reminder.syncBootPhraseConfig(appContext, inner)
    DonationConfig.fromJson(inner, donationConfig)?.let { cfg ->
      donationConfig = cfg
      store.putCachedJson("donation_config", cfg.toJson())
      if (memorizationConfig.maxDurationDays != cfg.maxDurationDays) {
        memorizationConfig = memorizationConfig.copy(
          maxDurationDays = cfg.maxDurationDays,
        ).normalized()
        store.putCachedJson(
          "memorization_config", memorizationConfig.toJson(),
        )
      }
    } ?: run {
      val keys = donationConfig.toJson().keys()
      while (keys.hasNext()) {
        val k = keys.next()
        if (!inner.has(k)) inner.put(k, donationConfig.toJson().opt(k))
      }
    }
    LeaderboardRewardConfig.fromJson(inner)?.let { cfg ->
      leaderboardRewardConfig = cfg
      store.putCachedJson("leaderboard_reward_config", cfg.toJson())
    } ?: run {
      // خادم لسه ما يعرفش مفاتيح المكافآت: تحكم الأدمن المحلي يفضل ظاهر
      val keys = leaderboardRewardConfig.toJson().keys()
      while (keys.hasNext()) {
        val k = keys.next()
        if (!inner.has(k)) inner.put(k, leaderboardRewardConfig.toJson().opt(k))
      }
    }
    DailyTasksConfig.fromJson(inner, dailyTasksConfig)?.let { cfg ->
      dailyTasksConfig = cfg
      store.putCachedJson("daily_tasks_config", cfg.toJson())
      refreshDailyTaskPeriod()
    } ?: run {
      val keys = dailyTasksConfig.toJson().keys()
      while (keys.hasNext()) {
        val k = keys.next()
        if (!inner.has(k)) inner.put(k, dailyTasksConfig.toJson().opt(k))
      }
    }
    MemorizationConfig.fromJson(inner, memorizationConfig)?.let { cfg ->
      memorizationConfig = cfg
      store.putCachedJson("memorization_config", cfg.toJson())
      if (donationConfig.maxDurationDays != cfg.maxDurationDays) {
        donationConfig = donationConfig.copy(
          maxDurationDays = cfg.maxDurationDays,
        ).normalized()
        store.putCachedJson("donation_config", donationConfig.toJson())
      }
      if (!cfg.enabled && screen == Screen.MEMORIZATION) {
        memorizationActive = false
        memorizationProgressPercent = 0
        screen = Screen.READING
      }
    } ?: run {
      val keys = memorizationConfig.toJson().keys()
      while (keys.hasNext()) {
        val k = keys.next()
        if (!inner.has(k)) inner.put(k, memorizationConfig.toJson().opt(k))
      }
    }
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

  /** حفظ تحكم مكافآت الترتيب فورًا محليًا وفي إعدادات الأدمن الظاهرة. */
  fun saveLeaderboardRewardConfig(config: LeaderboardRewardConfig) {
    val cfg = config.normalized()
    leaderboardRewardConfig = cfg
    store.putCachedJson("leaderboard_reward_config", cfg.toJson())
    val mergedSettings = JSONObject((adminSettings ?: JSONObject()).toString())
    val keys = cfg.toJson().keys()
    while (keys.hasNext()) { val k = keys.next(); mergedSettings.put(k, cfg.toJson().opt(k)) }
    adminSettings = mergedSettings
    store.putCachedJson("admin_settings", mergedSettings)
  }

  fun saveDonationConfig(config: DonationConfig) {
    val cfg = config.normalized()
    donationConfig = cfg
    store.putCachedJson("donation_config", cfg.toJson())
    if (memorizationConfig.maxDurationDays != cfg.maxDurationDays) {
      memorizationConfig = memorizationConfig.copy(
        maxDurationDays = cfg.maxDurationDays,
      ).normalized()
      store.putCachedJson(
        "memorization_config", memorizationConfig.toJson(),
      )
    }
    val mergedSettings = JSONObject((adminSettings ?: JSONObject()).toString())
    val keys = cfg.toJson().keys()
    while (keys.hasNext()) {
      val k = keys.next()
      mergedSettings.put(k, cfg.toJson().opt(k))
    }
    adminSettings = mergedSettings
    store.putCachedJson("admin_settings", mergedSettings)
  }

  private fun persistDailyTaskState() {
    val username = me?.username?.takeIf { it.isNotBlank() }
      ?: store.username?.takeIf { it.isNotBlank() } ?: return
    if (dailyTaskState.ownerUsername.isNotBlank() &&
      dailyTaskState.ownerUsername != username) return
    if (dailyTaskState.ownerUsername != username ||
      dailyTaskState.ownerUserId != (me?.userId ?: 0L)) {
      dailyTaskState = dailyTaskState.copy(
        ownerUsername = username,
        ownerUserId = me?.userId ?: dailyTaskState.ownerUserId,
      )
    }
    store.putCachedJson("daily_tasks_state_$username", dailyTaskState.toJson())
  }

  /** تجديد الفترة بساعة الأدمن في القاهرة، حتى لو التطبيق مفتوح. */
  fun refreshDailyTaskPeriod(nowMs: Long = System.currentTimeMillis()): DailyTaskState {
    val next = dailyTaskStateForPeriod(dailyTaskState, nowMs, dailyTasksConfig)
    if (next != dailyTaskState) {
      dailyTaskState = next
      persistDailyTaskState()
    }
    return dailyTaskState
  }

  fun dailyTaskReadyCount(): Int {
    // شارة المهام: اللي ما استلمش فعلًا بس (قراءة + حفظ)،
    // والمستلم تسجيل يومي أو أي مهمة ما يتحسبش ولا يظهر رقم
    val daily = refreshDailyTaskPeriod()
      .readyCount(dailyTasksConfig.normalized())
    val memState = refreshMemorizationTaskPeriod()
    val mem = if (!memState.serverConfirmed ||
      !memorizationTasksConfig.enabled) 0 else
      memorizationTasksConfig.normalized().tasks.count { def ->
        def.enabled && !memState.isClaimed(def.id) &&
          memorizationTaskPagesToday() + 0.000001 >=
            def.requiredPages.toDouble()
      }
    return daily + mem
  }

  /**
   * تقدم المهام من إتمام آية بالبوابة فقط. نسبة الآية من صفحتها
   * المدينية بكلماتها، فلا سماع شيخ ولا فتح صفحة ولا نص صفحة
   * يتحسب صفحة كاملة.
   */
  fun recordDailyTaskReading(surah: Int, ayah: Int) {
    val current = refreshDailyTaskPeriod()
    val fraction = Quran.ayahPageFraction(surah, ayah)
    if (fraction <= 0.0) return
    dailyTaskState = current.copy(
      pagesRead = (current.pagesRead + fraction).coerceAtMost(10_000.0),
    )
    persistDailyTaskState()
  }

  /** إبطال إتمام من البوابة ينقص تقدم المهام بنفس نسب الآيات. */
  fun revertDailyTaskReading(refs: List<Pair<Int, Int>>) {
    if (refs.isEmpty()) return
    val current = refreshDailyTaskPeriod()
    val fraction = refs.sumOf { (surah, ayah) ->
      Quran.ayahPageFraction(surah, ayah)
    }
    if (fraction <= 0.0) return
    dailyTaskState = current.copy(
      pagesRead = (current.pagesRead - fraction).coerceAtLeast(0.0),
    )
    persistDailyTaskState()
  }

  private fun mergeServerDailyTasks(server: DailyTaskState?) {
    if (server == null) {
      refreshDailyTaskPeriod()
      return
    }
    // رد من فترة ما قبل تصفير الأدمن على جهازه: يتجاهل
    // كاملًا، وإلا دمج نفس الفترة يرجّع الاستلامات القديمة
    // فوق الحالة المصفّرة محليًا.
    if (dailyTaskResetGuardKey.isNotBlank() &&
      server.periodKey == dailyTaskResetGuardKey &&
      dailyTaskState.periodKey == dailyTaskResetGuardKey) {
      refreshDailyTaskPeriod()
      return
    }
    // الدمج نفسه في DailyTasks.kt عشان يتختبر: استطلاع قديم
    // ما ينزّلش تقدم البوابة المحلي ولا يفك استلامًا مؤكدًا،
    // وفترة تصفير جديدة لنفس اليوم تصفّر الحالة ولا ترجّع
    // استلامات الفترة اللي قبلها.
    dailyTaskState = mergeDailyTaskServerState(
      refreshDailyTaskPeriod(), server)
    if (dailyTaskState.periodKey != dailyTaskResetGuardKey) {
      dailyTaskResetGuardKey = ""
    }
    persistDailyTaskState()
  }

  private fun persistMemorizationTaskState() {
    val username = me?.username?.takeIf { it.isNotBlank() }
      ?: store.username?.takeIf { it.isNotBlank() } ?: return
    if (memorizationTaskState.ownerUsername.isNotBlank() &&
      memorizationTaskState.ownerUsername != username) return
    if (memorizationTaskState.ownerUsername != username) {
      memorizationTaskState = memorizationTaskState.copy(
        ownerUsername = username)
    }
    store.putCachedJson(
      "memorization_tasks_state_$username",
      memorizationTaskState.toJson(),
    )
  }

  /**
   * فترة مهام الحفظ الحالية محليًا: لو الحالة على قاعدة يوم
   * فاتت تتجدد لليوم العادي، ولو على جيل تصفير #rN لنفس
   * اليوم تفضل زي ما هي باستلاماتها وتقدمها.
   */
  private fun refreshMemorizationTaskPeriod(
    nowMs: Long = System.currentTimeMillis(),
  ): MemorizationTaskState {
    val today = com.iqra.app.data.MemorizationTasks.periodKey(nowMs)
    val current = memorizationTaskState
    if (taskPeriodBaseKey(current.periodKey) == today) return current
    val next = MemorizationTaskState(
      periodKey = today,
      periodStartMs = com.iqra.app.data.MemorizationTasks
        .periodStartMs(nowMs),
      serverConfirmed = current.serverConfirmed,
      ownerUsername = current.ownerUsername,
    )
    memorizationTaskState = next
    persistMemorizationTaskState()
    return next
  }

  private fun mergeServerMemorizationTasks(
    server: MemorizationTaskState?,
  ) {
    if (server == null) return
    if (memorizationTaskResetGuardKey.isNotBlank() &&
      server.periodKey == memorizationTaskResetGuardKey &&
      memorizationTaskState.periodKey ==
        memorizationTaskResetGuardKey) {
      return
    }
    memorizationTaskState = mergeMemorizationTaskServerState(
      refreshMemorizationTaskPeriod(), server)
    if (memorizationTaskState.periodKey !=
      memorizationTaskResetGuardKey) {
      memorizationTaskResetGuardKey = ""
    }
    persistMemorizationTaskState()
  }

  /**
   * «على الضبط» في لوحة الأدمن: تصفير مهام النهاردة (قراءة
   * وحفظ ومراجعة) عند كل الناس كإن اليوم لسه بدأ.
   *
   * مفتاح منع تكرار واحد لكل تأكيد: يتولد عند التأكيد ويتحفظ
   * على القرص مع مفاتيح الفترة وقتها، فإعادة إرسال نفس
   * التأكيد بعد انقطاع نت تستخدم نفس المفتاح والخادم يرجع
   * نفس التصفير بلا جيل جديد. أول ما ينجح يتمسح، فالتأكيد
   * اللي بعده ياخد مفتاحًا جديدًا وتصفيرًا جديدًا مقصودًا.
   * ولو الرد ضاع والتصفير وصل فعلًا (الفترة اتغيرت عن وقت
   * التأكيد) المفتاح المعلّق يترمي، فتأكيد جديد ما يبقاش
   * تكرارًا للقديم بالغلط.
   *
   * رد الخادم: daily_period_key وmemorization_period_key
   * بصيغة «2026-12-27#rN» وreset_at وreset_seq. الحالة
   * المحلية للقراءة والحفظ تتصفر فورًا بالمفاتيح الجديدة،
   * ولو ما وصلتش مفاتيح تتصفر محليًا مع حارس يمنع أي رد
   * قديم من ترجيع الاستلامات القديمة لحد ما الاستطلاع يجيب
   * الجيل الجديد.
   */
  fun resetDailyTasksToday(
    onResult: (Boolean, String) -> Unit = { _, _ -> },
  ) {
    if (dailyTaskResetting) return
    val username = me?.username.orEmpty()
    if (username.isBlank()) {
      onResult(false, "سجل دخولك الأول")
      return
    }
    val beforeDailyKey = refreshDailyTaskPeriod().periodKey
    val beforeMemKey = refreshMemorizationTaskPeriod().periodKey
    val pendingSlot = "admin_tasks_reset_pending_$username"
    val pending = store.cachedJson(pendingSlot)
    val pendingKey = pending?.optString("key").orEmpty()
    val pendingLanded = pendingKey.isNotBlank() &&
      (pending?.optString("daily_period_key").orEmpty()
        .let { it.isNotBlank() && it != beforeDailyKey } ||
        pending?.optString("memorization_period_key").orEmpty()
          .let { it.isNotBlank() && it != beforeMemKey })
    val idempotencyKey = if (pendingKey.isNotBlank() &&
      !pendingLanded) {
      pendingKey
    } else {
      java.util.UUID.randomUUID().toString().also { key ->
        store.putCachedJson(pendingSlot, JSONObject()
          .put("key", key)
          .put("daily_period_key", beforeDailyKey)
          .put("memorization_period_key", beforeMemKey)
          .put("at", System.currentTimeMillis()))
      }
    }
    dailyTaskResetting = true
    scope.launch {
      try {
        val res = Api.adminResetDailyTasksToday(idempotencyKey)
        // نجاح مؤكد: التأكيد الجاي مفتاحه جديد وتصفيره جديد.
        store.putCachedJson(pendingSlot, null)
        if (me?.username != username) return@launch
        val current = refreshDailyTaskPeriod()
        val serverState = DailyTaskState.fromJson(
          res.optJSONObject("daily_tasks")
            ?: res.optJSONObject("user")?.optJSONObject("daily_tasks")
            ?: res.optJSONObject("me")?.optJSONObject("daily_tasks"),
        )
        val newDailyKey = res.strOf(
          "daily_period_key", "new_period_key",
          "reset_period_key", "period_key",
        ).ifBlank { serverState?.periodKey.orEmpty() }
        val resetAtMs = parseServerMillis(res.strOf("reset_at"))
        var keepGuard = false
        dailyTaskState = when {
          serverState != null &&
            serverState.periodKey.isNotBlank() &&
            serverState.periodKey != current.periodKey ->
            mergeDailyTaskServerState(current, serverState)
          newDailyKey.isNotBlank() &&
            newDailyKey != current.periodKey ->
            current.clearedForReset(
              newPeriodKey = newDailyKey,
              newPeriodStartMs = resetAtMs,
            )
          serverState != null &&
            serverState.periodKey == current.periodKey -> {
            val rolledBack = current.clearedForReset()
            current.copy(
              pagesRead = serverState.pagesRead,
              claimedTaskIds = serverState.claimedTaskIds,
              serverClaimedTaskIds = serverState.claimedTaskIds,
              claimKeys = emptyMap(),
              localClaimedRewards = emptyMap(),
              localRewardBalanceGems = 0L,
              serverConfirmed = true,
              loginStreakDay = if (serverState.serverStreakProvided) {
                serverState.loginStreakDay
              } else rolledBack.loginStreakDay,
              lastLoginClaimPeriodStartMs =
                if (serverState.serverStreakProvided) {
                  serverState.lastLoginClaimPeriodStartMs
                } else rolledBack.lastLoginClaimPeriodStartMs,
              lastLoginClaimedDay =
                if (serverState.serverStreakProvided) {
                  serverState.lastLoginClaimedDay
                } else rolledBack.lastLoginClaimedDay,
            )
          }
          else -> {
            keepGuard = true
            current.clearedForReset()
          }
        }
        dailyTaskResetGuardKey =
          if (keepGuard) current.periodKey else ""
        persistDailyTaskState()
        // مهام الحفظ والمراجعة بتتصفر بنفس التأكيد: حالتها
        // المحلية ترجع صفرًا بمفتاح جيلها الجديد، والقديم
        // ما يرجعش لا باستطلاع ولا باستلامات محفوظة.
        val memCurrent = refreshMemorizationTaskPeriod()
        val memServerState = MemorizationTaskState.fromJson(
          res.optJSONObject("memorization_tasks")
            ?: res.optJSONObject("user")
              ?.optJSONObject("memorization_tasks")
            ?: res.optJSONObject("me")
              ?.optJSONObject("memorization_tasks"),
        )
        val newMemKey = res.strOf("memorization_period_key")
          .ifBlank { memServerState?.periodKey.orEmpty() }
        var keepMemGuard = false
        memorizationTaskState = when {
          memServerState != null &&
            memServerState.periodKey.isNotBlank() &&
            memServerState.periodKey != memCurrent.periodKey ->
            mergeMemorizationTaskServerState(
              memCurrent, memServerState)
          newMemKey.isNotBlank() &&
            newMemKey != memCurrent.periodKey ->
            memCurrent.clearedForReset(
              newPeriodKey = newMemKey,
              newPeriodStartMs = resetAtMs,
            )
          memServerState != null &&
            memServerState.periodKey == memCurrent.periodKey ->
            memCurrent.copy(
              pagesRead = memServerState.pagesRead,
              claimedTaskIds = memServerState.claimedTaskIds,
              serverConfirmed = true,
              serverPagesAtMs = 0L,
            )
          else -> {
            keepMemGuard = true
            memCurrent.clearedForReset()
          }
        }
        memorizationTaskResetGuardKey =
          if (keepMemGuard) memCurrent.periodKey else ""
        persistMemorizationTaskState()
        me = me?.copy(
          dailyTasks = dailyTaskState,
          memorizationTasks = memorizationTaskState,
        )
        actionPulse++
        onResult(true, "اتصفّرت مهام النهاردة عند كل الناس ✓")
        // الحالة الرسمية من الخادم على طول؛ الدمج والحراس
        // يمنعوا رجوع الاستلامات القديمة.
        scope.launch { runCatching { refreshMe() } }
      } catch (e: ApiException) {
        // المفتاح المعلّق يفضل: إعادة نفس التأكيد بعد انقطاع
        // نت ترجع نفس التصفير، مش تصفيرًا تاني فوقه.
        onResult(false, e.message
          ?: "معرفناش نصفّر مهام النهاردة دلوقتي")
      } catch (_: Exception) {
        onResult(false, "معرفناش نصفّر مهام النهاردة دلوقتي")
      } finally {
        dailyTaskResetting = false
      }
    }
  }

  /**
   * استلام مهمة مرة واحدة: قفل واجهة فوري ضد الضغط المتكرر،
   * ومفتاح ثابت لنفس المهمة والفترة، والخادم يقفل ذريًا فلا
   * طلبات متوازية تصرف مرتين. الجواهر رصيد بس بلا خبرة/ليفل.
   */
  fun claimDailyTask(
    taskId: String,
    onResult: (Boolean, String) -> Unit = { _, _ -> },
  ) {
    val current = refreshDailyTaskPeriod()
    // نفس إعدادات الشاشة بالضبط (normalized): الزرار ما يقولش
    // «استلام» والاستلام نفسه يحسب بمهمة مختلفة.
    val config = dailyTasksConfig.normalized()
    val username = me?.username.orEmpty()
    if (username.isBlank() || taskId in dailyTaskClaiming) return
    if (current.isServerClaimed(taskId)) {
      onResult(true, "تم الاستلام")
      return
    }
    if (!current.isClaimed(taskId) &&
      !current.isReady(taskId, config)) {
      onResult(false, "المهمة لسه ما خلصتش")
      return
    }
    val key = current.claimKeys[taskId]
      ?: java.util.UUID.randomUUID().toString()
    if (current.claimKeys[taskId] != key) {
      dailyTaskState = current.copy(claimKeys = current.claimKeys + (taskId to key))
      persistDailyTaskState()
    }
    dailyTaskClaiming = dailyTaskClaiming + taskId
    scope.launch {
      try {
        // قبل الاستلام: إتمامات الآيات المعلقة تتزامن الأول
        // وحالة الخادم تتحدث، فالخادم يحسب صفحات القراءة
        // الفعلية مش رقمًا أقدم من تقدم البوابة المحلي.
        // حالة Mongo الأول لكل الأنواع: تسجيل يومي مستلم قبل
        // مسح البرنامج ما يبانش تاني ولا يستلم بلا جواهر
        runCatching { refreshMe() }
        if (config.definition(taskId)?.kind == DailyTaskKind.PAGES) {
          runCatching { flushPending() }
          runCatching { refreshMe() }
          if (me?.username != username) return@launch
          val synced = refreshDailyTaskPeriod()
          if (synced.periodKey != current.periodKey) {
            onResult(false, "اليوم اتجدد، افتح المهام واستلم من جديد")
            return@launch
          }
          if (synced.isServerClaimed(taskId)) {
            onResult(true, "تم الاستلام")
            return@launch
          }
        }
        val res = Api.claimDailyTask(taskId, current.periodKey, key)
        val serverState = DailyTaskState.fromJson(
          res.optJSONObject("daily_tasks")
            ?: res.optJSONObject("user")?.optJSONObject("daily_tasks")
            ?: res.optJSONObject("me")?.optJSONObject("daily_tasks"),
        )
        if (me?.username != username) return@launch
        if (serverState != null) mergeServerDailyTasks(serverState)
        val latest = refreshDailyTaskPeriod()
        // استلام بدأ قبل تصفير الأدمن وخلص بعده ما يرجّعش
        // علامة الاستلام فوق الحالة المصفّرة.
        if (latest.periodKey == current.periodKey &&
          latest.periodKey != dailyTaskResetGuardKey) {
          dailyTaskState = latest.copy(
            claimedTaskIds = latest.claimedTaskIds + taskId,
            serverClaimedTaskIds = latest.serverClaimedTaskIds + taskId,
            localClaimedRewards = emptyMap(),
            localRewardBalanceGems = 0L,
            serverConfirmed = true,
          )
          persistDailyTaskState()
        }
        val user = me
        if (user != null && user.username == username) {
          val reward = res.longOf(
            "reward_gems", "amount_gems", "gems_awarded",
            default = config.rewardFor(taskId, current),
          )
          val serverGems = listOf("gems", "balance_gems", "balance")
            .firstOrNull { res.has(it) && !res.isNull(it) }
            ?.let { res.optLong(it) }
          me = user.copy(
            gems = serverGems ?: (user.gems + reward),
            // totalGems وreadingXpGems ثابتان: مكافأة المهمة رصيد بس.
            dailyTasks = dailyTaskState,
          )
          gemsVersion++
        }
        actionPulse++
        val paid = res.longOf("reward_gems", "amount_gems",
          "gems_awarded", default = 0L)
        onResult(true, if (paid > 0) {
          "تم استلام $paid جوهرة ✓"
        } else {
          "تم الاستلام قبل كده ✓"
        })
        scope.launch { runCatching { refreshMe() } }
      } catch (e: ApiException) {
        if (e.code == 409 && e.errorCode == "already_claimed") {
          val latest = refreshDailyTaskPeriod()
          if (me?.username == username &&
            latest.periodKey == current.periodKey &&
            latest.periodKey != dailyTaskResetGuardKey) {
            dailyTaskState = latest.copy(
              claimedTaskIds = latest.claimedTaskIds + taskId,
              serverClaimedTaskIds = latest.serverClaimedTaskIds + taskId,
              localClaimedRewards = emptyMap(),
              localRewardBalanceGems = 0L,
              serverConfirmed = true,
            )
            persistDailyTaskState()
          }
          onResult(true, "تم الاستلام")
          scope.launch { runCatching { refreshMe() } }
        } else if (e.code == 409 && e.errorCode == "stale_period") {
          refreshDailyTaskPeriod()
          onResult(false, "اليوم اتجدد، افتح المهام واستلم من جديد")
          scope.launch { runCatching { refreshMe() } }
        } else if (e.code == 409 && e.errorCode == "not_ready") {
          // رد حاسم من الخادم بصفحاته المؤكدة: الرقم المعروض
          // يتصحح فورًا، فما يفضلش «قرأت 2.3» وزرار استلام
          // والخادم شايف أقل من المطلوب.
          val latest = refreshDailyTaskPeriod()
          val serverPages = e.pagesRead
          if (me?.username == username &&
            latest.periodKey == current.periodKey &&
            serverPages != null) {
            dailyTaskState = latest.reconcileServerPages(serverPages)
            persistDailyTaskState()
          }
          val required = config.definition(taskId)?.requiredPages ?: 0
          onResult(false, if (serverPages != null && required > 0) {
            val shown = String.format(
              java.util.Locale.US, "%.1f", serverPages)
            "الخادم شايف إنك قرأت $shown من $required صفحة " +
              "لحد دلوقتي، كمّل قراءة واستلم"
          } else {
            "المهمة لسه ما خلصتش عند الخادم، كمّل قراءة واستلم"
          })
        } else if (e.code == 404 || e.code == 405) {
          // مفيش صرف محلي وهمي عند النشر: الخادم بس اللي يصرف.
          onResult(false, "المهام لسه ما اشتغلتش على الخادم، حاول بعدين")
        } else {
          onResult(false, e.message ?: "معرفناش نستلم المكافأة دلوقتي")
        }
      } catch (e: Exception) {
        onResult(false, "معرفناش نستلم المكافأة دلوقتي")
      } finally {
        dailyTaskClaiming = dailyTaskClaiming - taskId
      }
    }
  }

  fun saveMemorizationTasksConfig(
    config: com.iqra.app.data.MemorizationTasksConfig,
  ) {
    val cfg = config.normalized()
    memorizationTasksConfig = cfg
    store.putCachedJson("memorization_tasks_config", cfg.toJson())
    val mergedSettings = JSONObject((adminSettings ?: JSONObject()).toString())
    val keys = cfg.toJson().keys()
    while (keys.hasNext()) {
      val k = keys.next()
      mergedSettings.put(k, cfg.toJson().opt(k))
    }
    adminSettings = mergedSettings
    store.putCachedJson("admin_settings", mergedSettings)
  }

  /**
   * صفحات حفظ/مراجعة فترة المهام الحالية من آيات مكتملة
   * بالبوابة بس، بنفس حساب الخادم: من بداية الفترة الفعالة
   * (لحظة تصفير «على الضبط» لو حصل، مش نص الليل)، ونفس
   * الآية في نفس الفترة تتحسب مرة واحدة مهما اتكررت، فتكرار
   * آية قصيرة ما يفتحش مهمة صفحات عندنا ويترفض عند الخادم.
   * رقم الخادم المؤكد أرضية للعرض، وتصحيح not_ready الحاسم
   * يخلي المعروض رقم الخادم + اللي اتعمل بعده بس.
   */
  fun memorizationTaskPagesToday(): Double {
    val nowMs = System.currentTimeMillis()
    val state = refreshMemorizationTaskPeriod(nowMs)
    val midnight = com.iqra.app.data.MemorizationTasks
      .periodStartMs(nowMs)
    val start = maxOf(midnight, state.periodStartMs)
    val username = me?.username.orEmpty()
    val events = memorizationAppleEvents.filter { event ->
      event.optLong("ts", 0L) >= start &&
        (username.isBlank() ||
          event.optString("username").isBlank() ||
          event.optString("username") == username)
    }
    fun pagesOf(rows: List<JSONObject>): Double {
      val seen = mutableSetOf<Pair<Int, Int>>()
      var pages = 0.0
      for (event in rows) {
        val ref = event.optInt("surah", 0) to event.optInt("ayah", 0)
        if (!seen.add(ref)) continue
        pages += com.iqra.app.data.Quran.ayahPageFraction(
          ref.first, ref.second)
      }
      return pages
    }
    val local = pagesOf(events)
    if (state.serverPagesAtMs > 0L) {
      val beforeRefs = events
        .filter { it.optLong("ts", 0L) <= state.serverPagesAtMs }
        .map { it.optInt("surah", 0) to it.optInt("ayah", 0) }
        .toSet()
      val after = pagesOf(events.filter { event ->
        event.optLong("ts", 0L) > state.serverPagesAtMs &&
          (event.optInt("surah", 0) to event.optInt("ayah", 0)) !in
            beforeRefs
      })
      return state.pagesRead + after
    }
    return maxOf(local, state.pagesRead)
  }

  fun memorizationTaskClaimedIds(): Set<String> {
    val state = refreshMemorizationTaskPeriod()
    // استلامات جيل التصفير الحالي بس؛ اللي قبل التصفير
    // ما ترجعش ولا تقفل استلام ما بعده.
    return state.claimedTaskIds
  }

  /** رصيد مهام الحفظ المحلي التجريبي لا يُعرض عند النشر أبدًا. */
  fun memorizationTasksLocalBalance(): Long = 0L

  /**
   * استلام مهمة حفظ/مراجعة مرة واحدة في الفترة من الخادم
   * فقط، بمعرّف الخادم الرسمي وperiod_key الحالي بجيله
   * (#rN بعد التصفير) ومفتاح منع تكرار محفوظ لنفس الفترة
   * والمهمة، فاستلام ما بعد التصفير مفتاحه جديد. مفيش صرف
   * محلي وهمي، ورصيد بس بلا خبرة ولا ليفل.
   */
  fun claimMemorizationTask(
    taskId: String,
    onResult: (Boolean, String) -> Unit = { _, _ -> },
  ) {
    val username = me?.username?.takeIf { it.isNotBlank() }
      ?: store.username?.takeIf { it.isNotBlank() } ?: return
    val serverTaskId =
      com.iqra.app.data.MemorizationTasks.serverTaskId(taskId)
    if (serverTaskId in memorizationTaskClaiming) return
    val cfg = memorizationTasksConfig.normalized()
    val def = cfg.tasks.firstOrNull {
      it.id == serverTaskId && it.enabled
    }
    if (!cfg.enabled || def == null) {
      onResult(false, "المهمة متوقفة دلوقتي"); return
    }
    if (serverTaskId in memorizationTaskClaimedIds()) {
      onResult(true, "تم الاستلام"); return
    }
    if (memorizationTaskPagesToday() + 0.000001 <
      def.requiredPages.toDouble()) {
      onResult(false, "المهمة لسه ما خلصتش"); return
    }
    val period = refreshMemorizationTaskPeriod().periodKey
    val signature = "$period|$serverTaskId"
    val key = store.pendingIdempotencyKey(
      username, "memorization_task_claim", signature,
    )
    memorizationTaskClaiming = memorizationTaskClaiming + serverTaskId
    scope.launch {
      try {
        // حالة الخادم الأول: لو حصل تصفير أو استلام من جهاز
        // تاني، الفترة والاستلامات تتحدث قبل ما نبعت طلبًا
        // بهوية قديمة يترفض stale.
        runCatching { refreshMe() }
        if (me?.username != username) return@launch
        val synced = refreshMemorizationTaskPeriod()
        if (synced.periodKey != period) {
          onResult(false,
            "المهام اتصفّرت، افتح المهام واستلم من جديد")
          return@launch
        }
        if (serverTaskId in synced.claimedTaskIds) {
          store.clearPendingIdempotencyKey(
            username, "memorization_task_claim", signature)
          onResult(true, "تم الاستلام")
          return@launch
        }
        val res = Api.claimMemorizationTask(
          serverTaskId, period, key)
        store.clearPendingIdempotencyKey(
          username, "memorization_task_claim", signature)
        if (me?.username != username) return@launch
        val serverState = MemorizationTaskState.fromJson(
          res.optJSONObject("memorization_tasks")
            ?: res.optJSONObject("user")
              ?.optJSONObject("memorization_tasks")
            ?: res.optJSONObject("me")
              ?.optJSONObject("memorization_tasks"),
        )
        if (serverState != null) {
          mergeServerMemorizationTasks(serverState)
        }
        // استلام بدأ قبل تصفير وخلص بعده ما يرجّعش علامته
        // فوق الحالة المصفّرة.
        val latest = refreshMemorizationTaskPeriod()
        if (latest.periodKey == period &&
          latest.periodKey != memorizationTaskResetGuardKey) {
          memorizationTaskState = latest.copy(
            claimedTaskIds = latest.claimedTaskIds + serverTaskId,
            serverConfirmed = true,
          )
          persistMemorizationTaskState()
        }
        val user = me
        if (user != null && user.username == username) {
          val reward = res.longOf(
            "reward_gems", "amount_gems", "gems_awarded",
            default = def.rewardGems,
          )
          val serverGems = listOf("gems", "balance_gems", "balance")
            .firstOrNull { res.has(it) && !res.isNull(it) }
            ?.let { res.optLong(it) }
          me = user.copy(
            gems = serverGems ?: (user.gems + reward),
            memorizationTasks = memorizationTaskState,
          )
          gemsVersion++
        }
        actionPulse++
        onResult(true, "تم الاستلام")
        scope.launch { runCatching { refreshMe() } }
      } catch (e: ApiException) {
        if (e.code == 409 && e.errorCode == "already_claimed") {
          store.clearPendingIdempotencyKey(
            username, "memorization_task_claim", signature)
          val latest = refreshMemorizationTaskPeriod()
          if (me?.username == username &&
            latest.periodKey == period &&
            latest.periodKey != memorizationTaskResetGuardKey) {
            memorizationTaskState = latest.copy(
              claimedTaskIds = latest.claimedTaskIds + serverTaskId,
              serverConfirmed = true,
            )
            persistMemorizationTaskState()
          }
          onResult(true, "تم الاستلام")
          scope.launch { runCatching { refreshMe() } }
        } else if (e.code == 409 &&
          e.errorCode == "stale_period") {
          onResult(false,
            "المهام اتصفّرت، افتح المهام واستلم من جديد")
          scope.launch { runCatching { refreshMe() } }
        } else if (e.code == 409 && e.errorCode == "not_ready") {
          val latest = refreshMemorizationTaskPeriod()
          val serverPages = e.pagesRead
          if (me?.username == username &&
            latest.periodKey == period && serverPages != null) {
            memorizationTaskState = latest.copy(
              pagesRead = serverPages,
              serverPagesAtMs = System.currentTimeMillis(),
              serverConfirmed = true,
            )
            persistMemorizationTaskState()
          }
          onResult(false, if (serverPages != null) {
            val shown = String.format(
              java.util.Locale.US, "%.1f", serverPages)
            "الخادم شايف إنك عملت $shown من " +
              "${def.requiredPages} صفحة لحد دلوقتي، كمّل واستلم"
          } else {
            "المهمة لسه ما خلصتش عند الخادم، كمّل واستلم"
          })
        } else if (e.code == 404 || e.code == 405) {
          onResult(false, "مهام الحفظ لسه ما اشتغلتش على الخادم، حاول بعدين")
        } else {
          onResult(false, e.message ?: "معرفناش نستلم المكافأة دلوقتي")
        }
      } catch (_: Exception) {
        onResult(false, "معرفناش نستلم المكافأة دلوقتي")
      } finally {
        memorizationTaskClaiming =
          memorizationTaskClaiming - serverTaskId
      }
    }
  }

  fun saveWirdiConfig(config: com.iqra.app.data.WirdiConfig) {
    val cfg = config.normalized()
    wirdiConfig = cfg
    store.putCachedJson("wirdi_config", cfg.toJson())
    val mergedSettings = JSONObject((adminSettings ?: JSONObject()).toString())
    val keys = cfg.toJson().keys()
    while (keys.hasNext()) {
      val k = keys.next()
      mergedSettings.put(k, cfg.toJson().opt(k))
    }
    adminSettings = mergedSettings
    store.putCachedJson("admin_settings", mergedSettings)
    Reminder.schedulePrayer(appContext)
    if (!cfg.enabled && screen == Screen.WIRDI) screen = Screen.READING
  }

  fun saveDailyTasksConfig(config: DailyTasksConfig) {
    val cfg = config.normalized()
    dailyTasksConfig = cfg
    store.putCachedJson("daily_tasks_config", cfg.toJson())
    val mergedSettings = JSONObject((adminSettings ?: JSONObject()).toString())
    val keys = cfg.toJson().keys()
    while (keys.hasNext()) {
      val k = keys.next()
      mergedSettings.put(k, cfg.toJson().opt(k))
    }
    adminSettings = mergedSettings
    store.putCachedJson("admin_settings", mergedSettings)
    refreshDailyTaskPeriod()
  }

  private fun memorizationUsername(): String =
    me?.username?.takeIf { it.isNotBlank() }
      ?: store.username?.takeIf { it.isNotBlank() } ?: ""

  private fun persistMemorizationLogs(
    username: String,
    logs: List<MemorizationSessionLog>,
  ) {
    if (username.isBlank()) return
    val pruned = MemorizationSessionLog.prune(logs)
    store.putAccountJson(
      "memorization_logs", username,
      JSONObject().put("logs", MemorizationSessionLog.listToJson(pruned)),
    )
    val index = store.cachedJson("memorization_log_users")
      ?.optJSONArray("users")?.let { arr ->
        List(arr.length()) { arr.optString(it) }
      }?.filter { it.isNotBlank() }?.toMutableSet() ?: mutableSetOf()
    if (index.add(username)) {
      store.putCachedJson(
        "memorization_log_users",
        JSONObject().put("users", JSONArray(index.sorted())),
      )
    }
  }

  private fun localMemorizationLogsFor(
    username: String,
  ): List<MemorizationSessionLog> {
    if (username.isBlank()) return emptyList()
    val raw = store.accountJson("memorization_logs", username)
    val logs = MemorizationSessionLog.prune(
      MemorizationSessionLog.listFromJson(raw?.optJSONArray("logs"))
    )
    // الحذف بعد شهر يتنفذ محليًا فور القراءة، مش يستنى الخادم.
    persistMemorizationLogs(username, logs)
    return logs
  }

  fun loadMemorizationLogs(
    username: String = memorizationUsername(),
  ): List<MemorizationSessionLog> {
    memorizationLogs = localMemorizationLogsFor(username)
    syncPendingMemorizationLogs(username)
    refreshMyMemorizationLogs(username)
    return memorizationLogs
  }

  /**
   * جلب لوج المستخدم من خادم النشر ودمجه مع المحلي، عشان السجل
   * يرجع بعد مسح التطبيق أو الدخول من جهاز تاني. الجلسات
   * المحلية اللي لسه ما اتبعتتش تفضل موجودة، والدمج بالمعرّف
   * الثابت يمنع التكرار. قبل دعم الخادم للمسار يفضل المحلي.
   */
  private fun refreshMyMemorizationLogs(username: String) {
    if (username.isBlank()) return
    scope.launch {
      runCatching {
        val response = Api.myMemorizationLogs()
        val serverLogs = MemorizationSessionLog.listFromJson(
          response.optJSONArray("logs")
            ?: response.optJSONArray("items")
            ?: response.optJSONArray("sessions")
        ).map { it.copy(pendingSync = false) }
        if (serverLogs.isEmpty()) return@runCatching
        val local = localMemorizationLogsFor(username)
        val byId = LinkedHashMap<String, MemorizationSessionLog>()
        serverLogs.forEach { byId[it.id] = it }
        local.forEach { log ->
          val server = byId[log.id]
          if (server == null || log.pendingSync) byId[log.id] = log
        }
        val merged = MemorizationSessionLog.prune(byId.values.toList())
        persistMemorizationLogs(username, merged)
        if (username == memorizationUsername()) {
          memorizationLogs = merged
        }
      }
    }
  }

  /**
   * إعادة محاولة إرسال جلسات ما وصلتش لخادم النشر. معرّف الجلسة
   * ثابت، فالخادم يقدر يمنع التكرار بمفتاح فريد على المعرّف.
   */
  private fun syncPendingMemorizationLogs(username: String) {
    if (username.isBlank()) return
    localMemorizationLogsFor(username)
      .filter { it.pendingSync }
      .forEach { log ->
        if (!memorizationSyncInFlight.add(log.id)) return@forEach
        scope.launch {
          try {
            Api.createMemorizationLog(log.toJson())
            val latest = localMemorizationLogsFor(username).map {
              if (it.id == log.id) it.copy(pendingSync = false) else it
            }
            persistMemorizationLogs(username, latest)
            if (username == memorizationUsername()) {
              memorizationLogs = latest
            }
          } catch (_: Throwable) {
            // الخادم الحالي لا يعرف المسار؛ السجل يفضل محليًا.
          } finally {
            memorizationSyncInFlight.remove(log.id)
          }
        }
      }
  }

  /** اختيارات وعداد وموضع الحفظ والمراجعة لكل حساب على الجهاز. */
  fun loadMemorizationPreferences(): MemorizationPreferences {
    val username = memorizationUsername()
    if (username.isBlank()) return MemorizationPreferences()
    return MemorizationPreferences.fromJson(
      store.accountJson("memorization_preferences", username)
    )
  }

  fun saveMemorizationPreferences(
    preferences: MemorizationPreferences,
  ) {
    val username = memorizationUsername()
    if (username.isBlank()) return
    store.putAccountJson(
      "memorization_preferences", username, preferences.toJson(),
    )
  }

  /** مسودة جلسة شغالة: لو التطبيق اتقتل، الجلسة تتسجل غير مكتملة. */
  fun saveMemorizationDraft(log: MemorizationSessionLog?) {
    val username = memorizationUsername()
    if (username.isBlank()) return
    store.putAccountJson("memorization_draft", username, log?.toJson())
  }

  fun takeMemorizationDraft(): MemorizationSessionLog? {
    val username = memorizationUsername()
    if (username.isBlank()) return null
    val draft = MemorizationSessionLog.fromJson(
      store.accountJson("memorization_draft", username)
    )
    if (draft != null) saveMemorizationDraft(null)
    return draft
  }

  /**
   * تسجيل جلسة حفظ/مراجعة محليًا فورًا، ثم محاولة خادم النشر.
   * الخادم الحالي لا يعرف المسار، فالفشل لا يمسح السجل ولا يوقف
   * المستخدم؛ يفضل pending_sync لحد النشر.
   */
  fun recordMemorizationLog(log: MemorizationSessionLog) {
    val username = log.username.ifBlank { memorizationUsername() }
    if (username.isBlank()) return
    val normalized = log.copy(
      username = username,
      email = log.email.ifBlank { me?.email ?: username },
      displayName = log.displayName.ifBlank { me?.displayName ?: "" },
    ).normalized()
    val current = if (username == memorizationUsername()) {
      memorizationLogs
    } else localMemorizationLogsFor(username)
    val merged = MemorizationSessionLog.prune(
      listOf(normalized) + current.filter { it.id != normalized.id }
    )
    persistMemorizationLogs(username, merged)
    if (username == memorizationUsername()) memorizationLogs = merged
    saveMemorizationDraft(null)
    syncPendingMemorizationLogs(username)
  }

  fun deleteMyMemorizationLog(id: String) {
    val username = memorizationUsername()
    if (username.isBlank()) return
    // جلسة مهمة ولي أمر محمية: الابن ما يقدرش يحذف لوج أبوه،
    // لا من بطاقة واحدة ولا من حذف الكل. الخادم يفرض نفس القاعدة.
    val target = memorizationLogs.firstOrNull { it.id == id }
    if (target?.protectedFromRecipientDelete == true) return
    memorizationLogs = memorizationLogs.filter { it.id != id }
    persistMemorizationLogs(username, memorizationLogs)
    scope.launch { runCatching { Api.deleteMyMemorizationLog(id) } }
  }

  fun deleteMyMemorizationLogs() {
    val username = memorizationUsername()
    if (username.isBlank()) return
    memorizationLogs = memorizationLogs.filter {
      it.protectedFromRecipientDelete
    }
    persistMemorizationLogs(username, memorizationLogs)
    saveMemorizationDraft(null)
    scope.launch { runCatching { Api.deleteMyMemorizationLogs() } }
  }

  /**
   * موضع تنفيذ مهمة تشجيع محفوظ لكل حساب ومهمة لوحده، فلا يلخبط
   * اختيارات الحفظ/المراجعة الشخصية ولا يورثه حساب تاني.
   */
  fun loadEncouragementCheckpoint(
    task: EncouragementTask,
  ): MemorizationCheckpoint {
    val username = memorizationUsername()
    val saved = if (username.isBlank()) null else {
      store.accountJson(
        "memorization_encouragement_${task.id}", username,
      )?.let {
        MemorizationCheckpoint.fromJson(it, task.selection.mode)
      }
    }
    val server = task.checkpoint()
    if (saved == null || saved.selection != task.selection.normalized()) {
      return server
    }
    // الأتقدم يكسب: تقدم محلي لسه ما وصلش الخادم ما يرجعش لورا،
    // وتقدم خادم أحدث من جهاز تاني ما يتداسش بكاش قديم.
    fun score(cp: MemorizationCheckpoint): Long {
      val refs = cp.selection.refs()
      val index = refs.indexOf(cp.currentSurah to cp.currentAyah)
        .coerceAtLeast(0)
      return cp.completedRounds.toLong() * 1_000_000L +
        index.toLong() * 1_000L + cp.currentWord
    }
    return if (score(saved) >= score(server)) saved else server
  }

  fun saveEncouragementCheckpoint(
    taskId: String,
    checkpoint: MemorizationCheckpoint,
  ) {
    val username = memorizationUsername()
    if (username.isBlank() || taskId.isBlank()) return
    store.putAccountJson(
      "memorization_encouragement_$taskId", username,
      checkpoint.normalized().toJson(),
    )
  }

  private val encouragementSyncInFlight =
    java.util.Collections.synchronizedSet(mutableSetOf<String>())

  /**
   * إتمام معلق محفوظ على القرص قبل الشبكة: لو خلّص في آخر ثانية
   * والنت قطع أو التطبيق اتقتل، الإتمام يتعاد بنفس المفتاح لحد
   * ما الخادم يحسمه مرة واحدة بساعته هو، مش ساعة الموبايل.
   */
  private fun savePendingEncouragementCompletion(
    username: String, taskId: String, body: JSONObject,
  ) {
    val map = store.accountJson(
      "encouragement_pending_completions", username,
    ) ?: JSONObject()
    map.put(taskId, body)
    store.putAccountJson(
      "encouragement_pending_completions", username, map,
    )
  }

  private fun clearPendingEncouragementCompletion(
    username: String, taskId: String,
  ) {
    val map = store.accountJson(
      "encouragement_pending_completions", username,
    ) ?: return
    if (!map.has(taskId)) return
    map.remove(taskId)
    store.putAccountJson(
      "encouragement_pending_completions", username, map,
    )
  }

  /** إعادة إتمام معلق بعد كل استطلاع ناجح، بنفس المفتاح الثابت. */
  fun retryPendingEncouragementCompletions() {
    val username = memorizationUsername()
    if (username.isBlank() || !loggedIn) return
    val map = store.accountJson(
      "encouragement_pending_completions", username,
    ) ?: return
    val taskIds = map.keys().asSequence().toList()
    if (taskIds.isEmpty()) return
    scope.launch {
      for (taskId in taskIds) {
        if (username != memorizationUsername()) return@launch
        val body = map.optJSONObject(taskId) ?: continue
        val flightKey = "encouragement-complete-retry:$taskId"
        if (!encouragementSyncInFlight.add(flightKey)) continue
        try {
          val completion = Api.completeEncouragementTask(
            taskId,
            body.optJSONObject("session_log")?.optString("id").orEmpty(),
            "encouragement-complete:$taskId:" +
              body.optJSONObject("session_log")?.optString("id").orEmpty(),
            body,
          )
          clearPendingEncouragementCompletion(username, taskId)
          if (completion.has("user") || completion.has("me") ||
            completion.has("gems") ||
            completion.has("incoming_encouragements") ||
            completion.has("outgoing_encouragements")) {
            applyMe(completion)
          }
        } catch (e: ApiException) {
          // حسم نهائي أو رفض صريح: ما نعيدش للأبد. قطع/خادم
          // مشغول يفضل معلقًا للدورة الجاية.
          if (e.code in setOf(400, 403, 404, 409, 410, 422)) {
            clearPendingEncouragementCompletion(username, taskId)
          }
        } catch (_: Exception) {
          // يفضل معلقًا ويتعاد مع الاستطلاع الجاي
        } finally {
          encouragementSyncInFlight.remove(flightKey)
        }
      }
    }
  }

  /**
   * مزامنة تقدم مهمة بعد آية/مرة/خروج. المفتاح ثابت لنفس الموضع
   * فإعادة الإرسال لا تزود تقدمًا ولا تصرف مرتين؛ والخادم وحده
   * يقرر الصرف أو الرجوع بقفل ذري عند حد الانتهاء.
   * الإتمام يتبعت الأول بطلب واحد فيه اللوج والموضع، مش بعد
   * طلب تقدم متسلسل ياكل آخر ثانية قبل الانتهاء.
   */
  fun syncEncouragementProgress(
    task: EncouragementTask,
    checkpoint: MemorizationCheckpoint,
    sessionLog: MemorizationSessionLog? = null,
    completed: Boolean = false,
    onResult: (Boolean, String) -> Unit = { _, _ -> },
  ) {
    val username = memorizationUsername()
    if (username.isBlank() || task.id.isBlank()) {
      onResult(false, "المهمة مش موجودة دلوقتي")
      return
    }
    val cp = checkpoint.normalized()
    saveEncouragementCheckpoint(task.id, cp)
    val key = listOf(
      "encouragement", task.id, cp.completedRounds,
      cp.currentSurah, cp.currentAyah, cp.currentWord,
      if (completed) "complete" else "progress",
      sessionLog?.id.orEmpty(),
    ).joinToString(":")
    val body = JSONObject()
      .put("completed_rounds", cp.completedRounds)
      .put("current_surah", cp.currentSurah)
      .put("current_ayah", cp.currentAyah)
      .put("current_word", cp.currentWord)
      .put("completed", completed)
      .put("idempotency_key", key)
    sessionLog?.let { body.put("session_log", it.toJson()) }
    if (completed) {
      savePendingEncouragementCompletion(username, task.id, body)
    }
    if (!encouragementSyncInFlight.add(key)) {
      // نفس المحاولة شغالة: ما نقولش نجحت قبل رد الخادم،
      // والإتمام المعلق المحفوظ هيتعاد لو المحاولة دي وقعت.
      onResult(false, "")
      return
    }
    scope.launch {
      try {
        if (completed) {
          val completion = Api.completeEncouragementTask(
            task.id,
            sessionLog?.id.orEmpty(),
            "encouragement-complete:${task.id}:${sessionLog?.id.orEmpty()}",
            body,
          )
          clearPendingEncouragementCompletion(username, task.id)
          if (completion.has("user") || completion.has("me") ||
            completion.has("gems") ||
            completion.has("incoming_encouragements") ||
            completion.has("outgoing_encouragements")) {
            applyMe(completion)
          }
          // اللوج/التقدم يتوثق بعد الحسم، وفشله ما يرجعش الصرف.
          runCatching { Api.updateEncouragementProgress(task.id, body) }
        } else {
          val response = Api.updateEncouragementProgress(task.id, body)
          if (response.has("user") || response.has("me") ||
            response.has("incoming_encouragements") ||
            response.has("outgoing_encouragements")) {
            applyMe(response)
          }
        }
        if (username == memorizationUsername()) {
          runCatching { pollOnce() }
        }
        onResult(true, if (completed) {
          "خلصت المهمة واتأكدت عند الخادم ✓"
        } else "")
      } catch (e: ApiException) {
        if (completed &&
          e.code in setOf(400, 403, 404, 409, 410, 422)) {
          clearPendingEncouragementCompletion(username, task.id)
        }
        onResult(false, e.message ?: "معرفناش نأكد تقدم المهمة دلوقتي")
      } catch (_: Exception) {
        onResult(false, "معرفناش نأكد تقدم المهمة دلوقتي")
      } finally {
        encouragementSyncInFlight.remove(key)
      }
    }
  }

  private fun allLocalMemorizationLogs(): List<MemorizationSessionLog> {
    val users = store.cachedJson("memorization_log_users")
      ?.optJSONArray("users")?.let { arr ->
        List(arr.length()) { arr.optString(it) }
      }?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
    val current = memorizationUsername()
    return MemorizationSessionLog.prune(
      (users + current).filter { it.isNotBlank() }
        .flatMap { localMemorizationLogsFor(it) }
    )
  }

  /**
   * سجل الأدمن: خادم النشر هو المرجع لبحث أي بريد. قبل النشر
   * نعرض سجلات الجهاز المحلية فقط ولا نخترع بيانات مستخدمين.
   */
  fun refreshAdminMemorizationLogs(query: String = "") {
    val q = query.trim().lowercase()
    adminMemorizationLogs = allLocalMemorizationLogs().filter { log ->
      q.isBlank() || log.email.lowercase().contains(q) ||
        log.username.lowercase().contains(q) ||
        log.displayName.lowercase().contains(q)
    }
    scope.launch {
      runCatching {
        val response = Api.adminMemorizationLogs(query)
        val serverLogs = MemorizationSessionLog.prune(
          MemorizationSessionLog.listFromJson(
            response.optJSONArray("logs")
              ?: response.optJSONArray("items")
              ?: response.optJSONArray("sessions")
          )
        )
        // رد خادم فاضي قبل دعم المسار لا يمحو المحلي الظاهر للأدمن.
        if (serverLogs.isNotEmpty()) {
          adminMemorizationLogs = serverLogs
        }
      }
    }
  }

  fun deleteAdminMemorizationLogsForUser(username: String) {
    val target = username.trim()
    if (target.isBlank()) return
    adminMemorizationLogs = adminMemorizationLogs.filter {
      !it.username.equals(target, ignoreCase = true) &&
        !it.email.equals(target, ignoreCase = true)
    }
    val localUsers = store.cachedJson("memorization_log_users")
      ?.optJSONArray("users")?.let { arr ->
        List(arr.length()) { arr.optString(it) }
      } ?: emptyList()
    localUsers.filter { it.equals(target, ignoreCase = true) }
      .forEach { persistMemorizationLogs(it, emptyList()) }
    if (memorizationUsername().equals(target, ignoreCase = true)) {
      memorizationLogs = emptyList()
    }
    scope.launch {
      runCatching { Api.adminDeleteMemorizationLogsForUser(target) }
    }
  }

  fun deleteAllAdminMemorizationLogs() {
    adminMemorizationLogs = emptyList()
    val localUsers = store.cachedJson("memorization_log_users")
      ?.optJSONArray("users")?.let { arr ->
        List(arr.length()) { arr.optString(it) }
      } ?: emptyList()
    (localUsers + memorizationUsername()).filter { it.isNotBlank() }
      .toSet().forEach { persistMemorizationLogs(it, emptyList()) }
    memorizationLogs = emptyList()
    saveMemorizationDraft(null)
    scope.launch { runCatching { Api.adminDeleteAllMemorizationLogs() } }
  }

  fun saveMemorizationConfig(config: MemorizationConfig) {
    val cfg = config.normalized()
    memorizationConfig = cfg
    store.putCachedJson("memorization_config", cfg.toJson())
    if (donationConfig.maxDurationDays != cfg.maxDurationDays) {
      donationConfig = donationConfig.copy(
        maxDurationDays = cfg.maxDurationDays,
      ).normalized()
      store.putCachedJson("donation_config", donationConfig.toJson())
    }
    val mergedSettings = JSONObject((adminSettings ?: JSONObject()).toString())
    val keys = cfg.toJson().keys()
    while (keys.hasNext()) {
      val k = keys.next()
      mergedSettings.put(k, cfg.toJson().opt(k))
    }
    adminSettings = mergedSettings
    store.putCachedJson("admin_settings", mergedSettings)
    if (!cfg.enabled && screen == Screen.MEMORIZATION) {
      memorizationActive = false
      memorizationProgressPercent = 0
      screen = Screen.READING
    }
  }

  /** كل طلبات الأدمن بالتوازي لا متسلسلة: زمن أبطأ طلب بس */
  fun refreshAdminAll() {
    refreshAdminStats()
    refreshAdminUsers()
    refreshAdminWithdrawals()
    refreshAdminBroadcasts()
    refreshAdminSettings()
    refreshAdminDonations()
    if (me?.hasPerm("memorization") == true) {
      refreshAdminMemorizationLogs("")
    }
  }

  /** تجهيز كل الشاشات في الخلفية بعد الدخول، كله بالتوازي */
  fun prefetchScreens() {
    if (!loggedIn || deviceKeyRegistering) return
    listOf("daily", "weekly", "monthly").forEach { refreshLeaderboard(it) }
    // تفاح قديم محلي يترفع ويتزامن، وترتيب الحفظ يتجاب من الخادم
    syncMemorizationApples()
    listOf("daily", "weekly", "monthly").forEach {
      refreshMemorizationLeaderboard(it)
    }
    refreshProofs()
    refreshMyWithdrawals()
    if (me?.isAdmin == true && !adminPrefetchStarted) {
      adminPrefetchStarted = true
      refreshAdminAll()
    }
  }

  /** هوية الفترة الحالية محليًا بنفس صيغة الخادم (تاريخ البداية
   *  بتوقيت مصر، والشهري سنة-شهر). */
  private fun currentLeaderboardPeriodKey(period: String): String {
    val start = leaderboardPeriodStartMillis(
      period, System.currentTimeMillis(),
      dailyTasksConfig.leaderboardDailyResetHourCairo)
    val cal = java.util.Calendar.getInstance(
      java.util.TimeZone.getTimeZone("Africa/Cairo"))
      .apply { timeInMillis = start }
    val year = cal.get(java.util.Calendar.YEAR)
    val month = cal.get(java.util.Calendar.MONTH) + 1
    val day = cal.get(java.util.Calendar.DAY_OF_MONTH)
    return if (period == "monthly") {
      "%04d-%02d".format(year, month)
    } else {
      "%04d-%02d-%02d".format(year, month, day)
    }
  }

  /**
   * كاش الفترة دي من فترة خلصت؟ نهاية الفترة من الخادم (أو من
   * التحديث المحلي) عدّت، أو الكاش اتخزن قبل بداية الفترة
   * الحالية، أو مفيش هوية فترة أصلًا (كاش قديم قبل الميتا) —
   * في كل الحالات ما يتعرضش ولا يتزود عليه كأنه الفترة الحالية.
   */
  private fun leaderboardCacheExpired(period: String): Boolean {
    val meta = leaderboardRewardMetaByPeriod[period] ?: return true
    val nowMs = System.currentTimeMillis()
    val endMs = parseServerMillis(
      meta.strOf("period_ends_at", "period_end_at"))
      .takeIf { it > 0 }
      ?: meta.optLong("period_end_at_ms", 0L)
    if (endMs > 0) return endMs <= nowMs
    val cachedAt = meta.optLong("cached_at_ms", 0L)
    if (cachedAt <= 0L) return true
    return cachedAt < leaderboardPeriodStartMillis(
      period, nowMs, dailyTasksConfig.leaderboardDailyResetHourCairo)
  }

  /** شيل كاش أي فترة خلصت من الذاكرة والقرص فورًا، فترتيب
   *  امبارح ما يفضلش معروض على إنه النهاردة لو النت قطع أو
   *  التطبيق فضل مفتوح عبر نص الليل. */
  fun pruneExpiredLeaderboardCache() {
    val lists = leaderboardByPeriod.toMutableMap()
    val mes = leaderboardMeByPeriod.toMutableMap()
    val metas = leaderboardRewardMetaByPeriod.toMutableMap()
    var changed = false
    for (period in listOf("daily", "weekly", "monthly")) {
      if (!leaderboardCacheExpired(period)) continue
      if (lists[period]?.isNotEmpty() == true || mes[period] != null ||
        metas[period] != null) {
        changed = true
        persistList("lb_$period", emptyList())
        store.putCachedJson("lb_me_$period", null)
        store.putCachedJson("lb_reward_meta_$period", null)
      }
      lists[period] = emptyList()
      mes[period] = null
      metas[period] = null
    }
    if (changed) {
      leaderboardByPeriod = lists
      leaderboardMeByPeriod = mes
      leaderboardRewardMetaByPeriod = metas
    }
  }

  /**
   * تحديث تفاؤلي لحظي لصف المستخدم في الترتيب المخزن (كل فترة) عند
   * كسب آية أو إبطالها: الجواهر تزيد/تنقص وإعادة ترتيب محلية، ففتح
   * الترتيب بعد الكسب يلاقيها مظبوطة فورًا قبل أي رد خادم.
   *
   * إصلاح غياب الترتيب (1.0.74): قبل كده اللي مش موجود أصلًا في
   * القائمة المخزنة (مستخدم جديد، أو أول قراءة في الفترة، أو بره
   * أعلى 50) كان بيتساب بره خالص لحد ما الخادم يرد. دلوقتي صفّه
   * بيتبني ويتدخل فورًا بجواهر الفترة من «me» + الدلتا، وصف «أنت»
   * في الشاشة بيظهر دايمًا. وكاش فترة منتهية بيتصفر قبل الإضافة
   * عشان جواهر النهاردة ما تتزودش على ترتيب امبارح.
   */
  private fun bumpLeaderboard(delta: Long) {
    val current = me ?: return
    val username = current.username
    if (delta == 0L || username.isBlank()) return
    val nowMs = System.currentTimeMillis()
    val updatedMe = leaderboardMeByPeriod.toMutableMap()
    val updatedMeta = leaderboardRewardMetaByPeriod.toMutableMap()
    // الفترات التلاتة صراحة، مش مفاتيح الخريطة الموجودة بس:
    // بعد خروج/تبديل حساب الخريطة كانت فاضية فأول قراءة ما
    // تتسجلش في أي ترتيب لحد ما الخادم يرد.
    val updated = listOf("daily", "weekly", "monthly").associateWith { period ->
      val expired = leaderboardCacheExpired(period)
      val list = if (expired) emptyList()
        else leaderboardByPeriod[period].orEmpty()
      // صف «أنا» المخزن لحساب تاني على نفس الجهاز ما يتورثش.
      val serverMe = if (expired) null else leaderboardMeByPeriod[period]
        ?.takeIf {
          it.strOf("username", "user").equals(username, ignoreCase = true)
        }
      val idx = list.indexOfFirst {
        it.strOf("username", "user").equals(username, ignoreCase = true)
      }
      val baseGems = when {
        idx >= 0 -> list[idx].longOf("gems", "total_gems", "earned", "score")
        serverMe != null -> serverMe.longOf("gems", "total_gems", "earned", "score")
        else -> 0L
      }
      val myGems = (baseGems + delta).coerceAtLeast(0)
      // صف «أنت» يتحدث دايمًا حتى لو بره أعلى 50
      val meRow = JSONObject(serverMe?.toString() ?: "{}")
        .put("username", username)
        .put("display_name", current.displayName.ifBlank {
          serverMe?.strOf("display_name").orEmpty()
        })
        .put("avatar_url", current.avatarUrl ?: serverMe?.strOf("avatar_url").orEmpty())
        .put("gems", myGems)
      if (current.level > 0) meRow.put("level", current.level)
      updatedMe[period] = meRow
      store.putCachedJson("lb_me_$period", meRow)
      // هوية الفترة الحالية تتخزن مع الصف المحلي، فالكاش اللي
      // اتبنى من قراءة النهاردة ما يتعاملش كأنه كاش قديم مجهول
      // الفترة ويتمسح في أول تحديث/إقلاع.
      val meta = if (expired) JSONObject()
        else JSONObject(updatedMeta[period]?.toString() ?: "{}")
      meta.put("period_key", currentLeaderboardPeriodKey(period))
        .put("period_end_at_ms", leaderboardPeriodEndMillis(
          period, nowMs,
          dailyTasksConfig.leaderboardDailyResetHourCairo))
        .put("cached_at_ms", nowMs)
      updatedMeta[period] = meta
      store.putCachedJson("lb_reward_meta_$period", meta)
      if (idx < 0 && myGems <= 0L) {
        if (expired) persistList("lb_$period", emptyList())
        return@associateWith list
      }
      val row = if (idx >= 0) JSONObject(list[idx].toString())
        else JSONObject(meRow.toString())
      val field = listOf("gems", "earned", "score", "total_gems")
        .firstOrNull { row.has(it) && !row.isNull(it) } ?: "gems"
      row.put(field, myGems)
      if (field != "gems") row.put("gems", myGems)
      if (delta > 0) {
        // وصلت للرقم الجديد دلوقتي، فالمتعادل اللي كان فوقي قبلي
        // يفضل فوقي والفرز المستقر يحافظ على ده.
        row.put("reached_at_ms", nowMs)
        row.remove("reached_ledger_id")
      }
      val next = list.toMutableList()
      if (idx >= 0) next[idx] = row else next.add(row)
      val sorted = renumberLeaderboard(
        next.sortedByDescending {
          it.longOf("gems", "total_gems", "earned", "score")
        }
      )
      // رقمي الحقيقي لو دخلت أعلى 50؛ لو براها يفضل رقم الخادم
      // القديم لحد التحديث الجاي، وصف «أنت» ظاهر بجواهره على أي حال
      val myIndex = sorted.indexOfFirst {
        it.strOf("username", "user").equals(username, ignoreCase = true)
      }
      if (myIndex >= 0) {
        meRow.put("rank", myIndex + 1)
        store.putCachedJson("lb_me_$period", meRow)
      }
      sorted.also { persistList("lb_$period", it) }
    }
    leaderboardByPeriod = updated
    leaderboardMeByPeriod = updatedMe
    leaderboardRewardMetaByPeriod = updatedMeta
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
    val username = u.strOf("username", "user", "email")
    if (username.isBlank()) return
    fun patch(list: List<JSONObject>) = list.map { row ->
      if (row.strOf("username", "user", "email") == username)
        JSONObject(row.toString()).apply {
          val keys = u.keys()
          while (keys.hasNext()) { val k = keys.next(); put(k, u.opt(k)) }
          if (!has("username")) put("username", username)
        }
      else row
    }
    adminUsers = patch(adminUsers)
    adminBannedUsers = when {
      u.has("banned") && !u.optBoolean("banned") ->
        adminBannedUsers.filter {
          it.strOf("username", "user", "email") != username
        }
      u.optBoolean("banned") &&
        adminBannedUsers.none {
          it.strOf("username", "user", "email") == username
        } -> listOf(
          JSONObject(u.toString()).apply {
            if (!has("username")) put("username", username)
          }) + adminBannedUsers
      else -> patch(adminBannedUsers)
    }
    leaderboardByPeriod = leaderboardByPeriod.mapValues { (_, list) -> patch(list) }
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
    val expiredIds = rawItems.filter { broadcastExpired(it) }
      .map { it.strOf("id", "_id") }
    if (expiredIds.isNotEmpty()) Notifier.cancel(appContext, expiredIds)
    val items = rawItems.filter {
      it.strOf("id", "_id") !in deleted && !broadcastExpired(it)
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
          broadcastDisplayTitle(b),
          broadcastDisplayBody(b),
          b.strOf("id", "_id").hashCode(),
          timeoutMs = (broadcastExpiryMillis(b) -
            System.currentTimeMillis()).coerceAtLeast(0L),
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
  /** بعد حذف الأدمن الكل من الداتا: نمسح النسخ المحلية والإشعارات فورًا. */
  fun clearAllBroadcastMessagesLocal() {
    val ids = (adminBroadcastsList + broadcasts)
      .map { it.strOf("id", "_id") }.filter { it.isNotBlank() }
    Notifier.cancel(appContext, ids)
    adminBroadcastsList = emptyList()
    broadcasts = emptyList()
    unreadBroadcasts = 0
    store.cachedBroadcasts = JSONArray()
    persistList("admin_broadcasts", emptyList())
  }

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
    if (deviceKeyRegistering) return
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
    if (!loggedIn || polling || deviceKeyRegistering) return
    polling = true
    try {
      refreshDailyTaskPeriod()
      val versionAtStart = gemsVersion
      val res = Api.poll()
      res.optJSONObject("me")?.let { meObj ->
        listOf(
          "pending_donations", "outgoing_donations",
          "incoming_encouragements", "outgoing_encouragements",
        ).forEach { key ->
          if (!meObj.has(key) && res.has(key)) {
            meObj.put(key, res.opt(key))
          }
        }
        applyMe(meObj, keepLocalGems = gemsVersion != versionAtStart)
      }
      extractTajweedReport(res)?.let {
        applyTajweedReport(it, me?.username ?: store.username ?: "")
      }
      res.optJSONObject("broadcasts")?.let { inbox ->
        applyBroadcastItems(inbox.items("broadcasts", "announcements"))
      }
      retryPendingEncouragementCompletions()
      if (me?.canAdmin == true) {
        adminPendingWithdrawals = res.optInt("admin_pending_withdrawals",
          adminPendingWithdrawals)
        adminPendingDonations = res.optInt("admin_pending_donations",
          adminPendingDonations)
        val donationRows = res.optJSONArray("admin_donation_notifications")
          ?: res.optJSONArray("admin_person_donations")
        if (donationRows != null && me?.hasPerm("donations") == true) {
          applyAdminDonationRows(
            List(donationRows.length()) {
              donationRows.optJSONObject(it) ?: JSONObject()
            },
            notifyNew = true,
          )
        }
      }
    } catch (e: ApiException) {
      if (!handleBannedException(e) && (e.code == 401 ||
            (e.code == 409 && e.sessionResetRequired))) confirm401ThenLogout()
    } catch (e: Exception) {
      // فشل عابر: الكاش يفضل زي ما هو والدورة الجاية تحاول
    } finally {
      polling = false
    }
  }
}
