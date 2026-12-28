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
  // ملف صغير منفصل لموضع الكلمة (1.0.61): كتابته مع كل كلمة ما
  // تعيدش كتابة ملف الكاش الكبير كله على ذاكرة بطيئة، وضمانة
  // نفس الكلمة بعد قتل التطبيق زي ما هي بـcommit فوري
  private val wordPrefs: SharedPreferences =
    context.getSharedPreferences("iqra_word", Context.MODE_PRIVATE)

  // كتابة موضع الكلمة خلفية مجمعة (1.0.72): آخر قيمة بس تتكتب
  // على خيط واحد بعد هدوء قصير، فلا commit على الخيط الرئيسي مع
  // كل كلمة. الهوية المحفوظة تمنع كتابة حساب قديم بعد حذف/دخول
  // حساب جديد، وflush عند الخروج يثبّت آخر كلمة فورًا.
  private data class PendingWord(
    val username: String, val surah: Int, val ayah: Int,
    val khatma: Int, val word: Int, val identityId: Long,
  )
  private val wordLock = Any()
  private var pendingWord: PendingWord? = null
  private var wordFlushScheduled = false
  private val wordExecutor =
    java.util.concurrent.Executors.newSingleThreadExecutor { r ->
      Thread(r, "iqra-word-store").apply { isDaemon = true }
    }

  private fun currentIdentityId(): Long = runCatching {
    prefs.getLong("account_identity_id", 0L)
  }.getOrDefault(0L)

  private fun writeWordNow(w: PendingWord) {
    if (w.identityId != 0L && w.identityId != currentIdentityId()) return
    if (safeString("account_identity_user")?.let { it != w.username } == true) return
    if (wordPrefs.getString("word_user", null) == w.username &&
      wordPrefs.getInt("word_surah", 0) == w.surah &&
      wordPrefs.getInt("word_ayah", 0) == w.ayah &&
      wordPrefs.getInt("word_khatma", 1) == w.khatma &&
      wordPrefs.getInt("word_index", -1) == w.word) return
    wordPrefs.edit().putString("word_user", w.username)
      .putInt("word_surah", w.surah).putInt("word_ayah", w.ayah)
      .putInt("word_khatma", w.khatma).putInt("word_index", w.word)
      .commit()
  }

  /** تثبيت آخر موضع كلمة معلّق فورًا (خروج/إيقاف جلسة). */
  fun flushWordProgress() {
    val w = synchronized(wordLock) {
      val p = pendingWord; pendingWord = null; p
    } ?: return
    // الخروج ما يستناش الخيط الخلفي: كتابة واحدة أخيرة بس
    writeWordNow(w)
  }

  private fun cancelPendingWord() {
    synchronized(wordLock) { pendingWord = null }
  }

  // كتابة عند التغيير بس وبـapply (1.0.61): الاستطلاع كل 4 ثواني
  // كان بيكتب نفس الإعدادات بـcommit متزامن فينتش الواجهة.
  // commit يفضل بس للتوكن والجواهر والموضع والإتمامات المعلقة.
  private fun putStringIfChanged(key: String, v: String?, commit: Boolean = false) {
    if (safeString(key) == v) return
    val e = prefs.edit().putString(key, v)
    if (commit) e.commit() else e.apply()
  }
  private fun putBooleanIfChanged(key: String, v: Boolean, commit: Boolean = false) {
    if (prefs.contains(key) && safeBoolean(key, !v) == v) return
    val e = prefs.edit().putBoolean(key, v)
    if (commit) e.commit() else e.apply()
  }
  private fun putIntIfChanged(key: String, v: Int, commit: Boolean = false) {
    if (prefs.contains(key) && safeInt(key, v + 1) == v) return
    val e = prefs.edit().putInt(key, v)
    if (commit) e.commit() else e.apply()
  }
  private fun putLongIfChanged(key: String, v: Long, commit: Boolean = false) {
    if (prefs.contains(key) &&
      runCatching { prefs.getLong(key, v + 1) }.getOrDefault(v + 1) == v) return
    val e = prefs.edit().putLong(key, v)
    if (commit) e.commit() else e.apply()
  }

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
  /**
   * مفاتيح cache_ دي مش كاش عرض: دي بيانات مستخدم (مهام، تفاح
   * حفظ، متابعة، دعم، مصاريف أدمن، ورد، تحكمات محفوظة) ومسحها
   * عند التحديث أو الخروج يضيّع شغل الناس أو يفتح استلام/دعم
   * مكرر. كاش العرض بس هو اللي يتمسح.
   */
  private fun isUserDataCacheKey(key: String): Boolean {
    if (!key.startsWith("cache_")) return false
    val suffix = key.removePrefix("cache_")
    return suffix.startsWith("daily_tasks_state_") ||
      suffix.startsWith("memorization_tasks_state_") ||
      suffix.startsWith("admin_manual_expenses_") ||
      suffix.startsWith("wirdi_state_") ||
      suffix in setOf(
        "memorization_apple_events", "followed_users",
        "leaderboard_support_given", "leaderboard_support_counts",
        "wirdi_location", "memorization_log_users",
        "daily_tasks_config", "memorization_tasks_config",
        "memorization_config", "donation_config", "wirdi_config",
        "leaderboard_reward_config",
        "memorization_leaderboard_config",
      )
  }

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
        .filter {
        it.startsWith("cache_") && !isUserDataCacheKey(it)
      }.forEach { e.remove(it) }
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
    set(v) { putStringIfChanged("token", v, commit = true) }

  var username: String?
    get() = safeString("username")
    set(v) { putStringIfChanged("username", v) }

  var onboardingSeen: Boolean
    get() = safeBoolean("onboarding_seen", false)
    set(v) { putBooleanIfChanged("onboarding_seen", v) }

  // إعداد محرك التلاوة اللي اشتغل فعلًا على الجهاز ده (1.0.64):
  // بتاعة الجهاز مش الحساب، فما تتمسحش مع الخروج ولا التحديث،
  // وcommit فوري عشان تعيش لو العملية اتقتلت في نص التجربة.
  var tilawaConfigFingerprint: String?
    get() = safeString("tilawa_config_fp")
    set(v) { putStringIfChanged("tilawa_config_fp", v, commit = true) }
  var tilawaConfigWorking: String?
    get() = safeString("tilawa_config_working")
    set(v) { putStringIfChanged("tilawa_config_working", v, commit = true) }
  var tilawaConfigAttempt: String?
    get() = safeString("tilawa_config_attempt")
    set(v) { putStringIfChanged("tilawa_config_attempt", v, commit = true) }
  var tilawaConfigFailed: String?
    get() = safeString("tilawa_config_failed")
    set(v) { putStringIfChanged("tilawa_config_failed", v, commit = true) }

  // اختيار نموذج Tilawa على الجهاز ده بس: محركين بس في الإعدادات
  // (طلب أحمد تجريبي 1.0.73): lite الافتراضي المضمون جوه التطبيق،
  // وfull اختياري 65 ميجا بعد تنزيله. أي اختيار قديم غيرهم يرجع lite.
  // ده اختيار جهاز مش حساب، فما يتمسحش مع الخروج أو تبديل الحساب.
  var tilawaModelChoice: String
    get() = safeString("tilawa_model_choice")
      ?.takeIf { it == "lite" || it == "full" } ?: "lite"
    set(v) {
      putStringIfChanged(
        "tilawa_model_choice",
        v.takeIf { it == "lite" || it == "full" || it == "asr" } ?: "lite",
        commit = true,
      )
    }

  // محركات القراءة المرقمة (أحمد): 1 الافتراضي بالمساعدين مع
  // بعض، 2 الكامل لوحده، 3 الأثقل لوحده، 4 محرك 1 + مساعد
  // Gemini الاختياري بمفتاح المستخدم (ما يشتغلش من غير مفتاح
  // محفوظ على الجهاز). اختيار جهاز مش حساب، والافتراضي 1.
  var readingEngineChoice: Int
    get() = safeString("reading_engine_choice")?.toIntOrNull()
      ?.takeIf { it in 1..4 }
      ?: if (tilawaModelChoice == "full") 2 else 1
    set(v) {
      putStringIfChanged(
        "reading_engine_choice",
        v.takeIf { it in 1..4 }?.toString() ?: "1",
        commit = true,
      )
    }

  // آخر مستوى محرك ماتت العملية وهي بتجهزه/تبدأ جلسته، عشان
  // الإقلاع اللي بعده ينزل مستوى بدل ما يعيد نفس الإعداد القاتل.
  var tilawaFailedTier: String?
    get() = safeString("tilawa_failed_tier")
    set(v) { putStringIfChanged("tilawa_failed_tier", v, commit = true) }

  // تقرير التجويد المحلي مربوط بالحساب، فتبديل حساب على نفس
  // الجهاز ما يورثش تقرير مستخدم تاني. الخادم هو المرجع بعد
  // المزامنة، وده عرض فوري قبل ما الرد يوصل.
  fun tajweedReport(username: String): JSONObject? {
    if (username.isBlank()) return null
    return safeString("tajweed_report_$username")?.let {
      runCatching { JSONObject(it) }.getOrNull()
    }
  }

  fun saveTajweedReport(username: String, report: JSONObject?) {
    if (username.isBlank()) return
    putStringIfChanged("tajweed_report_$username", report?.toString(), commit = true)
  }

  var theme: String
    get() = safeString("theme")?.takeIf { it == "dark" || it == "light" } ?: "dark"
    set(v) { putStringIfChanged("theme", v) }

  var shape: String
    get() = safeString("shape")?.takeIf { it.isNotBlank() } ?: "emerald"
    set(v) { putStringIfChanged("shape", v) }

  // داكن المصحف فقط، منفصل عن داكن التطبيق، افتراضيه متعطل
  var language: String
    get() = safeString("language")?.takeIf { it == "en" } ?: "ar"
    set(v) { putStringIfChanged("language", v) }

  var font: String
    get() = safeString("font")?.takeIf { it.isNotBlank() } ?: "naskh_medium"
    set(v) { putStringIfChanged("font", v) }

  var mushafDark: Boolean
    get() = safeBoolean("mushaf_dark", false)
    set(v) { putBooleanIfChanged("mushaf_dark", v) }

  // زوم المصحف بالمئة (أحمد 1.0.53): الافتراضي 100 زي ما هو بالظبط،
  // ويتحفظ ثابتًا على طول فما يقعدش يقرب ويبعد كل دخول
  var mushafZoom: Int
    get() = safeInt("mushaf_zoom", 100).coerceIn(100, 250)
    set(v) { putIntIfChanged("mushaf_zoom", v.coerceIn(100, 250)) }

  // تذكير الورد الاختياري: مفعّل افتراضيًا كل ساعة (أحمد 1.0.22)
  var reminderEnabled: Boolean
    get() = safeBoolean("reminder_enabled", true)
    set(v) { putBooleanIfChanged("reminder_enabled", v) }

  // مهمة مجدولة من الأدمن: تذكير يومي عشوائي جوه مدى ساعات
  var scheduledReminderEnabled: Boolean
    get() = safeBoolean("sched_reminder_enabled", false)
    set(v) { putBooleanIfChanged("sched_reminder_enabled", v) }
  var scheduledReminderTitle: String
    get() = safeString("sched_reminder_title") ?: "قيام الليل"
    set(v) { putStringIfChanged("sched_reminder_title", v) }
  var scheduledReminderBody: String
    get() = safeString("sched_reminder_body") ?: ""
    set(v) { putStringIfChanged("sched_reminder_body", v) }
  var scheduledReminderStartHour: Int
    get() = safeInt("sched_reminder_start", 1).coerceIn(0, 23)
    set(v) { putIntIfChanged("sched_reminder_start", v.coerceIn(0, 23)) }
  var scheduledReminderEndHour: Int
    get() = safeInt("sched_reminder_end", 5).coerceIn(0, 23)
    set(v) { putIntIfChanged("sched_reminder_end", v.coerceIn(0, 23)) }
  var scheduledReminderNextMs: Long
    get() = runCatching { prefs.getLong("sched_reminder_next", 0L) }.getOrDefault(0L)
    set(v) { putLongIfChanged("sched_reminder_next", v) }

  // مهام مجدولة متعددة (أحمد 1.0.48): قائمة JSON من الخادم،
  // وموعد كل مهمة الجاي محفوظ بمعرفها فما يتغيرش مع كل فتح
  var scheduledTasksJson: String
    get() = safeString("sched_tasks_json") ?: ""
    set(v) { putStringIfChanged("sched_tasks_json", v) }
  var scheduledTaskNextJson: String
    get() = safeString("sched_task_next_json") ?: "{}"
    set(v) { putStringIfChanged("sched_task_next_json", v) }

  var reminderIntervalHours: Int
    get() = safeInt("reminder_interval_hours", 1).coerceIn(1, 24)
    set(v) { putIntIfChanged("reminder_interval_hours", v.coerceIn(1, 24)) }

  // إشعارات عبارات التدبر: تحكم الأدمن، افتراضيًا شغالة كل 6 ساعات.
  // القيم تتزامن من إعدادات الخادم وتتحفظ محليًا عشان المنبه يشتغل
  // والتطبيق مقفول ومن غير نت.
  var bootPhraseNotificationsEnabled: Boolean
    get() = safeBoolean("boot_phrase_notifications_enabled", true)
    set(v) { putBooleanIfChanged("boot_phrase_notifications_enabled", v) }
  var bootPhraseNotificationIntervalHours: Double
    get() = runCatching {
      prefs.getFloat("boot_phrase_notification_interval_hours", 6f).toDouble()
    }.getOrDefault(6.0).takeIf { it.isFinite() }?.coerceIn(1.0, 720.0) ?: 6.0
    set(v) {
      val safe = v.takeIf { it.isFinite() }?.coerceIn(1.0, 720.0) ?: 6.0
      runCatching {
        if (prefs.getFloat("boot_phrase_notification_interval_hours", 6f) != safe.toFloat()) {
          prefs.edit()
            .putFloat("boot_phrase_notification_interval_hours", safe.toFloat())
            .apply()
        }
      }
    }
  var bootPhraseNotificationNextMs: Long
    get() = runCatching {
      prefs.getLong("boot_phrase_notification_next_ms", 0L)
    }.getOrDefault(0L)
    set(v) { putLongIfChanged("boot_phrase_notification_next_ms", v) }
  var lastBootPhraseNotification: String
    get() = safeString("last_boot_phrase_notification") ?: ""
    set(v) { putStringIfChanged("last_boot_phrase_notification", v) }

  // وقت التسجيل لمرساة التذكير الثابت كل 24 ساعة
  var registeredAtMs: Long
    get() = runCatching { prefs.getLong("registered_at_ms", 0L) }.getOrDefault(0L)
    set(v) { putLongIfChanged("registered_at_ms", v) }

  // قرأ أوفلاين وموضعه المحلي أبعد من الخادم: عند رجوع النت
  // يتزامن الموضع للأمام فقط بلا جواهر عن اللي اتقرا أوفلاين
  var offlinePositionPending: Boolean
    get() = safeBoolean("offline_position_pending", false)
    set(v) { putBooleanIfChanged("offline_position_pending", v, commit = true) }

  var reciter: String
    get() = safeString("reciter")?.takeIf { it.isNotBlank() } ?: "Alafasy_64kbps"
    set(v) { putStringIfChanged("reciter", v) }

  var cachedMe: JSONObject?
    get() = safeString("me_json")?.let {
      runCatching { JSONObject(it) }.getOrElse {
        runCatching { prefs.edit().remove("me_json").commit() }; null
      }
    }
    // commit فوري لا apply: عدد الجواهر المعروض عند إعادة الفتح لازم يكون
    // آخر عدد وصل له المستخدم، حتى لو التطبيق اتقتل بعد الكسب بلحظة.
    set(v) { putStringIfChanged("me_json", v?.toString(), commit = true) }

  var cachedConfig: JSONObject?
    get() = safeString("config_json")?.let {
      runCatching { JSONObject(it) }.getOrElse {
        runCatching { prefs.edit().remove("config_json").commit() }; null
      }
    }
    set(v) { putStringIfChanged("config_json", v?.toString()) }

  var cachedBroadcasts: JSONArray?
    get() = safeString("broadcasts_json")?.let {
      runCatching { JSONArray(it) }.getOrElse {
        runCatching { prefs.edit().remove("broadcasts_json").commit() }; null
      }
    }
    set(v) { putStringIfChanged("broadcasts_json", v?.toString()) }

  // كاش شاشات عام (ترتيب/أدمن/إثباتات...): آخر نسخة محفوظة تتعرض
  // فورًا عند فتح الشاشة، والتحديث بيحصل في الخلفية بهدوء.
  fun cachedJson(key: String): JSONObject? =
    safeString("cache_$key")?.let {
      runCatching { JSONObject(it) }.getOrElse {
        runCatching { prefs.edit().remove("cache_$key").commit() }; null
      }
    }

  fun putCachedJson(key: String, value: JSONObject?) {
    putStringIfChanged("cache_$key", value?.toString())
  }

  fun cachedArray(key: String): JSONArray? =
    safeString("cache_$key")?.let {
      runCatching { JSONArray(it) }.getOrElse {
        runCatching { prefs.edit().remove("cache_$key").commit() }; null
      }
    }

  fun putCachedArray(key: String, value: JSONArray?) {
    putStringIfChanged("cache_$key", value?.toString())
  }

  // seen/read مربوطين بالحساب (أحمد 1.0.49): تبديل حساب على نفس
  // الجهاز كان بيورّث seen الأول فإشعارات التاني تتبتلع صامتًا.
  private fun acctKey(base: String): String =
    base + "_" + (username ?: "guest")

  fun seenBroadcastIds(): MutableSet<String> =
    safeStringSet(acctKey("seen_broadcasts"))

  fun markBroadcastSeen(id: String) {
    if (id.isBlank()) return
    val s = seenBroadcastIds()
    if (!s.add(id)) return
    prefs.edit().putStringSet(acctKey("seen_broadcasts"), s).apply()
  }

  fun readBroadcastIds(): MutableSet<String> =
    safeStringSet(acctKey("read_broadcasts"))

  fun markBroadcastRead(id: String) {
    if (id.isBlank()) return
    val s = readBroadcastIds()
    if (!s.add(id)) return
    prefs.edit().putStringSet(acctKey("read_broadcasts"), s).apply()
  }

  // حذف الإشعار من عند المستخدم بس (أحمد 1.0.53): محليًا فورًا
  // عشان ما يرجعش يظهر لو الاستطلاع سبق رد الخادم، والخادم بيخفيه
  // عنده هو بس كمان فما يرجعش بعد خروج ودخول
  fun deletedBroadcastIds(): MutableSet<String> =
    safeStringSet(acctKey("deleted_broadcasts"))

  fun markBroadcastDeleted(id: String) {
    if (id.isBlank()) return
    val s = deletedBroadcastIds()
    if (!s.add(id)) return
    prefs.edit().putStringSet(acctKey("deleted_broadcasts"), s).apply()
  }

  /** أول تجهيز صامت للإذاعات العامة القديمة، مرة لكل حساب */
  var broadcastsPrimed: Boolean
    get() = safeBoolean(acctKey("broadcasts_primed"), false)
    set(v) { putBooleanIfChanged(acctKey("broadcasts_primed"), v) }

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

  /** حذف إتمامات موضع بعينه لصاحب بعينه: ترميم إتمام مفتاحه
   *  القديم ناقص/قصير ما ينفعش يتمسك بيه، فيتشال بموضعه
   *  ويتضاف مرممًا بمفتاح صالح بدل ما يفضل عالقًا للأبد. */
  fun removePendingPosition(
    owner: String,
    surah: Int,
    ayah: Int,
    khatma: Int,
  ) {
    synchronized(pendingLock) {
      val raw = safeString("pending_completions") ?: return
      val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return
      val list = MutableList(arr.length()) {
        arr.optJSONObject(it) ?: JSONObject()
      }.filterNot {
        val itemOwner = it.optString("username")
        (itemOwner.isBlank() ||
          itemOwner.equals(owner, ignoreCase = true)) &&
          it.optInt("surah") == surah && it.optInt("ayah") == ayah &&
          it.optInt("khatma", 1) == khatma
      }
      savePendingLocked(list)
    }
  }

  /**
   * تحديث إتمام معلّق واحد في مكانه (ترميم صيغة قديمة أو nonce
   * جديد) من غير كتابة الطابور كله من نسخة قديمة تمسح إتمامًا
   * دخل أثناء المزامنة. التعديل اللي ما اتحفظش كان يخلي كل
   * محاولة تبدأ بنفس الـnonce البايظ وتترفض من الأول.
   */
  fun updatePending(item: JSONObject) {
    val key = item.optString("idempotency_key")
    if (key.isBlank()) return
    synchronized(pendingLock) {
      val raw = safeString("pending_completions") ?: return
      val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return
      val list = MutableList(arr.length()) {
        arr.optJSONObject(it) ?: JSONObject()
      }
      val index = list.indexOfFirst {
        it.optString("idempotency_key") == key
      }
      if (index < 0) return
      list[index] = JSONObject(item.toString())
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
    val w = PendingWord(
      username, surah, ayah, khatma, word.coerceAtLeast(0),
      currentIdentityId(),
    )
    val schedule = synchronized(wordLock) {
      if (pendingWord == w) return
      pendingWord = w
      if (wordFlushScheduled) false else {
        wordFlushScheduled = true; true
      }
    }
    if (schedule) {
      wordExecutor.execute {
        runCatching { Thread.sleep(600L) }
        val latest = synchronized(wordLock) {
          wordFlushScheduled = false
          val p = pendingWord; pendingWord = null; p
        }
        if (latest != null) writeWordNow(latest)
      }
    }
  }
  fun loadWordProgress(username: String, surah: Int, ayah: Int, khatma: Int): Int {
    synchronized(wordLock) { pendingWord }?.let { p ->
      if (p.username == username && p.surah == surah &&
        p.ayah == ayah && p.khatma == khatma &&
        (p.identityId == 0L || p.identityId == currentIdentityId())
      ) return p.word
    }
    // ترحيل مرة واحدة من مفاتيح iqra_store القديمة ثم حذفها،
    // فمسح الحساب ما يرجّعش موضع قديم من fallback (1.0.72)
    if (!wordPrefs.contains("word_user") &&
      prefs.getString("word_user", null) == username
    ) {
      wordPrefs.edit()
        .putString("word_user", username)
        .putInt("word_surah", prefs.getInt("word_surah", 0))
        .putInt("word_ayah", prefs.getInt("word_ayah", 0))
        .putInt("word_khatma", prefs.getInt("word_khatma", 1))
        .putInt("word_index", prefs.getInt("word_index", 0))
        .commit()
    }
    if (prefs.contains("word_user")) {
      prefs.edit().remove("word_user").remove("word_surah")
        .remove("word_ayah").remove("word_khatma")
        .remove("word_index").apply()
    }
    if (wordPrefs.getString("word_user", null) != username) return 0
    if (wordPrefs.getInt("word_surah", 0) != surah ||
      wordPrefs.getInt("word_ayah", 0) != ayah ||
      wordPrefs.getInt("word_khatma", 1) != khatma) return 0
    return wordPrefs.getInt("word_index", 0).coerceAtLeast(0)
  }

  /**
   * هوية الحساب المحلية برقم ID اللي ما بيتعادش (1.0.70): لو نفس
   * البريد اتحذف واتسجل من جديد، أو دخل حساب مختلف على نفس
   * الجهاز، بيانات الحساب القديم المحلية تتمسح قبل أي مزامنة،
   * فلا تقدم ولا جواهر معلقة ولا تجويد ولا إشعارات تتورث.
   * يرجع بريد الحساب القديم لو حصل مسح، وnull لو نفس الحساب.
   */
  fun bindAccountIdentity(
    username: String, userId: Long, createdAtMs: Long,
  ): String? {
    if (username.isBlank() || userId <= 0) return null
    val storedUser = safeString("account_identity_user")
    val storedId = runCatching {
      prefs.getLong("account_identity_id", 0L)
    }.getOrDefault(0L)
    val mismatch = storedUser != null &&
      (storedUser != username || storedId != userId)
    // ترقية من نسخة قبل الهوية: وقت تسجيل محفوظ مختلف يعني
    // الحساب اتحذف واتعمل من جديد قبل ما الهوية تتسجل.
    val migrationMismatch = storedUser == null &&
      registeredAtMs > 0 && createdAtMs > 0 &&
      kotlin.math.abs(registeredAtMs - createdAtMs) > 1000
    var cleared: String? = null
    if (mismatch || migrationMismatch) {
      cleared = storedUser ?: username
      clearAccountLocalData(cleared, username)
    }
    prefs.edit()
      .putString("account_identity_user", username)
      .putLong("account_identity_id", userId)
      .commit()
    return cleared
  }

  /**
   * تبديل حساب عائلي بنفس الجيميل (1.0.74): الهوية تتنقل
   * للحساب الجديد من غير مسح بيانات أي حساب، عشان الرجوع
   * للحساب اللي قبله يلاقي سجل حفظه وتجويده ومهامه وموضع
   * كلمته زي ما سابهم. bindAccountIdentity العادية بتمسح عند
   * اختلاف الحساب، وهي صح لدخول جيميل مختلف أو حذف وإعادة
   * تسجيل، بس غلط هنا لأن العيلة كلها على نفس الجهاز وبيبدّلوا
   * رايح جاي. اللي يتمسح بس كاش العرض العام بتاع الحساب اللي
   * ماشي (ترتيب/إثباتات/سحوبات/إذاعة) عشان ما يظهرش للحساب
   * الجديد ولا يرجع من القرص بعد إعادة فتح.
   */
  fun bindFamilyIdentity(username: String, userId: Long) {
    if (username.isBlank()) return
    val e = prefs.edit()
      .remove("broadcasts_json")
      .remove("offline_position_pending")
      .remove("registered_at_ms")
    runCatching { prefs.all.keys }.getOrDefault(emptyMap<String, Any?>().keys)
      .filter { it.startsWith("cache_") && !isUserDataCacheKey(it) }
      .forEach { e.remove(it) }
    e.putString("account_identity_user", username)
    if (userId > 0) e.putLong("account_identity_id", userId)
    e.commit()
  }

  /** مسح بيانات حساب محلية فقط؛ إعدادات الجهاز والمصحف تفضل.
   *  طابور الإتمامات المعلّقة ما يتمسحش أبدًا هنا: كل إتمام
   *  مربوط بصاحبه، والمزامنة تبعت بتاع الحساب الحالي بس وتسيب
   *  بتاع غيره مكانه لحد ما يرجع، فحق حد ما يضيعش بتبديل حساب
   *  أو ترحيل هوية بعد تحديث. */
  fun clearAccountLocalData(vararg usernames: String) {
    val e = prefs.edit()
      .remove("progress_user").remove("progress_surah")
      .remove("progress_ayah").remove("progress_khatma")
      .remove("me_json").remove("broadcasts_json")
      .remove("offline_position_pending")
      .remove("registered_at_ms")
      .remove("word_user").remove("word_surah").remove("word_ayah")
      .remove("word_khatma").remove("word_index")
    val accountNames = usernames.filter { it.isNotBlank() }.toSet()
    runCatching { prefs.all.keys }.getOrDefault(emptyMap<String, Any?>().keys)
      .filter { key ->
        // كاش عام يتمسح، وحالة مهام/حفظ حساب قديم لا تورث أبدًا
        // لحساب تاني أو لنفس البريد برقم ID جديد بعد الحذف.
        key.startsWith("cache_") ||
          accountNames.any { user ->
            key == "memorization_logs_$user" ||
              key == "memorization_draft_$user" ||
              key == "memorization_preferences_$user" ||
              key.startsWith("memorization_encouragement_") &&
                key.endsWith("_$user") ||
              key == "tajweed_report_$user" ||
              key == "seen_broadcasts_$user" ||
              key == "read_broadcasts_$user" ||
              key == "deleted_broadcasts_$user" ||
              key == "broadcasts_primed_$user" ||
              key == "pending_idempotency_$user" ||
              key == "pending_gem_distribution_$user" ||
              key == "father_encouragement_history_$user"
          }
      }.forEach { e.remove(it) }
    cancelPendingWord()
    e.commit()
    wordPrefs.edit().clear().commit()
  }

  /** JSON مربوط بحساب بعينه، لا يورثه حساب تاني على نفس الجهاز. */
  fun accountJson(base: String, username: String): JSONObject? {
    if (username.isBlank()) return null
    return safeString("${base}_$username")?.let {
      runCatching { JSONObject(it) }.getOrNull()
    }
  }

  fun putAccountJson(base: String, username: String, value: JSONObject?) {
    if (username.isBlank()) return
    putStringIfChanged("${base}_$username", value?.toString(), commit = true)
  }

  /**
   * مفتاح منع تكرار محفوظ على القرص قبل إرسال أي عملية فلوس
   * (تبرع/تشجيع/سحب/تعديل أدمن): لو التطبيق اتقتل أو النت قطع
   * بعد ما الخادم نفّذ وقبل ما الرد يوصل، إعادة نفس المحاولة
   * بنفس البيانات تستخدم نفس المفتاح فالخادم يرجع النتيجة
   * الأولى من غير خصم/صرف تاني. المفتاح مربوط بالحساب وببصمة
   * العملية وبياناتها، وبيتمسح بس بعد نجاح مؤكد، فعملية جديدة
   * بنفس البيانات بعد نجاح تاخد مفتاحًا جديدًا.
   */
  private val idempotencyLock = Any()

  private fun idempotencySlot(operation: String, signature: String): String =
    java.security.MessageDigest.getInstance("SHA-256")
      .digest("$operation|$signature".toByteArray(Charsets.UTF_8))
      .joinToString("") { "%02x".format(it) }

  fun pendingIdempotencyKey(
    username: String, operation: String, signature: String,
  ): String {
    val user = username.ifBlank { this.username.orEmpty() }
    if (user.isBlank()) return UUID.randomUUID().toString()
    val slot = idempotencySlot(operation, signature)
    synchronized(idempotencyLock) {
      val map = accountJson("pending_idempotency", user) ?: JSONObject()
      val existing = map.optJSONObject(slot)?.optString("key").orEmpty()
      if (existing.isNotBlank()) return existing
      val key = UUID.randomUUID().toString()
      map.put(slot, JSONObject()
        .put("key", key)
        .put("at", System.currentTimeMillis()))
      // سقف صغير: أقدم محاولات معلقة تتشال الأول
      while (map.length() > 50) {
        val oldest = map.keys().asSequence().minByOrNull {
          map.optJSONObject(it)?.optLong("at", 0L) ?: 0L
        } ?: break
        map.remove(oldest)
      }
      // commit فوري قبل أي طلب شبكة: المفتاح يعيش لو العملية ماتت
      prefs.edit()
        .putString("pending_idempotency_$user", map.toString())
        .commit()
      return key
    }
  }

  fun clearPendingIdempotencyKey(
    username: String, operation: String, signature: String,
  ) {
    val user = username.ifBlank { this.username.orEmpty() }
    if (user.isBlank()) return
    val slot = idempotencySlot(operation, signature)
    synchronized(idempotencyLock) {
      val map = accountJson("pending_idempotency", user) ?: return
      if (!map.has(slot)) return
      map.remove(slot)
      prefs.edit()
        .putString("pending_idempotency_$user", map.toString())
        .commit()
    }
  }

  fun clearSession() {
    val e = prefs.edit().remove("token").remove("username").remove("me_json")
      .remove("broadcasts_json")
      .remove("progress_user").remove("progress_surah")
      .remove("progress_ayah").remove("progress_khatma")
    // كاش الشاشات بتاع الحساب ده (ترتيب/أدمن/سحوبات) ما يفضلش لحساب تاني
    runCatching { prefs.all.keys }.getOrDefault(emptyMap<String, Any?>().keys)
      .filter {
        it.startsWith("cache_") && !isUserDataCacheKey(it)
      }.forEach { e.remove(it) }
    cancelPendingWord()
    e.commit()
    wordPrefs.edit().clear().commit()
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
