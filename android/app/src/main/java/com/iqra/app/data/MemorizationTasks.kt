package com.iqra.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

/**
 * مهام حفظ ومراجعة منفصلة عن مهام القراءة (أحمد): صفحة
 * 1,000 و10 صفحات 2,000 و50 صفحة 3,000 و100 صفحة 5,000،
 * استلام مرة واحدة، تتجدد 12 بالليل بالضبط بتوقيت مصر،
 * تحكم أدمن ديناميكي. التقدم من آيات حفظ/مراجعة مكتملة
 * بالبوابة بس، والمكافأة رصيد بس بلا خبرة ولا ليفل ولا ترتيب.
 */
data class MemorizationTaskDefinition(
  val id: String,
  val title: String,
  val requiredPages: Int,
  val rewardGems: Long,
  val enabled: Boolean = true,
  val sortOrder: Int = 0,
) {
  fun normalized(index: Int = sortOrder) = copy(
    // معرّفات الخادم الرسمية memorize_*؛ صيغة mem_* القديمة
    // في التطبيق تتهاجر ليها، وإلا الاستلام يرجع 404.
    id = MemorizationTasks.serverTaskId(
      id.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "_")
        .take(64).ifBlank { "mem_task_${index + 1}" }),
    title = title.trim().take(120).ifBlank { "مهمة حفظ جديدة" },
    requiredPages = requiredPages.coerceIn(1, 100_000),
    rewardGems = rewardGems.coerceIn(0, DailyTasksConfig.MAX_REWARD_GEMS),
    sortOrder = index,
  )
  fun toJson() = normalized(sortOrder).let { d ->
    JSONObject().put("id", d.id).put("title", d.title)
      .put("required_pages", d.requiredPages)
      .put("reward_gems", d.rewardGems)
      .put("enabled", d.enabled).put("sort_order", d.sortOrder)
  }
  companion object {
    fun fromJson(o: JSONObject, index: Int): MemorizationTaskDefinition? {
      // تعريفات الخادم في حالة المهام بلا عنوان (id وصفحات
      // وجواهر بس): العنوان يتبني من عدد الصفحات.
      val pages = o.optInt("required_pages", 1).coerceAtLeast(1)
      val title = o.optString("title").ifBlank { o.optString("name") }
        .ifBlank {
          if (pages == 1) "حفظ أو مراجعة صفحة واحدة"
          else "حفظ أو مراجعة $pages صفحة"
        }
      return MemorizationTaskDefinition(
        id = o.optString("id").ifBlank { "mem_task_${index + 1}" },
        title = title,
        requiredPages = pages,
        rewardGems = o.optLong("reward_gems", 0),
        enabled = o.optBoolean("enabled", true),
        sortOrder = o.optInt("sort_order", index),
      ).normalized(index)
    }
  }
}

data class MemorizationTasksConfig(
  val enabled: Boolean = true,
  val tasks: List<MemorizationTaskDefinition> = DEFAULT_TASKS,
) {
  fun normalized(): MemorizationTasksConfig {
    val seen = mutableSetOf<String>()
    val clean = tasks.mapIndexedNotNull { i, d ->
      var n = d.normalized(i)
      if (n.id in seen) n = n.copy(id = "${n.id}_${i + 1}".take(64))
      seen += n.id
      n
    }.take(100)
    return copy(tasks = clean.ifEmpty { DEFAULT_TASKS })
  }
  fun toJson() = normalized().let { cfg ->
    JSONObject()
      .put("memorization_tasks_enabled", cfg.enabled)
      .put("memorization_tasks_definitions", JSONArray().also { a ->
        cfg.tasks.forEach { a.put(it.toJson()) }
      })
      // الخادم ما يعرفش التعريفات، يعرف مكافآت المعرّفات
      // الرسمية بس: دي اللي بتتحفظ عنده فعلًا.
      .put("memorization_task_rewards", JSONObject().also { o ->
        cfg.tasks.forEach { o.put(it.id, it.rewardGems) }
      })
  }
  companion object {
    val DEFAULT_TASKS = listOf(
      MemorizationTaskDefinition(
        "memorize_1_page", "حفظ أو مراجعة صفحة واحدة", 1, 1_000, true, 0),
      MemorizationTaskDefinition(
        "memorize_10_pages", "حفظ أو مراجعة 10 صفحات", 10, 2_000, true, 1),
      MemorizationTaskDefinition(
        "memorize_50_pages", "حفظ أو مراجعة 50 صفحة", 50, 3_000, true, 2),
      MemorizationTaskDefinition(
        "memorize_100_pages", "حفظ أو مراجعة 100 صفحة", 100, 5_000, true, 3),
    )
    fun fromJson(o: JSONObject?): MemorizationTasksConfig? {
      if (o == null) return null
      if (!o.has("memorization_tasks_enabled") &&
        !o.has("memorization_tasks_definitions") &&
        !o.has("memorization_task_rewards")) return null
      val arr = o.optJSONArray("memorization_tasks_definitions")
      var tasks = if (arr == null) DEFAULT_TASKS else
        List(arr.length()) { i ->
          arr.optJSONObject(i)?.let {
            MemorizationTaskDefinition.fromJson(it, i)
          }
        }.filterNotNull()
      // إعدادات الخادم: مكافآت بالمعرّف الرسمي هي اللي
      // بتتصرف فعلًا، فالمعروض يبقى زي المصروف بالضبط.
      val rewards = o.optJSONObject("memorization_task_rewards")
      if (rewards != null) {
        tasks = tasks.map { d ->
          val serverId = MemorizationTasks.serverTaskId(d.id)
          if (rewards.has(serverId)) {
            d.copy(id = serverId,
              rewardGems = rewards.optLong(serverId, d.rewardGems))
          } else d
        }
      }
      return MemorizationTasksConfig(
        enabled = o.optBoolean("memorization_tasks_enabled", true),
        tasks = tasks.ifEmpty { DEFAULT_TASKS },
      ).normalized()
    }
  }
}

object MemorizationTasks {
  /** المعرّف الرسمي عند الخادم؛ mem_* القديمة تتهاجر ليه. */
  fun serverTaskId(id: String): String = when (id.trim().lowercase()) {
    "mem_1_page" -> "memorize_1_page"
    "mem_10_pages" -> "memorize_10_pages"
    "mem_50_pages" -> "memorize_50_pages"
    "mem_100_pages" -> "memorize_100_pages"
    else -> id.trim().lowercase()
  }

  /** فترة اليوم بتوقيت مصر، تتجدد 12 بالليل بالضبط. */
  fun periodStartMs(nowMs: Long): Long {
    val tz = TimeZone.getTimeZone("Africa/Cairo")
    return Calendar.getInstance(tz).apply {
      timeInMillis = nowMs
      set(Calendar.HOUR_OF_DAY, 0)
      set(Calendar.MINUTE, 0)
      set(Calendar.SECOND, 0)
      set(Calendar.MILLISECOND, 0)
    }.timeInMillis
  }
  fun periodKey(nowMs: Long): String {
    val tz = TimeZone.getTimeZone("Africa/Cairo")
    val cal = Calendar.getInstance(tz).apply { timeInMillis = nowMs }
    return "%04d-%02d-%02d".format(
      cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1,
      cal.get(Calendar.DAY_OF_MONTH),
    )
  }
}

/**
 * حالة مهام الحفظ والمراجعة زي ما الخادم بيبعتها في
 * memorization_tasks: period_key عادي «2026-12-27» وبعد
 * تصفير «على الضبط» يبقى «2026-12-27#rN»، وperiod_start_at
 * هي بداية التقدم الفعالة (لحظة التصفير) مش نص الليل.
 */
data class MemorizationTaskState(
  val periodKey: String = "",
  val periodStartMs: Long = 0,
  val periodEndMs: Long = 0,
  val pagesRead: Double = 0.0,
  val claimedTaskIds: Set<String> = emptySet(),
  val resetSeq: Long = 0,
  val serverConfirmed: Boolean = false,
  val ownerUsername: String = "",
  // تصحيح حاسم من رد not_ready: صفحات الخادم وقت الرد،
  // والتقدم المحلي بعد اللحظة دي بس اللي يتزود عليها.
  val serverPagesAtMs: Long = 0,
) {
  fun isClaimed(taskId: String): Boolean =
    MemorizationTasks.serverTaskId(taskId) in claimedTaskIds

  fun clearedForReset(
    newPeriodKey: String = "",
    newPeriodStartMs: Long = 0L,
  ): MemorizationTaskState = copy(
    periodKey = newPeriodKey.ifBlank { periodKey },
    periodStartMs = newPeriodStartMs.takeIf { it > 0L }
      ?: periodStartMs,
    pagesRead = 0.0,
    claimedTaskIds = emptySet(),
    resetSeq = taskPeriodResetGeneration(
      newPeriodKey.ifBlank { periodKey }) ?: resetSeq,
    serverConfirmed = true,
    serverPagesAtMs = 0L,
  )

  fun toJson(): JSONObject = JSONObject()
    .put("period_key", periodKey)
    .put("period", periodKey)
    .put("period_start_ms", periodStartMs)
    .put("period_end_ms", periodEndMs)
    .put("pages_read", pagesRead)
    .put("claimed_task_ids", JSONArray(claimedTaskIds.sorted()))
    .put("server_claimed", JSONArray(claimedTaskIds.sorted()))
    .put("reset_seq", resetSeq)
    .put("server_confirmed", serverConfirmed)
    .put("owner_username", ownerUsername)
    .put("server_pages_at_ms", serverPagesAtMs)

  companion object {
    fun fromJson(obj: JSONObject?): MemorizationTaskState? {
      if (obj == null) return null
      fun ids(vararg keys: String): Set<String> {
        val out = mutableSetOf<String>()
        keys.forEach { key ->
          val a = obj.optJSONArray(key)
          if (a != null) for (i in 0 until a.length()) {
            val id = MemorizationTasks.serverTaskId(
              a.optString(i).trim())
            if (id.isNotBlank()) out += id
          }
        }
        return out
      }
      // الشكل القديم المحلي {period, claimed, server_claimed}
      // يتهاجر: المستلم عند الخادم بس هو اللي يقفل الاستلام.
      val legacy = obj.has("server_claimed") &&
        !obj.has("claimed_task_ids")
      return MemorizationTaskState(
        periodKey = obj.strOf("period_key", "period"),
        periodStartMs =
          parseServerMillis(obj.strOf("period_start_at", "starts_at"))
            .takeIf { it > 0 } ?: obj.longOf("period_start_ms"),
        periodEndMs =
          parseServerMillis(obj.strOf("period_end_at", "ends_at"))
            .takeIf { it > 0 } ?: obj.longOf("period_end_ms"),
        pagesRead = obj.optDouble("pages_read", 0.0)
          .takeIf { it.isFinite() }?.coerceIn(0.0, 100000.0) ?: 0.0,
        claimedTaskIds = if (legacy) ids("server_claimed")
          else ids("claimed_task_ids", "server_claimed"),
        resetSeq = obj.longOf("reset_seq").coerceAtLeast(0),
        serverConfirmed = obj.optBoolean("server_confirmed", false) ||
          obj.has("claimed_task_ids"),
        ownerUsername = obj.strOf("owner_username", "username"),
        serverPagesAtMs = obj.longOf("server_pages_at_ms")
          .coerceAtLeast(0),
      )
    }
  }
}

/**
 * دمج حالة مهام الحفظ من الخادم في المحلية بنفس عقد مهام
 * القراءة: نفس الفترة اتحاد استلامات وأعلى صفحات (استطلاع
 * قديم ما ينزّلش ولا يفك استلام)، جيل تصفير أحدث لنفس
 * اليوم يصفّر كاملًا بلا رجوع استلامات قديمة، وجيل أقدم
 * (استطلاع بدأ قبل التصفير) يتجاهل، ويوم أقدم يتجاهل.
 */
fun mergeMemorizationTaskServerState(
  current: MemorizationTaskState,
  server: MemorizationTaskState,
): MemorizationTaskState {
  if (server.periodKey.isBlank()) return current
  val currentBase = taskPeriodBaseKey(current.periodKey)
  val serverBase = taskPeriodBaseKey(server.periodKey)
  if (current.periodKey.isBlank() || currentBase.isBlank()) {
    return server.copy(
      ownerUsername = current.ownerUsername,
      serverConfirmed = true,
    )
  }
  if (serverBase < currentBase) {
    return current.copy(serverConfirmed = true)
  }
  if (serverBase > currentBase) {
    return server.copy(
      ownerUsername = current.ownerUsername,
      serverConfirmed = true,
      serverPagesAtMs = 0L,
    )
  }
  val currentGen = taskPeriodResetGeneration(current.periodKey)
  val serverGen = taskPeriodResetGeneration(server.periodKey)
  if (currentGen != null && serverGen != null &&
    serverGen < currentGen) {
    // استطلاع من قبل التصفير وصل بعده: القديم ما يرجعش.
    return current.copy(serverConfirmed = true)
  }
  if (currentGen != null && serverGen != null &&
    serverGen > currentGen) {
    // تصفير «على الضبط»: حالة الخادم كاملة هي المرجع.
    return server.copy(
      ownerUsername = current.ownerUsername,
      serverConfirmed = true,
      serverPagesAtMs = 0L,
    )
  }
  return current.copy(
    periodKey = server.periodKey,
    periodStartMs = server.periodStartMs.takeIf { it > 0 }
      ?: current.periodStartMs,
    periodEndMs = server.periodEndMs.takeIf { it > 0 }
      ?: current.periodEndMs,
    pagesRead = maxOf(current.pagesRead, server.pagesRead),
    claimedTaskIds = current.claimedTaskIds + server.claimedTaskIds,
    resetSeq = maxOf(current.resetSeq, server.resetSeq),
    serverConfirmed = true,
    serverPagesAtMs = if (server.pagesRead >= current.pagesRead) 0L
      else current.serverPagesAtMs,
  )
}
