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
  var mushafDark: Boolean
    get() = safeBoolean("mushaf_dark", false)
    set(v) { prefs.edit().putBoolean("mushaf_dark", v).commit() }

  // تذكير الورد الاختياري: مفعّل افتراضيًا كل ساعة (أحمد 1.0.22)
  var reminderEnabled: Boolean
    get() = safeBoolean("reminder_enabled", true)
    set(v) { prefs.edit().putBoolean("reminder_enabled", v).commit() }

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

  fun seenBroadcastIds(): MutableSet<String> =
    safeStringSet("seen_broadcasts")

  fun markBroadcastSeen(id: String) {
    val s = seenBroadcastIds(); s.add(id)
    prefs.edit().putStringSet("seen_broadcasts", s).apply()
  }

  fun readBroadcastIds(): MutableSet<String> =
    safeStringSet("read_broadcasts")

  fun markBroadcastRead(id: String) {
    val s = readBroadcastIds(); s.add(id)
    prefs.edit().putStringSet("read_broadcasts", s).apply()
  }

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

  fun clearSession() {
    val e = prefs.edit().remove("token").remove("username").remove("me_json")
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
