package com.iqra.app.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** كاش محلي: جلسة، إعدادات، بيانات مستخدم، إعدادات سيرفر، وطابور مزامنة أوفلاين */
class Store(context: Context) {
  private val appContext = context.applicationContext
  private val prefs: SharedPreferences =
    context.getSharedPreferences("iqra_store", Context.MODE_PRIVATE)

  init {
    // قلب الشاشة بالعرض اتشال نهائيًا (أحمد 1.0.59): نمسح اختياره
    // القديم بس، من غير لمس الحساب أو الكاش أو نموذج التلاوة
    if (prefs.contains("reading_landscape")) {
      prefs.edit().remove("reading_landscape").commit()
    }
  }

  /**
   * تحديث فوق النسخة القديمة (شكوى أحمد 1.0.21: ما بيلاقيش حاجة
   * اتغيرت ولازم يمسح التطبيق): عند تغيّر versionCode نمسح كاش
   * العرض القديم فقط (config فيه كلمات/عبارات النسخة اللي فاتت،
   * وكاش الشاشات والإذاعة) عشان جديد النسخة يبان فورًا، ونحافظ
   * على الحساب والجواهر (me_json) والإعدادات والموضع والأصوات
   * المحملة وصفحات المصحف ونموذج التلاوة كما هي.
   * يرجع true لو ده أول فتح بعد تحديث.
   */
  fun checkVersionUpgrade(): Boolean {
    val current = runCatching {
      @Suppress("DEPRECATION")
      appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        .versionCode
    }.getOrDefault(0)
    if (current <= 0) return false
    val last = safeInt("last_version_code", 0)
    if (last == current) return false
    val hadData = safeString("token") != null || safeString("me_json") != null
    if (hadData) {
      val e = prefs.edit()
        .remove("config_json").remove("broadcasts_json")
      runCatching { prefs.all.keys }.getOrDefault(emptySet())
        .filter { it.startsWith("cache_") }.forEach { e.remove(it) }
      e.putInt("last_version_code", current).commit()
      return true
    }
    prefs.edit().putInt("last_version_code", current).commit()
    return false
  }

  val appVersionName: String
    get() = runCatching {
      appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        .versionName ?: ""
    }.getOrDefault("")

  // قراءة متسامحة: قيمة قديمة/تالفة بنوع مختلف (من نسخة سابقة) لا
  // تنهار عند الإقلاع الثاني؛ تُحذف وتُبنى من جديد بقيمتها الافتراضية.
  private fun safeString(key: String): String? =
    runCatching { prefs.getString(key, null) }.getOrElse {
      runCatching { prefs.edit().remove(key).commit() }; null
    }

  private fun safeBoolean(key: String, default: Boolean): Boolean =
    runCatching { prefs.getBoolean(key, default) }.getOrElse {
      runCatching { prefs.edit().remove(key).commit() }; default
    }

  private fun safeInt(key: String, default: Int): Int =
    runCatching { prefs.getInt(key, default) }.getOrElse {
      runCatching {
        prefs.getLong(key, default.toLong())
          .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
      }.getOrElse {
        runCatching { prefs.edit().remove(key).commit() }; default
      }
    }

  private fun safeStringSet(key: String): MutableSet<String> =
    runCatching { prefs.getStringSet(key, emptySet())?.toMutableSet() }
      .getOrElse {
        runCatching { prefs.edit().remove(key).commit() }; mutableSetOf()
      } ?: mutableSetOf()

  // معرّف جهاز ثابت (حساب واحد لجهاز واحد، أحمد 1.0.25):
  // ANDROID_ID ثابت بعد مسح التطبيق وإعادة تثبيته بنفس التوقيع،
  // ومختلف في النسخ المكررة/المستخدمين المتعددين.
  val deviceId: String
    get() {
      val androidId = runCatching {
        android.provider.Settings.Secure.getString(
          appContext.contentResolver,
          android.provider.Settings.Secure.ANDROID_ID)
      }.getOrNull()?.takeIf { it.isNotBlank() && it != "9774d56d682e549c" }
      if (androidId != null) return "and-" + androidId
      return safeString("device_id")?.takeIf { it.isNotBlank() }
        ?: UUID.randomUUID().toString().also {
          prefs.edit().putString("device_id", it).commit()
        }
    }

  var token: String?
    get() = safeString("token")?.takeIf { it.isNotBlank() }
    // commit فوري: apply المؤجل كان يضيع لو التطبيق اتقتل بعد الدخول
    // مباشرة، فيرجع المستخدم لشاشة الدخول في المرة التانية.
    set(v) { prefs.edit().putString("token", v).commit() }

  var username: String?
    get() = safeString("username")
    set(v) { prefs.edit().putString("username", v).commit() }

  var onboardingSeen: Boolean
    get() = safeBoolean("onboarding_seen", false)
    set(v) { prefs.edit().putBoolean("onboarding_seen", v).commit() }

  var theme: String
    get() = safeString("theme")?.takeIf { it == "dark" || it == "light" } ?: "dark"
    set(v) { prefs.edit().putString("theme", v).commit() }

  var shape: String
    get() = safeString("shape")?.takeIf { it.isNotBlank() } ?: "emerald"
    set(v) { prefs.edit().putString("shape", v).commit() }

  // داكن المصحف فقط، منفصل عن داكن التطبيق، افتراضيه متعطل
  var language: String
    get() = safeString("language")?.takeIf { it == "en" } ?: "ar"
    set(v) { prefs.edit().putString("language", v).commit() }

  var font: String
    get() = safeString("font")?.takeIf { it.isNotBlank() } ?: "uthmanic"
    set(v) { prefs.edit().putString("font", v).commit() }

  var mushafDark: Boolean
    get() = safeBoolean("mushaf_dark", false)
    set(v) { prefs.edit().putBoolean("mushaf_dark", v).commit() }

  // زوم المصحف بالمئة (أحمد 1.0.53): الافتراضي 100 زي ما هو بالظبط،
  // ويتحفظ ثابتًا على طول فما يقعدش يقرب ويبعد كل دخول
  var mushafZoom: Int
    get() = safeInt("mushaf_zoom", 100).coerceIn(100, 250)
    set(v) { prefs.edit().putInt("mushaf_zoom", v.coerceIn(100, 250)).commit() }

  // تذكير الورد الاختياري: مفعّل افتراضيًا كل ساعة (أحمد 1.0.22)
  var reminderEnabled: Boolean
    get() = safeBoolean("reminder_enabled", true)
    set(v) { prefs.edit().putBoolean("reminder_enabled", v).commit() }

  // مهمة مجدولة من الأدمن: تذكير يومي عشوائي جوه مدى ساعات
  var scheduledReminderEnabled: Boolean
    get() = safeBoolean("sched_reminder_enabled", false)
    set(v) { prefs.edit().putBoolean("sched_reminder_enabled", v).commit() }
  var scheduledReminderTitle: String
    get() = safeString("sched_reminder_title") ?: "قيام الليل"
    set(v) { prefs.edit().putString("sched_reminder_title", v).commit() }
  var scheduledReminderBody: String
    get() = safeString("sched_reminder_body") ?: ""
    set(v) { prefs.edit().putString("sched_reminder_body", v).commit() }
  var scheduledReminderStartHour: Int
    get() = safeInt("sched_reminder_start", 1).coerceIn(0, 23)
    set(v) { prefs.edit().putInt("sched_reminder_start", v.coerceIn(0, 23)).commit() }
  var scheduledReminderEndHour: Int
    get() = safeInt("sched_reminder_end", 5).coerceIn(0, 23)
    set(v) { prefs.edit().putInt("sched_reminder_end", v.coerceIn(0, 23)).commit() }
  var scheduledReminderNextMs: Long
    get() = runCatching { prefs.getLong("sched_reminder_next", 0L) }.getOrDefault(0L)
    set(v) { prefs.edit().putLong("sched_reminder_next", v).commit() }

  // مهام مجدولة متعددة (أحمد 1.0.48): قائمة JSON من الخادم،
  // وموعد كل مهمة الجاي محفوظ بمعرفها فما يتغيرش مع كل فتح
  var scheduledTasksJson: String
    get() = safeString("sched_tasks_json") ?: ""
    set(v) { prefs.edit().putString("sched_tasks_json", v).commit() }
  var scheduledTaskNextJson: String
    get() = safeString("sched_task_next_json") ?: "{}"
    set(v) { prefs.edit().putString("sched_task_next_json", v).commit() }

  var reminderIntervalHours: Int
    get() = safeInt("reminder_interval_hours", 1).coerceIn(1, 24)
    set(v) { prefs.edit().putInt("reminder_interval_hours", v.coerceIn(1, 24)).commit() }

  // وقت التسجيل لمرساة التذكير الثابت كل 24 ساعة
  var registeredAtMs: Long
    get() = runCatching { prefs.getLong("registered_at_ms", 0L) }.getOrDefault(0L)
    set(v) { prefs.edit().putLong("registered_at_ms", v).commit() }

  // قرأ أوفلاين وموضعه المحلي أبعد من الخادم: عند رجوع النت
  // يتزامن الموضع للأمام فقط بلا جواهر عن اللي اتقرا أوفلاين
  var offlinePositionPending: Boolean
    get() = safeBoolean("offline_position_pending", false)
    set(v) { prefs.edit().putBoolean("offline_position_pending", v).commit() }

  var reciter: String
    get() = safeString("reciter")?.takeIf { it.isNotBlank() } ?: "Alafasy_64kbps"
    set(v) { prefs.edit().putString("reciter", v).commit() }

  var cachedMe: JSONObject?
    get() = safeString("me_json")?.let {
      runCatching { JSONObject(it) }.getOrElse {
        runCatching { prefs.edit().remove("me_json").commit() }; null
      }
    }
    // commit فوري لا apply: عدد الجواهر المعروض عند إعادة الفتح لازم يكون
    // آخر عدد وصل له المستخدم، حتى لو التطبيق اتقتل بعد الكسب بلحظة.
    set(v) { prefs.edit().putString("me_json", v?.toString()).commit() }

  var cachedConfig: JSONObject?
    get() = safeString("config_json")?.let {
      runCatching { JSONObject(it) }.getOrElse {
        runCatching { prefs.edit().remove("config_json").commit() }; null
      }
    }
    set(v) = prefs.edit().putString("config_json", v?.toString()).apply()

  var cachedBroadcasts: JSONArray?
    get() = safeString("broadcasts_json")?.let {
      runCatching { JSONArray(it) }.getOrElse {
        runCatching { prefs.edit().remove("broadcasts_json").commit() }; null
      }
    }
    set(v) = prefs.edit().putString("broadcasts_json", v?.toString()).apply()

  // كاش شاشات عام (ترتيب/أدمن/إثباتات...): آخر نسخة محفوظة تتعرض
  // فورًا عند فتح الشاشة، والتحديث بيحصل في الخلفية بهدوء.
  fun cachedJson(key: String): JSONObject? =
    safeString("cache_$key")?.let {
      runCatching { JSONObject(it) }.getOrElse {
        runCatching { prefs.edit().remove("cache_$key").commit() }; null
      }
    }

  fun putCachedJson(key: String, value: JSONObject?) {
    prefs.edit().putString("cache_$key", value?.toString()).apply()
  }

  fun cachedArray(key: String): JSONArray? =
    safeString("cache_$key")?.let {
      runCatching { JSONArray(it) }.getOrElse {
        runCatching { prefs.edit().remove("cache_$key").commit() }; null
      }
    }

  fun putCachedArray(key: String, value: JSONArray?) {
    prefs.edit().putString("cache_$key", value?.toString()).apply()
  }

  // seen/read مربوطين بالحساب (أحمد 1.0.49): تبديل حساب على نفس
  // الجهاز كان بيورّث seen الأول فإشعارات التاني تتبتلع صامتًا.
  private fun acctKey(base: String): String =
    base + "_" + (username ?: "guest")

  fun seenBroadcastIds(): MutableSet<String> =
    safeStringSet(acctKey("seen_broadcasts"))

  fun markBroadcastSeen(id: String) {
    if (id.isBlank()) return
    val s = seenBroadcastIds(); s.add(id)
    prefs.edit().putStringSet(acctKey("seen_broadcasts"), s).commit()
  }

  fun readBroadcastIds(): MutableSet<String> =
    safeStringSet(acctKey("read_broadcasts"))

  fun markBroadcastRead(id: String) {
    if (id.isBlank()) return
    val s = readBroadcastIds(); s.add(id)
    prefs.edit().putStringSet(acctKey("read_broadcasts"), s).commit()
  }

  // حذف الإشعار من عند المستخدم بس (أحمد 1.0.53): محليًا فورًا
  // عشان ما يرجعش يظهر لو الاستطلاع سبق رد الخادم، والخادم بيخفيه
  // عنده هو بس كمان فما يرجعش بعد خروج ودخول
  fun deletedBroadcastIds(): MutableSet<String> =
    safeStringSet(acctKey("deleted_broadcasts"))

  fun markBroadcastDeleted(id: String) {
    if (id.isBlank()) return
    val s = deletedBroadcastIds(); s.add(id)
    prefs.edit().putStringSet(acctKey("deleted_broadcasts"), s).commit()
  }

  /** أول تجهيز صامت للإذاعات العامة القديمة، مرة لكل حساب */
  var broadcastsPrimed: Boolean
    get() = safeBoolean(acctKey("broadcasts_primed"), false)
    set(v) { prefs.edit().putBoolean(acctKey("broadcasts_primed"), v).commit() }

  // قفل واحد لمخزن الإتمامات المعلقة: خيوط الإرسال والواجهة لا تتسابق
  private val pendingLock = Any()

  // طابور إتمام آيات اتعملت أوفلاين ومستنية مزامنة
  fun pendingCompletions(): MutableList<JSONObject> = synchronized(pendingLock) {
    val raw = safeString("pending_completions")
      ?: return@synchronized mutableListOf()
    val arr = runCatching { JSONArray(raw) }.getOrNull()
      ?: return@synchronized mutableListOf()
    MutableList(arr.length()) { arr.optJSONObject(it) ?: JSONObject() }
  }

  fun savePending(list: List<JSONObject>) {
    synchronized(pendingLock) { savePendingLocked(list) }
  }

  private fun savePendingLocked(list: List<JSONObject>) {
    val arr = JSONArray()
    list.forEach { arr.put(it) }
    // commit فوري: إتمام آية مكتوب قبل أي مراجعة/إرسال، فلا يضيع بقتل التطبيق
    prefs.edit().putString("pending_completions", arr.toString()).commit()
  }

  fun addPending(item: JSONObject) {
    synchronized(pendingLock) {
      val raw = safeString("pending_completions")
      val arr = raw?.let { runCatching { JSONArray(it) }.getOrNull() } ?: JSONArray()
      val list = MutableList(arr.length()) { arr.optJSONObject(it) ?: JSONObject() }
      list.add(item)
      savePendingLocked(list)
    }
  }

  fun removePending(idempotencyKey: String) {
    if (idempotencyKey.isBlank()) return
    synchronized(pendingLock) {
      val raw = safeString("pending_completions") ?: return
      val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return
      val list = MutableList(arr.length()) { arr.optJSONObject(it) ?: JSONObject() }
        .filter { it.optString("idempotency_key") != idempotencyKey }
      savePendingLocked(list)
    }
  }

  /** إعادة ضبط تقدم محلي لآية أُلغي إتمامها بخطأ مؤكد قبل الإرسال */
  fun forceProgress(username: String, surah: Int, ayah: Int, khatma: Int) {
    prefs.edit()
      .putString("progress_user", username)
      .putInt("progress_surah", surah)
      .putInt("progress_ayah", ayah)
      .putInt("progress_khatma", khatma)
      .commit()
  }

  /**
   * تقدم محلي أحادي الاتجاه: آخر موضع وصل له المستخدم فعلًا.
   * يُحفظ بـcommit فوري عند كل آية مكتملة، فإغلاق التطبيق أو قتله
   * لا يرجع بالمستخدم للبداية، والمزامنة لا ترجع بالموضع للخلف أبدًا.
   */
  fun saveProgress(username: String, surah: Int, ayah: Int, khatma: Int) {
    val cur = loadProgress(username)
    if (cur != null) {
      val (cs, ca, ck) = cur
      val ahead = khatma > ck ||
        (khatma == ck && (surah > cs || (surah == cs && ayah > ca)))
      if (!ahead) return
    }
    prefs.edit()
      .putString("progress_user", username)
      .putInt("progress_surah", surah)
      .putInt("progress_ayah", ayah)
      .putInt("progress_khatma", khatma)
      .commit()
  }

  fun loadProgress(username: String): Triple<Int, Int, Int>? {
    if (safeString("progress_user") != username) return null
    val s = safeInt("progress_surah", 0)
    val a = safeInt("progress_ayah", 0)
    val k = safeInt("progress_khatma", 1)
    return if (s in 1..114 && a in 1..AYAH_COUNTS[s - 1] && k >= 1) Triple(s, a, k) else null
  }

  /** موضع الكلمة داخل الآية (أحمد 1.0.30): يتحفظ فورًا على القرص
   *  فالخروج والدخول يكمل عند نفس الكلمة مش أول الآية. */
  fun saveWordProgress(username: String, surah: Int, ayah: Int, khatma: Int, word: Int) {
    if (username.isBlank()) return
    prefs.edit().putString("word_user", username)
      .putInt("word_surah", surah).putInt("word_ayah", ayah)
      .putInt("word_khatma", khatma).putInt("word_index", word.coerceAtLeast(0))
      .commit()
  }
  fun loadWordProgress(username: String, surah: Int, ayah: Int, khatma: Int): Int {
    if (safeString("word_user") != username) return 0
    if (safeInt("word_surah", 0) != surah || safeInt("word_ayah", 0) != ayah ||
      safeInt("word_khatma", 1) != khatma) return 0
    return safeInt("word_index", 0).coerceAtLeast(0)
  }

  fun clearSession() {
    val e = prefs.edit().remove("token").remove("username").remove("me_json")
      .remove("broadcasts_json")
      .remove("progress_user").remove("progress_surah")
      .remove("progress_ayah").remove("progress_khatma")
    // كاش الشاشات بتاع الحساب ده (ترتيب/أدمن/سحوبات) ما يفضلش لحساب تاني
    runCatching { prefs.all.keys }.getOrDefault(emptyMap<String, Any?>().keys)
      .filter { it.startsWith("cache_") }.forEach { e.remove(it) }
    e.commit()
  }
}

/** عدد آيات كل سورة (حفص) للتحقق من موضع محفوظ قبل وصوله للمحرك */
val AYAH_COUNTS = intArrayOf(
  7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,
  112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,75,85,54,53,89,
  59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,14,11,11,18,12,12,30,
  52,52,44,28,28,20,56,40,31,50,40,46,42,29,19,36,25,22,17,19,26,30,20,15,
  21,11,8,8,19,5,8,8,11,11,8,3,9,5,4,7,3,6,3,5,4,5,6,
)
