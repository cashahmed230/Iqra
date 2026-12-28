package com.iqra.app.data

import org.json.JSONArray
import org.json.JSONObject

/** حالة مهمة «شجّع ابنك وبنتك»: حالة نهائية واحدة فقط. */
enum class EncouragementStatus(val id: String) {
    PENDING("pending"),
    COMPLETED("completed"),
    REFUNDED("refunded"),
    CANCELLED("cancelled");

    companion object {
        fun fromId(raw: String): EncouragementStatus = when (raw.lowercase()) {
            "completed", "paid", "done" -> COMPLETED
            "refunded", "expired", "returned" -> REFUNDED
            "cancelled", "canceled" -> CANCELLED
            else -> PENDING
        }
    }
}

/**
 * مهمة حفظ/مراجعة من ولي أمر لابنه أو بنته، كل واحد على تليفونه
 * وبحسابه. الجواهر محجوزة عند الخادم: إتمام مؤكد قبل الانتهاء
 * يصرف للمستلم مرة واحدة، والانتهاء قبله يرجعها للمرسل مرة
 * واحدة. لا إلغاء من المستلم، ولا ملفات أطفال على نفس التليفون.
 */
data class EncouragementTask(
    val id: String = "",
    val senderName: String = "",
    val recipientName: String = "",
    val selection: MemorizationSelection = MemorizationSelection(),
    val amountGems: Long = 0,
    val durationDays: Int = 1,
    val createdAtMs: Long = 0,
    val expiresAtMs: Long = 0,
    val status: EncouragementStatus = EncouragementStatus.PENDING,
    val completedRounds: Int = 0,
    val currentSurah: Int = selection.normalized().fromSurah,
    val currentAyah: Int = selection.normalized().fromAyah,
    val currentWord: Int = 0,
    val lastActivityAtMs: Long = 0,
    val logs: List<MemorizationSessionLog> = emptyList(),
    val rawEfficiencyPercent: Int? = null,
    val rawEfficiencyPercentile: Int? = null,
) {
    val isPending: Boolean get() = status == EncouragementStatus.PENDING

    fun normalized(): EncouragementTask {
        val sel = selection.normalized()
        val refs = sel.refs()
        val current = (currentSurah to currentAyah)
            .takeIf { it in refs } ?: refs.first()
        val cleanLogs = MemorizationSessionLog.prune(
            logs.map { log ->
                log.copy(
                    selection = sel,
                    encouragementTaskId = id,
                    pendingSync = false,
                )
            },
        )
        return copy(
            id = id.trim().take(128),
            senderName = senderName.trim().take(120),
            recipientName = recipientName.trim().take(120),
            selection = sel,
            amountGems = amountGems.coerceAtLeast(0),
            durationDays = durationDays.coerceIn(
                1, MemorizationConfig.HARD_MAX_DURATION_DAYS,
            ),
            completedRounds = completedRounds.coerceIn(0, sel.repetitions),
            currentSurah = current.first,
            currentAyah = current.second,
            currentWord = currentWord.coerceIn(0, 1_000),
            logs = cleanLogs,
        )
    }

    fun checkpoint(): MemorizationCheckpoint {
        val task = normalized()
        return MemorizationCheckpoint(
            selection = task.selection,
            singleSurah = task.selection.fromSurah ==
                task.selection.toSurah,
            completedRounds = task.completedRounds,
            currentSurah = task.currentSurah,
            currentAyah = task.currentAyah,
            currentWord = task.currentWord,
            completed = task.status == EncouragementStatus.COMPLETED ||
                task.completedRounds >= task.selection.repetitions,
        ).normalized()
    }

    fun toJson(): JSONObject {
        val task = normalized()
        return JSONObject()
            .put("id", task.id)
            .put("sender_name", task.senderName)
            .put("recipient_name", task.recipientName)
            .put("selection", task.selection.toJson())
            .put("mode", task.selection.mode.id)
            .put("from_surah", task.selection.fromSurah)
            .put("to_surah", task.selection.toSurah)
            .put("from_ayah", task.selection.fromAyah)
            .put("to_ayah", task.selection.toAyah)
            .put("repetitions", task.selection.repetitions)
            .put("amount_gems", task.amountGems)
            .put("duration_days", task.durationDays)
            .put("created_at_ms", task.createdAtMs)
            .put("expires_at_ms", task.expiresAtMs)
            .put("status", task.status.id)
            .put("completed_rounds", task.completedRounds)
            .put("current_surah", task.currentSurah)
            .put("current_ayah", task.currentAyah)
            .put("current_word", task.currentWord)
            .put("last_activity_at_ms", task.lastActivityAtMs)
            .put("logs", MemorizationSessionLog.listToJson(task.logs))
    }

    companion object {
        fun fromJson(obj: JSONObject?): EncouragementTask? {
            if (obj == null) return null
            val id = obj.strOf(
                "id", "_id", "task_id", "encouragement_task_id",
            )
            val amount = obj.longOf("amount_gems", "gems", "amount")
            if (id.isBlank() || amount <= 0) return null
            val selectionObj = obj.optJSONObject("selection")
                ?: obj.optJSONObject("memorization_selection")
                ?: obj
            val selection = MemorizationSelection.fromJson(selectionObj)
            val durationDays = obj.intOf(
                "duration_days", "days", "duration", default = 1,
            ).coerceIn(1, MemorizationConfig.HARD_MAX_DURATION_DAYS)
            val createdAtMs = listOf(
                "created_at_ms", "created_at", "started_at",
            ).firstNotNullOfOrNull { key ->
                obj.opt(key)?.toString()?.let(::parseServerMillis)
                    ?.takeIf { it > 0 }
            } ?: 0L
            val explicitExpiryMs = listOf(
                "expires_at_ms", "expires_at", "expiry_at", "deadline_at",
            ).firstNotNullOfOrNull { key ->
                obj.opt(key)?.toString()?.let(::parseServerMillis)
                    ?.takeIf { it > 0 }
            } ?: 0L
            val remainingSeconds = listOf(
                "remaining_seconds", "seconds_remaining",
                "expires_in_seconds",
            ).firstOrNull { obj.has(it) && !obj.isNull(it) }
                ?.let { obj.optLong(it).coerceAtLeast(0) }
            val expiresAtMs = when {
                explicitExpiryMs > 0 -> explicitExpiryMs
                remainingSeconds != null ->
                    System.currentTimeMillis() + remainingSeconds * 1000
                createdAtMs > 0 -> createdAtMs +
                    durationDays.toLong() * 24 * 60 * 60 * 1000
                else -> 0L
            }
            val logsArray = obj.optJSONArray("logs")
                ?: obj.optJSONArray("session_logs")
                ?: obj.optJSONArray("memorization_logs")
            return EncouragementTask(
                id = id,
                senderName = obj.strOf(
                    "sender_name", "sender_display_name", "from_name",
                    "parent_name",
                ).ifBlank { "ولي أمرك" },
                recipientName = obj.strOf(
                    "recipient_name", "recipient_display_name", "to_name",
                    "child_name", "display_name", "name",
                ).ifBlank { "ابنك أو بنتك" },
                selection = selection,
                amountGems = amount,
                durationDays = durationDays,
                createdAtMs = createdAtMs,
                expiresAtMs = expiresAtMs,
                status = EncouragementStatus.fromId(
                    obj.strOf("status", "state"),
                ),
                completedRounds = obj.intOf(
                    "completed_rounds", "repetitions_completed",
                ),
                currentSurah = obj.intOf(
                    "current_surah", "stopped_surah",
                    default = selection.fromSurah,
                ),
                currentAyah = obj.intOf(
                    "current_ayah", "stopped_ayah",
                    default = selection.fromAyah,
                ),
                currentWord = obj.intOf(
                    "current_word", "stopped_word",
                ),
                lastActivityAtMs = listOf(
                    "last_activity_at_ms", "last_activity_at",
                    "updated_at",
                ).firstNotNullOfOrNull { key ->
                    obj.opt(key)?.toString()?.let(::parseServerMillis)
                        ?.takeIf { it > 0 }
                } ?: 0L,
                logs = MemorizationSessionLog.listFromJson(logsArray),
                rawEfficiencyPercent = listOf(
                    "efficiency_percent", "efficiency",
                ).firstNotNullOfOrNull { key ->
                    if (obj.has(key) && !obj.isNull(key)) {
                        obj.optInt(key).coerceIn(0, 100)
                    } else null
                },
                rawEfficiencyPercentile = listOf(
                    "efficiency_percentile", "percentile",
                ).firstNotNullOfOrNull { key ->
                    if (obj.has(key) && !obj.isNull(key)) {
                        obj.optInt(key).coerceIn(0, 100)
                    } else null
                },
            ).normalized()
        }

        fun listFromJson(array: JSONArray?): List<EncouragementTask> {
            if (array == null) return emptyList()
            return List(array.length()) { array.optJSONObject(it) }
                .mapNotNull { fromJson(it) }
                .distinctBy { it.id }
                .sortedBy { it.expiresAtMs.takeIf { ms -> ms > 0 } ?: Long.MAX_VALUE }
        }

        fun listToJson(tasks: List<EncouragementTask>): JSONArray =
            JSONArray().also { arr ->
                tasks.forEach { arr.put(it.toJson()) }
            }
    }
}

/** قواعد إرسال مهمة تشجيع في التطبيق؛ الخادم هو الحارس النهائي. */
object EncouragementValidation {
    fun error(
        recipientEmail: String,
        ownEmail: String,
        amountGems: Long,
        balanceGems: Long,
        durationDays: Int,
        config: MemorizationConfig,
    ): String? {
        val cfg = config.normalized()
        val email = recipientEmail.trim().lowercase()
        return when {
            !cfg.enabled -> "حفظ ومراجعة متوقفة دلوقتي"
            !cfg.encourageEnabled ->
                "«شجّع ابنك وبنتك» متوقفة دلوقتي من الإدارة"
            !DonationValidation.isEmail(email) ->
                "اكتب بريد ابنك أو بنتك صح، المهمة بالبريد بس"
            email == ownEmail.trim().lowercase() ->
                "ما ينفعش تبعت المهمة لنفسك، كل واحد بحسابه وتليفونه"
            amountGems < cfg.encourageMinGems ->
                "أقل مهمة ${fmt(cfg.encourageMinGems)} جوهرة"
            amountGems > balanceGems ->
                "رصيدك مش مكفي عدد الجواهر ده"
            durationDays < 1 ->
                "أقل مدة يوم واحد، يعني 24 ساعة من لحظة الإرسال"
            durationDays > cfg.maxDurationDays ->
                "أقصى مدة ${fmt(cfg.maxDurationDays)} يوم"
            else -> null
        }
    }
}

/** نموذج الانتقال الذري المطلوب خادميًا: أول حالة نهائية تكسب فقط. */
class EncouragementTerminalGate(private val expiresAtMs:Long){
 private var status=EncouragementStatus.PENDING
 @Synchronized fun complete(nowMs:Long):EncouragementStatus{
  if(status==EncouragementStatus.PENDING)status=if(nowMs<expiresAtMs)EncouragementStatus.COMPLETED else EncouragementStatus.REFUNDED
  return status}
 @Synchronized fun expire(nowMs:Long):EncouragementStatus{
  if(status==EncouragementStatus.PENDING&&nowMs>=expiresAtMs)status=EncouragementStatus.REFUNDED
  return status}
 @Synchronized fun cancel():EncouragementStatus{
  if(status==EncouragementStatus.PENDING)status=EncouragementStatus.CANCELLED
  return status}
 @Synchronized fun status()=status
}
