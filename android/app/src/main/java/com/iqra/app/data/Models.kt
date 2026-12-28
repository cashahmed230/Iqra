package com.iqra.app.data

import org.json.JSONObject
import java.text.DecimalFormat
import java.util.Locale

/** تبرع معلق من شخص: الجواهر لا تنزل إلا بعد قراءة الصفحات فعليًا. */
data class PendingDonation(
  val id: String = "",
  val donorName: String = "",
  val recipientName: String = "",
  val amountGems: Long = 0,
  val requiredPages: Int = 1,
  val completedPages: Double = 0.0,
  val durationDays: Int = 1,
  val createdAtMs: Long = 0,
  val expiresAtMs: Long = 0,
) {
  val remainingPages: Double
    get() = (requiredPages - completedPages).coerceAtLeast(0.0)
  val progress: Float
    get() = if (requiredPages <= 0) 1f else
      (completedPages / requiredPages).toFloat().coerceIn(0f, 1f)
}

data class Me(
  val username: String = "",
  val email: String = "",
  val userId: Long = 0,
  val displayName: String = "",
  val gems: Long = 0,
  val totalGems: Long = 0,
  // خبرة الليفل من القراءة فقط. null يعني خادم قديم ما بعتش
  // الحقل، وساعتها التطبيق يحافظ على خبرته المحلية ولا يزوّدها
  // من أي زيادة رصيد غير قراءة.
  val readingXpGems: Long? = null,
  val banned: Boolean = false,
  val banReason: String = "",
  val isAdmin: Boolean = false,
  val isModerator: Boolean = false,
  val permissions: List<String> = emptyList(),
  val surah: Int = 1,
  val ayah: Int = 1,
  val khatma: Int = 1,
  val theme: String? = null,
  val shape: String? = null,
  val reciter: String? = null,
  val mushafDark: Boolean? = null,
  val mushafZoom: Int? = null,
  val font: String? = null,
  val avatarUrl: String? = null,
  val serverLevel: Long? = null,
  val levelBonus: Long = 0,
  val withdrawMaxGems: Long? = null,
  val withdrawPending: Boolean = false,
  // إجماليات حسابي من الخادم: السحب الفعلي، وتبرع البرنامج فقط.
  // null = خادم قديم لسه ما بعتش الحقل، فما نعرضش صفر كاذب.
  val totalWithdrawnGems: Long? = null,
  val totalProgramDonationsGems: Long? = null,
  val pendingDonations: List<PendingDonation> = emptyList(),
  // تبرعاتي لشخص معين ولسه جاري تنفيذها، لمتابعة المتبرع.
  val outgoingDonations: List<PendingDonation> = emptyList(),
  // مهام اليوم من الخادم عند النشر؛ غيابها يعني تقدمًا محليًا مؤقتًا.
  val dailyTasks: DailyTaskState? = null,
  // مهام الحفظ والمراجعة من الخادم (memorization_tasks):
  // period_key واستلاماتها وصفحاتها، وبتتصفر مع «على الضبط».
  val memorizationTasks: MemorizationTaskState? = null,
  // مهام «شجّع ابنك وبنتك»: اللي جايالي أنفذها، واللي بعتها أتابعها.
  val incomingEncouragements: List<EncouragementTask> = emptyList(),
  val outgoingEncouragements: List<EncouragementTask> = emptyList(),
  // سجل الأب بس: مهام بعتها وخلصت أو لسه جارية، يرجع لها أي وقت.
  val encouragementHistory: List<EncouragementTask> = emptyList(),
) {
  // الليفل من الخادم (طبيعي + تعديل أدمن يدوي) ولو غاب نحسبه محليًا
  val canAdmin: Boolean get() = isAdmin || isModerator
  fun hasPerm(p: String) = isAdmin || p in permissions
  val effectiveReadingXpGems: Long get() = readingXpGems ?: totalGems
  val level: Long get() = serverLevel ?:
    maxOf(0, effectiveReadingXpGems / 10_000 + levelBonus)
  val levelProgress: Long get() = effectiveReadingXpGems % 10_000
}

fun parseMe(root: JSONObject): Me {
  val o = root.optJSONObject("user") ?: root.optJSONObject("me") ?: root
  val pos = o.optJSONObject("position") ?: JSONObject()
  val settings = o.optJSONObject("settings") ?: JSONObject()
  val gems = o.longOf("gems", "balance_gems", "balance")
  val total = o.longOf("total_gems", "totalGems", "lifetime_gems", default = gems)
  return Me(
    username = o.strOf("username"),
    email = o.strOf("email").ifBlank { o.strOf("username").takeIf { it.contains("@") } ?: "" },
    userId = o.longOf("user_id"),
    displayName = o.strOf("display_name", "name").ifBlank { o.strOf("username").substringBefore("@") },
    gems = gems,
    totalGems = maxOf(total, gems),
    readingXpGems = listOf("reading_xp_gems", "xp_gems", "reading_total_gems")
      .firstOrNull { o.has(it) && !o.isNull(it) }
      ?.let { o.optLong(it).coerceAtLeast(0) },
    banned = o.boolOf("banned", "is_banned") ||
      root.boolOf("banned", "is_banned"),
    banReason = o.strOf("ban_reason", "banReason", "reason")
      .ifBlank { root.strOf("ban_reason", "banReason", "reason") }
      .trim().take(500),
    isAdmin = o.boolOf("is_admin", "isAdmin", "admin"),
    isModerator = o.boolOf("is_moderator"),
    permissions = o.optJSONArray("permissions")?.let { a -> List(a.length()) { a.optString(it) } } ?: emptyList(),
    surah = pos.intOf("surah", default = o.intOf("surah", "current_surah", default = 1)).coerceIn(1, 114),
    ayah = pos.intOf("ayah", default = o.intOf("ayah", "current_ayah", default = 1))
      .coerceIn(1, AYAH_COUNTS[(pos.intOf("surah", default = o.intOf("surah", "current_surah", default = 1)).coerceIn(1, 114)) - 1]),
    khatma = pos.intOf("khatma", default = o.intOf("khatma", "khatmas", default = 1)).coerceAtLeast(1),
    theme = settings.strOf("theme").ifBlank { null },
    shape = settings.strOf("shape", "page_shape", "style").ifBlank { null },
    reciter = settings.strOf("reciter").ifBlank { null },
    mushafDark = if (settings.has("mushaf_dark")) settings.optBoolean("mushaf_dark", false) else null,
    mushafZoom = if (settings.has("mushaf_zoom")) settings.optInt("mushaf_zoom", 100).coerceIn(100, 250) else null,
    font = settings.strOf("font").ifBlank { null },
    avatarUrl = o.strOf("avatar_url", "avatarUrl").ifBlank { null },
    serverLevel = if (o.has("level") && !o.isNull("level")) o.optLong("level") else null,
    levelBonus = o.longOf("level_bonus"),
    withdrawMaxGems = if (o.has("withdraw_max_gems") && !o.isNull("withdraw_max_gems"))
      o.optLong("withdraw_max_gems") else null,
    withdrawPending = o.boolOf("withdraw_pending"),
    totalWithdrawnGems = listOf(
      "total_withdrawn_gems", "withdrawn_total_gems",
      "total_withdrawals_gems", "withdrawals_total_gems",
    ).firstOrNull { o.has(it) && !o.isNull(it) }
      ?.let { o.optLong(it).coerceAtLeast(0) },
    totalProgramDonationsGems = listOf(
      "total_program_donations_gems", "program_donations_total_gems",
      "my_program_donations_total_gems", "program_donation_total_gems",
    ).firstOrNull { o.has(it) && !o.isNull(it) }
      ?.let { o.optLong(it).coerceAtLeast(0) },
    pendingDonations = parsePendingDonations(o, root),
    outgoingDonations = parseOutgoingDonations(o, root),
    dailyTasks = DailyTaskState.fromJson(
      o.optJSONObject("daily_tasks") ?: root.optJSONObject("daily_tasks")
    ),
    memorizationTasks = MemorizationTaskState.fromJson(
      o.optJSONObject("memorization_tasks")
        ?: root.optJSONObject("memorization_tasks")
    ),
    incomingEncouragements = parseEncouragementList(
      o, root,
      listOf(
        "incoming_encouragements", "encouragement_tasks_received",
        "child_encouragement_tasks", "memorization_tasks_received",
        "received_encouragement_tasks",
      ),
    ),
    outgoingEncouragements = parseEncouragementList(
      o, root,
      listOf(
        "outgoing_encouragements", "encouragement_tasks_sent",
        "child_encouragement_tasks_sent", "memorization_tasks_sent",
        "sent_encouragement_tasks",
      ),
    ),
    encouragementHistory = parseEncouragementHistory(o, root),
  )
}

private fun parseEncouragementList(
  user: JSONObject,
  root: JSONObject,
  keys: List<String>,
): List<EncouragementTask> {
  val array = keys.firstNotNullOfOrNull { user.optJSONArray(it) }
    ?: keys.firstNotNullOfOrNull { root.optJSONArray(it) }
    ?: return emptyList()
  return EncouragementTask.listFromJson(array)
    .filter { it.isPending }
}

/** سجل الأب: كل الحالات، مش الجارية بس. */
private fun parseEncouragementHistory(
  user: JSONObject,
  root: JSONObject,
): List<EncouragementTask> {
  val keys = listOf(
    "outgoing_encouragement_history", "encouragement_history",
    "father_encouragement_history", "sent_encouragement_history",
  )
  val array = keys.firstNotNullOfOrNull { user.optJSONArray(it) }
    ?: keys.firstNotNullOfOrNull { root.optJSONArray(it) }
    ?: return emptyList()
  return EncouragementTask.listFromJson(array)
}

private fun parsePendingDonations(
  user: JSONObject,
  root: JSONObject,
): List<PendingDonation> = parseDonationList(
  user, root,
  listOf("pending_donations", "donation_challenges"),
)

private fun parseOutgoingDonations(
  user: JSONObject,
  root: JSONObject,
): List<PendingDonation> = parseDonationList(
  user, root,
  listOf(
    "outgoing_donations", "my_pending_donations",
    "sent_donations", "donations_in_progress",
    "active_sent_donations",
  ),
)

private fun parseDonationList(
  user: JSONObject,
  root: JSONObject,
  keys: List<String>,
): List<PendingDonation> {
  val arr = keys.firstNotNullOfOrNull { user.optJSONArray(it) }
    ?: keys.firstNotNullOfOrNull { root.optJSONArray(it) }
    ?: return emptyList()
  return List(arr.length()) { i ->
    val d = arr.optJSONObject(i) ?: JSONObject()
    val required = d.intOf(
      "required_pages", "pages_required", "target_pages", default = 1,
    ).coerceAtLeast(1)
    val completed = listOf(
      "completed_pages", "pages_completed", "progress_pages",
    ).firstOrNull { d.has(it) && !d.isNull(it) }
      ?.let { d.optDouble(it, 0.0) } ?: run {
        val remaining = listOf("remaining_pages", "pages_remaining")
          .firstOrNull { d.has(it) && !d.isNull(it) }
          ?.let { d.optDouble(it, required.toDouble()) }
        if (remaining == null) 0.0 else required - remaining
      }
    val durationDays = d.intOf(
      "duration_days", "days", "duration", default = 1,
    ).coerceAtLeast(1)
    val createdAtMs = parseServerMillis(
      d.strOf("created_at", "started_at", "date"),
    )
    val explicitExpiryMs = parseServerMillis(
      d.strOf("expires_at", "expiry_at", "deadline_at"),
    )
    val remainingSeconds = listOf(
      "remaining_seconds", "seconds_remaining", "expires_in_seconds",
    ).firstOrNull { d.has(it) && !d.isNull(it) }
      ?.let { d.optLong(it).coerceAtLeast(0) }
    val expiresAtMs = when {
      explicitExpiryMs > 0 -> explicitExpiryMs
      remainingSeconds != null ->
        System.currentTimeMillis() + remainingSeconds * 1000
      createdAtMs > 0 ->
        createdAtMs + durationDays.toLong() * 24 * 60 * 60 * 1000
      else -> 0L
    }
    PendingDonation(
      id = d.strOf("id", "_id", "donation_id"),
      donorName = d.strOf(
        "donor_name", "donor_display_name", "from_name",
      ).ifBlank { "أحد قرّاء إقرأ" },
      recipientName = d.strOf(
        "recipient_name", "recipient_display_name", "to_name",
        "display_name", "name",
      ).ifBlank { "المستلم" },
      amountGems = d.longOf("amount_gems", "gems", "amount").coerceAtLeast(0),
      requiredPages = required,
      completedPages = completed.takeIf { it.isFinite() }
        ?.coerceIn(0.0, required.toDouble()) ?: 0.0,
      durationDays = durationDays,
      createdAtMs = createdAtMs,
      expiresAtMs = expiresAtMs,
    )
  }.filter { it.amountGems > 0 }
    .filterIndexed { index, _ ->
      val d = arr.optJSONObject(index) ?: JSONObject()
      val status = d.strOf("status", "state").lowercase()
      status.isBlank() || status in setOf(
        "pending", "active", "in_progress", "running",
      )
    }
}

private val numberFormat = DecimalFormat("#,###", java.text.DecimalFormatSymbols(Locale.US))

/** 1,000 بصيغة واضحة */
fun fmt(n: Long): String = numberFormat.format(n)
fun fmt(n: Int): String = numberFormat.format(n.toLong())

/** الجواهر بالجنيه والقرش حسب سعر الخادم (gemsPerEgp من /api/config) */
fun egpText(gems: Long, gemsPerEgp: Long = 5_000): String {
  val piasters = if (gemsPerEgp > 0) gems * 100 / gemsPerEgp else 0L
  val pounds = piasters / 100
  val rest = piasters % 100
  return when {
    pounds > 0 && rest > 0 -> "${fmt(pounds)} جنيه و${fmt(rest)} قرش"
    pounds > 0 -> "${fmt(pounds)} جنيه"
    else -> "${fmt(rest)} قرش"
  }
}

fun egpShort(gems: Long, gemsPerEgp: Long = 5_000): String {
  val value = if (gemsPerEgp > 0) gems.toDouble() / gemsPerEgp else 0.0
  return if (value == value.toLong().toDouble()) "${fmt(value.toLong())} ج"
  else String.format(Locale.US, "%.2f ج", value)
}


/** تحليل وقت الخادم بكل صوره: بمنطقة زمنية، أو بلا منطقة (Mongo بيرجع
 *  naive UTC فـisoformat بلا Z، وده كان بيخلي «منذ كذا» فاضية خالص)،
 *  أو epoch بالثواني/الملي ثانية. */
fun parseServerMillis(raw: String): Long {
  val iso = raw.trim()
  if (iso.isBlank() || iso == "null") return 0L
  iso.toLongOrNull()?.let { return if (it < 100_000_000_000L) it * 1000 else it }
  // أندرويد 7/8 ما عندوش java.time من غير desugaring، فالتحليل
  // الأساسي SimpleDateFormat المتاح على كل النسخ المدعومة
  val normalized = iso.replace(' ', 'T')
  val patterns = listOf(
    "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
    "yyyy-MM-dd'T'HH:mm:ssXXX",
    "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
    "yyyy-MM-dd'T'HH:mm:ss'Z'",
    "yyyy-MM-dd'T'HH:mm:ss.SSS",
    "yyyy-MM-dd'T'HH:mm:ss",
  )
  for (pattern in patterns) {
    val parsed = runCatching {
      java.text.SimpleDateFormat(pattern, Locale.US).apply {
        isLenient = false
        if (!pattern.contains("XXX")) {
          timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
      }.parse(normalized)?.time
    }.getOrNull()
    if (parsed != null && parsed > 0L) return parsed
  }
  return 0L
}

/** وقت نسبي بالتوقيت الصح: منذ دقيقة/ساعة/يوم/شهر بدل التاريخ */
fun relativeTime(iso: String): String {
  if (iso.isBlank()) return ""
  val millis = parseServerMillis(iso)
  if (millis <= 0L) return "" // مفيش تاريخ مكتوب خالص (أحمد 1.0.22)
  val seconds = ((System.currentTimeMillis() - millis) / 1000)
    .coerceAtLeast(0)
  fun unit(n: Long, one: String, two: String, few: String, many: String): String =
    when {
      n <= 1L -> "منذ $one"
      n == 2L -> "منذ $two"
      n in 3..10 -> "منذ ${fmt(n)} $few"
      else -> "منذ ${fmt(n)} $many"
    }
  return when {
    seconds < 60 -> unit(seconds, "ثانية", "ثانيتين", "ثواني", "ثانية")
    seconds < 90 -> "منذ دقيقة"
    seconds < 3600 -> unit(seconds / 60, "دقيقة", "دقيقتين", "دقائق", "دقيقة")
    seconds < 5400 -> "منذ ساعة"
    seconds < 86400 -> unit(seconds / 3600, "ساعة", "ساعتين", "ساعات", "ساعة")
    seconds < 172800 -> "منذ يوم"
    seconds < 604800 -> unit(seconds / 86400, "يوم", "يومين", "أيام", "يوم")
    seconds < 1209600 -> "منذ أسبوع"
    seconds < 2592000 -> unit(seconds / 604800, "أسبوع", "أسبوعين", "أسابيع", "أسبوع")
    seconds < 5184000 -> "منذ شهر"
    seconds < 31536000 -> unit(seconds / 2592000, "شهر", "شهرين", "شهور", "شهر")
    else -> unit(seconds / 31536000, "سنة", "سنتين", "سنين", "سنة")
  }
}

/** المتبقي على انتهاء/حذف إذاعة: متبقي كذا، أو دائمة، أو انتهت */
fun remainingTime(iso: String): String {
  if (iso.isBlank() || iso == "null") return "دائمة"
  val millis = parseServerMillis(iso)
  if (millis <= 0L) return "دائمة"
  val seconds = (millis - System.currentTimeMillis()) / 1000
  if (seconds <= 0) return "انتهت وهتتحذف"
  fun unit(n: Long, one: String, two: String, few: String, many: String): String =
    when {
      n <= 1L -> "متبقي $one"
      n == 2L -> "متبقي $two"
      n in 3..10 -> "متبقي ${fmt(n)} $few"
      else -> "متبقي ${fmt(n)} $many"
    }
  return when {
    seconds < 60 -> unit(seconds, "ثانية", "ثانيتين", "ثواني", "ثانية")
    seconds < 90 -> "متبقي دقيقة"
    seconds < 3600 -> unit(seconds / 60, "دقيقة", "دقيقتين", "دقائق", "دقيقة")
    seconds < 5400 -> "متبقي ساعة"
    seconds < 86400 -> unit(seconds / 3600, "ساعة", "ساعتين", "ساعات", "ساعة")
    seconds < 172800 -> "متبقي يوم"
    seconds < 604800 -> unit(seconds / 86400, "يوم", "يومين", "أيام", "يوم")
    seconds < 1209600 -> "متبقي أسبوع"
    seconds < 2592000 -> unit(seconds / 604800, "أسبوع", "أسبوعين", "أسابيع", "أسبوع")
    seconds < 5184000 -> "متبقي شهر"
    else -> unit(seconds / 2592000, "شهر", "شهرين", "شهور", "شهر")
  }
}

/** ساعة دقيقة ثانية بتوقيت القاهرة للوج والتحليل (أحمد 1.0.49) */
fun exactClock(iso: String): String {
  val millis = parseServerMillis(iso)
  if (millis <= 0L) return ""
  val cal = java.util.Calendar.getInstance(
    java.util.TimeZone.getTimeZone("Africa/Cairo"),
  ).apply { timeInMillis = millis }
  val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
  val minute = cal.get(java.util.Calendar.MINUTE)
  val second = cal.get(java.util.Calendar.SECOND)
  val h12 = if (hour % 12 == 0) 12 else hour % 12
  val period = when {
    hour == 0 -> "بالليل"; hour < 12 -> "صباحًا"
    hour == 12 -> "الضهر"; else -> "مساءً"
  }
  return "%d:%02d:%02d %s".format(h12, minute, second, period)
}

/** مدة مفهومة: يوم وكام ساعة وكام دقيقة وكام ثانية، مش 1400 دقيقة */
fun humanDuration(totalSeconds: Long): String {
  var rest = totalSeconds.coerceAtLeast(0)
  val days = rest / 86400; rest %= 86400
  val hours = rest / 3600; rest %= 3600
  val minutes = rest / 60; val seconds = rest % 60
  fun unit(n: Long, one: String, two: String, few: String, many: String) =
    when {
      n == 1L -> one; n == 2L -> two
      n in 3..10 -> "${fmt(n)} $few"; else -> "${fmt(n)} $many"
    }
  val parts = mutableListOf<String>()
  if (days > 0) parts += unit(days, "يوم", "يومين", "أيام", "يوم")
  if (hours > 0) parts += unit(hours, "ساعة", "ساعتين", "ساعات", "ساعة")
  if (minutes > 0) parts += unit(minutes, "دقيقة", "دقيقتين", "دقائق", "دقيقة")
  if (seconds > 0 || parts.isEmpty())
    parts += unit(seconds, "ثانية", "ثانيتين", "ثواني", "ثانية")
  return parts.joinToString(" و")
}


/**
 * انتهاء الرسائل (طلب أحمد تجريبي 1.0.73):
 * - الإشعار المجدول يعيش ساعة واحدة بس.
 * - إشعار نتيجة التبرع عند المتبرع يعيش 24 ساعة بس.
 * - الرسالة الخاصة تعيش 24 ساعة افتراضيًا.
 * - الإذاعة العامة تمشي على expires_at اللي اختاره الأدمن.
 * لو الخادم بعت انتهاء أبعد من الحد، الحد الأقصر هو اللي يمشي،
 * فالرسالة تختفي من عند المستخدم حتى قبل تنظيف قاعدة البيانات.
 */
fun broadcastExpiryMillis(b: JSONObject): Long {
  val created = parseServerMillis(b.strOf("created_at", "date"))
  val serverExpiry = parseServerMillis(b.strOf("expires_at"))
  val kind = b.strOf("kind", "type").lowercase()
  val ttlHours = b.longOf("ttl_hours", default = 0L)
  val audience = b.strOf("audience", "recipient_role", "for_role")
    .lowercase()
  val maxAgeMs = when {
    kind.startsWith("donation_donor_") ||
      (audience == "donor" && kind in setOf(
        "donation_completed", "donation_expired", "donation_refunded",
      )) -> 24L * 60 * 60 * 1000
    kind in setOf(
      "leaderboard_winner_public", "leaderboard_winner_private",
      // إشعارات ترتيب الحفظ والمراجعة زي القراءة بالظبط (7 أيام)
      "memorization_leaderboard_winner_public",
      "memorization_leaderboard_winner_private",
      "leaderboard_support", "memorization_leaderboard_support",
      "leaderboard_streak_7", "memorization_leaderboard_streak_7",
      "donation_received", "donation_completed", "donation_expired",
      "donation_refunded", "donation_admin_program",
      "donation_admin_person",
    ) -> 7L * 24 * 60 * 60 * 1000
    kind in setOf("scheduled", "scheduled_task", "reminder", "task") ->
      60L * 60 * 1000
    b.strOf("target_username").isNotBlank() || kind == "private" ->
      24L * 60 * 60 * 1000
    ttlHours > 0 -> ttlHours * 60L * 60 * 1000
    else -> 0L
  }
  val capped = if (created > 0 && maxAgeMs > 0) created + maxAgeMs else 0L
  return when {
    capped > 0 && serverExpiry > 0 -> minOf(capped, serverExpiry)
    capped > 0 -> capped
    else -> serverExpiry
  }
}

fun broadcastExpired(
  b: JSONObject,
  nowMs: Long = System.currentTimeMillis(),
): Boolean {
  val expiry = broadcastExpiryMillis(b)
  return expiry > 0 && expiry <= nowMs
}

/** إشعارات فائزي الترتيب: صياغة التطبيق من بيانات منظمة،
 *  بلا كشف نسبة المكافأة. الأول إذاعة عامة + شخصي، وباقي
 *  الفائزين شخصي بس (الخادم يقرر الاستهداف عند قفل الفترة). */
fun isLeaderboardWinnerBroadcast(b: JSONObject): Boolean =
  b.strOf("kind", "type").lowercase() in
    setOf(
      "leaderboard_winner_public", "leaderboard_winner_private",
      "memorization_leaderboard_winner_public",
      "memorization_leaderboard_winner_private",
    )

/** إشعارات إتمام مهمة «شجّع ابنك وبنتك». */
fun isEncouragementCompletedBroadcast(b: JSONObject): Boolean =
  b.strOf("kind", "type").lowercase() in
    setOf(
      "encouragement_completed_child",
      "encouragement_completed_parent",
      "encouragement_completed_public",
    )

fun encouragementCompletedTitle(b: JSONObject): String =
  when (b.strOf("kind", "type").lowercase()) {
    "encouragement_completed_public" -> "🎉 بطل جديد خلص مهمته"
    "encouragement_completed_parent" -> "🎉 ابنك خلص المهمة"
    else -> "🎉 مبروك يا بطل! خلصت المهمة"
  }

fun encouragementCompletedBody(b: JSONObject): String {
  val child = b.strOf("child_name", "recipient_name", "display_name")
    .ifBlank { "البطل" }
  val parent = b.strOf("parent_name", "sender_name")
    .ifBlank { "أحد قرّاء إقرأ" }
  val what = b.strOf("task_text", "range_text", "surah_name")
    .ifBlank { "المطلوب منه" }
  val amount = fmt(b.longOf("reward_gems", "amount_gems", "gems", default = 0L))
  return when (b.strOf("kind", "type").lowercase()) {
    "encouragement_completed_public" ->
      "$parent شجّع ابنه $child، و$child قرأ $what وخلص " +
        "المهمة كلها 🎉 برافو يا بطل! شجّع ابنك وبنتك انت " +
        "كمان وخليهم يحبوا القرآن 🍎"
    "encouragement_completed_parent" ->
      "$child خلص المهمة كلها وقرأ $what، وكسب $amount 💎 " +
        "نزلت في رصيده. ربنا يبارك لك فيه ويجعله من أهل القرآن 🌟"
    else ->
      "خلصت المهمة كلها وقرأت $what، وكسبت $amount 💎 " +
        "نزلت في رصيدك. برافو يا بطل، كمّل وخلّيك نجم 🍎🏆"
  }
}

/** إشعار دعم أول 3: تحفيز بس، من غير أي جواهر. */
fun isLeaderboardSupportBroadcast(b: JSONObject): Boolean =
  b.strOf("kind", "type").lowercase() in
    setOf("leaderboard_support", "memorization_leaderboard_support")

fun leaderboardSupportTitle(b: JSONObject): String {
  val supporter = b.strOf("supporter_name", "from_name")
    .ifBlank { "أحد قرّاء إقرأ" }
  return "❤️ تم دعمك من $supporter"
}

fun leaderboardSupportBody(b: JSONObject): String {
  val memorization = b.strOf("kind", "type").lowercase()
    .startsWith("memorization") ||
    b.strOf("board").lowercase() == "memorization"
  val board = if (memorization) "الحفظ والمراجعة" else "القراءة"
  val count = b.longOf("support_count", "supports", default = 0L)
  val countText = if (count > 0) {
    " بقى عندك دعم = ${fmt(count)} ❤️."
  } else ""
  return "فيه حد شايف تعبك وبيشجعك في ترتيب $board!$countText\n" +
    "كمّل يا بطل، انت قدها وربنا يبارك لك 🌟"
}

/** إشعار شارة توالي 7: تحفيز بس، من غير أي جواهر. */
fun isStreakBadgeBroadcast(b: JSONObject): Boolean =
  b.strOf("kind", "type").lowercase() in
    setOf(
      "leaderboard_streak_7", "memorization_leaderboard_streak_7",
      "streak_badge_7",
    )

fun streakBadgeTitle(b: JSONObject): String =
  "🌟 أسبوع كامل في الصدارة"

fun streakBadgeBody(b: JSONObject): String {
  val memorization = b.strOf("kind", "type").lowercase()
    .startsWith("memorization")
  val board = if (memorization) "الحفظ والمراجعة" else "القراءة"
  return "برافو يا بطل! جبت الأول 7 مرات على التوالي في " +
    "ترتيب $board، وخدت شارة دائمة تحت اسمك 🌟\n" +
    "كمّل وخلّيك في الصدارة، الشارة الجاية عند 10 مرات!"
}

private fun isMemorizationWinnerBroadcast(b: JSONObject): Boolean =
  b.strOf("kind", "type").lowercase()
    .startsWith("memorization_leaderboard_winner")

fun leaderboardWinnerTitle(b: JSONObject): String {
  val period = when (b.strOf("period").lowercase()) {
    "weekly" -> "الأسبوع"
    "monthly" -> "الشهر"
    else -> "اليوم"
  }
  if (b.strOf("kind", "type").lowercase()
      .endsWith("leaderboard_winner_public")) {
    return if (isMemorizationWinnerBroadcast(b)) {
      "🍎🏆 بطل الحفظ والمراجعة في $period"
    } else "🏆 بطل ترتيب $period"
  }
  val rank = when (b.longOf("rank", default = 0L).toInt()) {
    1 -> "الأول"
    2 -> "الثاني"
    3 -> "الثالث"
    4 -> "الرابع"
    5 -> "الخامس"
    6 -> "السادس"
    7 -> "السابع"
    8 -> "الثامن"
    9 -> "التاسع"
    10 -> "العاشر"
    else -> fmt(b.longOf("rank", default = 0L))
  }
  return "🎉 مبروك! ترتيبك $rank"
}

fun leaderboardWinnerBody(b: JSONObject): String {
  val period = when (b.strOf("period").lowercase()) {
    "weekly" -> "الأسبوع"
    "monthly" -> "الشهر"
    else -> "اليوم"
  }
  val amount = fmt(b.longOf("reward_gems", "amount_gems", "gems", default = 0L))
  val memorization = isMemorizationWinnerBroadcast(b)
  return if (b.strOf("kind", "type").lowercase()
      .endsWith("leaderboard_winner_public")) {
    val name = b.strOf("display_name", "winner_name")
      .ifBlank { "أحد قرّاء إقرأ" }
    if (memorization) {
      val apples = fmt(b.longOf("apples", "apple_count", default = 0L))
      "🎉 $name هو الأول في الحفظ والمراجعة في $period " +
        "بـ$apples 🍎 وكسب $amount 💎\n" +
        "برافو يا بطل! وانت كمان تقدر: احفظ وراجع آية آية، " +
        "وكل آية بتفاحة، والدور الجاي ممكن يكون عليك 🍎🏆"
    } else {
      "$name هو الأول في ترتيب $period وكسب $amount 💎\nكمّل قراءة، الدور الجاي ممكن يكون عليك!"
    }
  } else if (b.longOf("rank", default = 0L) == 1L) {
    if (memorization) {
      "🎉 مبروك يا بطل! انت الأول في الحفظ والمراجعة في " +
        "$period وكسبت $amount 💎، واتضافت لرصيدك. " +
        "كمّل حفظ ومراجعة وخلّيك في الصدارة 🍎🏆"
    } else {
      "كسبت $amount 💎 في ترتيب $period، واتضافت لرصيدك. كمّل وخلّيك في الصدارة!"
    }
  } else {
    if (memorization) {
      "🎉 مبروك! كسبت $amount 💎 في ترتيب الحفظ والمراجعة " +
        "في $period، واتضافت لرصيدك. قرّبت من القمة، " +
        "كمّل آية آية وكل آية بتفاحة 🍎"
    } else {
      "كسبت $amount 💎 في ترتيب $period، واتضافت لرصيدك. قرّبت من القمة، كمّل قراءة!"
    }
  }
}

fun isDonationBroadcast(b: JSONObject): Boolean =
  b.strOf("kind", "type").lowercase() in
    setOf(
      "donation_received", "donation_completed",
      "donation_expired", "donation_refunded",
      "donation_donor_completed", "donation_donor_expired",
      "donation_donor_refunded",
    )

private fun donationForDonor(b: JSONObject): Boolean {
  val kind = b.strOf("kind", "type").lowercase()
  val audience = b.strOf("audience", "recipient_role", "for_role")
    .lowercase()
  return kind.startsWith("donation_donor_") || audience == "donor"
}

fun donationBroadcastTitle(b: JSONObject): String {
  val kind = b.strOf("kind", "type").lowercase()
  return when {
    kind == "donation_admin_program" -> "🧡 تبرع جديد للبرنامج"
    kind == "donation_admin_person" -> "🧡 تبرع جديد من شخص لشخص"
    donationForDonor(b) && kind.contains("completed") ->
      "🎉 المستلم خلص وخد جواهر تبرعك"
    donationForDonor(b) ->
      "رجعت لك جواهر التبرع"
    kind == "donation_completed" -> "🎉 نزلت جواهر التبرع في رصيدك"
    kind == "donation_expired" || kind == "donation_refunded" ->
      "رجعت جواهر التبرع لصاحبها"
    else -> "🧡 جالك تبرع جديد"
  }
}

fun donationBroadcastBody(b: JSONObject): String {
  val donor = b.strOf("donor_name", "donor_display_name", "from_name")
    .ifBlank { "أحد قرّاء إقرأ" }
  val recipient = b.strOf(
    "recipient_name", "recipient_display_name", "to_name",
  ).ifBlank { "المستلم" }
  val amount = fmt(b.longOf("amount_gems", "gems", "amount", default = 0L))
  val pages = fmt(b.longOf(
    "required_pages", "pages_required", "target_pages", default = 0L))
  val days = b.longOf("duration_days", "days", default = 0L)
  val durationText = if (days > 0) {
    "المدة ${fmt(days)} يوم من لحظة التبرع، ولو ما خلصتش " +
      "الصفحات قبل ما تخلص هترجع الجواهر لصاحبها."
  } else {
    "لو ما خلصتش الصفحات قبل انتهاء المدة هترجع الجواهر لصاحبها."
  }
  val kind = b.strOf("kind", "type").lowercase()
  val donorEmail = b.strOf("donor_email", "from_email")
  val recipientEmail = b.strOf("recipient_email", "to_email")
  return when {
    kind == "donation_admin_program" -> {
      val who = if (b.optBoolean("anonymous", false)) {
        "$donor (فاعل خير)"
      } else if (donorEmail.isNotBlank()) {
        "$donor ($donorEmail)"
      } else donor
      "$who اتبرع للبرنامج بـ$amount 💎."
    }
    kind == "donation_admin_person" ->
      "$donor${if (donorEmail.isNotBlank()) " ($donorEmail)" else ""} " +
        "اتبرع لـ$recipient" +
        "${if (recipientEmail.isNotBlank()) " ($recipientEmail)" else ""} " +
        "بـ$amount 💎 مقابل قراءة $pages صفحة. الحالة: جاري التنفيذ."
    donationForDonor(b) && kind.contains("completed") ->
      "$recipient خلص قراءة $pages صفحة وخد $amount 💎 من تبرعك. " +
        "ربنا يتقبل منك ويبارك لك."
    donationForDonor(b) ->
      "$recipient ما خلصش $pages صفحة قبل انتهاء المدة، " +
        "فرجعت لك $amount 💎 مرة واحدة في رصيدك."
    kind == "donation_completed" ->
      "خلصت قراءة $pages صفحة، وجواهر تبرع $donor ($amount 💎) " +
        "نزلت في رصيدك دلوقتي. تقدر تسحبها، ومش هتزوّد ليفلك أو ترتيبك."
    kind == "donation_expired" || kind == "donation_refunded" ->
      "مدة تبرع $amount 💎 خلصت قبل إتمام $pages صفحة، " +
        "فرجعت الجواهر لصاحبها مرة واحدة."
    else ->
      "$donor اتبرع لك بـ$amount 💎. اقرأ $pages صفحة قراءة فعلية " +
        "وهتنزل الجواهر في رصيدك فورًا. $durationText"
  }
}

fun broadcastDisplayTitle(b: JSONObject): String = when {
  isEncouragementCompletedBroadcast(b) ->
    encouragementCompletedTitle(b)
  isLeaderboardSupportBroadcast(b) -> leaderboardSupportTitle(b)
  isStreakBadgeBroadcast(b) -> streakBadgeTitle(b)
  isLeaderboardWinnerBroadcast(b) -> leaderboardWinnerTitle(b)
  isDonationBroadcast(b) -> donationBroadcastTitle(b)
  else -> b.strOf("title").ifBlank { "رسالة من إدارة إقرأ" }
}

fun broadcastDisplayBody(b: JSONObject): String = when {
  isEncouragementCompletedBroadcast(b) ->
    encouragementCompletedBody(b)
  isLeaderboardSupportBroadcast(b) -> leaderboardSupportBody(b)
  isStreakBadgeBroadcast(b) -> streakBadgeBody(b)
  isLeaderboardWinnerBroadcast(b) -> leaderboardWinnerBody(b)
  isDonationBroadcast(b) -> donationBroadcastBody(b)
  else -> b.strOf("body", "message", "text")
}
