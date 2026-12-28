package com.iqra.app.data

import org.json.JSONObject

/** تحكم الأدمن الكامل في التبرع: الكل أو البرنامج أو الأشخاص والحد الأدنى. */
data class DonationConfig(
    val enabled: Boolean = true,
    val programEnabled: Boolean = true,
    val personEnabled: Boolean = true,
    val minGems: Long = DEFAULT_MIN_GEMS,
    val maxDurationDays: Int = DEFAULT_MAX_DURATION_DAYS,
) {
    val programAllowed: Boolean get() = enabled && programEnabled
    val personAllowed: Boolean get() = enabled && personEnabled

    fun normalized(): DonationConfig = copy(
        minGems = minGems.coerceIn(1, MAX_MIN_GEMS),
        maxDurationDays = maxDurationDays.coerceIn(
            1, HARD_MAX_DURATION_DAYS,
        ),
    )

    fun toJson(): JSONObject = normalized().let { cfg ->
        JSONObject()
            .put("donations_enabled", cfg.enabled)
            .put("program_donations_enabled", cfg.programEnabled)
            .put("person_donations_enabled", cfg.personEnabled)
            .put("donation_min_gems", cfg.minGems)
            .put("donation_max_duration_days", cfg.maxDurationDays)
            .put("person_donation_max_duration_days", cfg.maxDurationDays)
            .put("memorization_encourage_max_days", cfg.maxDurationDays)
            .put("encourage_child_max_days", cfg.maxDurationDays)
    }

    companion object {
        const val DEFAULT_MIN_GEMS = 5_000L
        const val MAX_MIN_GEMS = 1_000_000_000L
        const val DEFAULT_MAX_DURATION_DAYS = 30
        const val HARD_MAX_DURATION_DAYS = 30

        fun fromJson(
            obj: JSONObject?,
            fallback: DonationConfig = DonationConfig(),
        ): DonationConfig? {
            if (obj == null) return null
            val keys = listOf(
                "donations_enabled",
                "donation_enabled",
                "program_donations_enabled",
                "person_donations_enabled",
                "donation_min_gems",
                "donations_min_gems",
                "donation_max_duration_days",
                "person_donation_max_duration_days",
                "donations_max_duration_days",
                "memorization_encourage_max_days",
                "encourage_child_max_days",
                "child_encouragement_max_days",
            )
            if (keys.none { obj.has(it) }) return null
            fun boolValue(key: String, default: Boolean): Boolean =
                if (obj.has(key) && !obj.isNull(key)) {
                    obj.optBoolean(key, default)
                } else default
            return DonationConfig(
                enabled = when {
                    obj.has("donations_enabled") ->
                        obj.optBoolean("donations_enabled", fallback.enabled)
                    obj.has("donation_enabled") ->
                        obj.optBoolean("donation_enabled", fallback.enabled)
                    else -> fallback.enabled
                },
                programEnabled = boolValue(
                    "program_donations_enabled", fallback.programEnabled,
                ),
                personEnabled = boolValue(
                    "person_donations_enabled", fallback.personEnabled,
                ),
                minGems = obj.longOf(
                    "donation_min_gems", "donations_min_gems",
                    default = fallback.minGems,
                ),
                maxDurationDays = obj.longOf(
                    "donation_max_duration_days",
                    "person_donation_max_duration_days",
                    "donations_max_duration_days",
                    "memorization_encourage_max_days",
                    "encourage_child_max_days",
                    "child_encouragement_max_days",
                    default = fallback.maxDurationDays.toLong(),
                ).toInt(),
            ).normalized()
        }
    }
}

/** قواعد تبرع الجواهر في التطبيق؛ الخادم هو الحارس النهائي عند النشر. */
object DonationValidation {
    const val MAX_REQUIRED_PAGES = 100_000
    const val MIN_DURATION_DAYS = 1
    const val MAX_DURATION_DAYS = 30
    val AMOUNT_PRESETS = listOf(
        5_000L, 10_000L, 20_000L, 50_000L,
        100_000L, 500_000L, 1_000_000L,
    )
    val DURATION_DAY_PRESETS = listOf(1, 2, 3, 5, 10)

    fun programError(
        amountGems: Long,
        balanceGems: Long,
        minGems: Long = DonationConfig.DEFAULT_MIN_GEMS,
    ): String? = when {
        amountGems < minGems ->
            "أقل تبرع ${fmt(minGems)} جوهرة"
        amountGems > balanceGems -> "رصيدك مش مكفي عدد الجواهر ده"
        else -> null
    }

    fun personError(
        recipientEmail: String,
        ownEmail: String,
        amountGems: Long,
        requiredPages: Int,
        balanceGems: Long,
        minGems: Long = DonationConfig.DEFAULT_MIN_GEMS,
        durationDays: Int = MIN_DURATION_DAYS,
        maxDurationDays: Int = MAX_DURATION_DAYS,
    ): String? {
        val maxDays = maxDurationDays.coerceIn(1, MAX_DURATION_DAYS)
        val email = recipientEmail.trim().lowercase()
        return when {
            !isEmail(email) -> "اكتب بريد المستلم صح، التبرع بالبريد بس"
            email == ownEmail.trim().lowercase() ->
                "ما ينفعش تتبرع لنفسك"
            amountGems < minGems ->
                "أقل تبرع ${fmt(minGems)} جوهرة"
            amountGems > balanceGems -> "رصيدك مش مكفي عدد الجواهر ده"
            requiredPages < 1 -> "اكتب عدد صفحات من صفحة واحدة على الأقل"
            requiredPages > MAX_REQUIRED_PAGES ->
                "عدد الصفحات كبير قوي، اكتب عدد أصغر"
            durationDays < MIN_DURATION_DAYS ->
                "أقل مدة يوم واحد، يعني 24 ساعة من لحظة التبرع"
            durationDays > maxDays ->
                "أقصى مدة ${fmt(maxDays)} يوم"
            else -> null
        }
    }

    fun isEmail(value: String): Boolean {
        val email = value.trim().lowercase()
        if (email.length !in 3..254 || email.any { it.isWhitespace() }) {
            return false
        }
        val parts = email.split("@")
        return parts.size == 2 && parts[0].isNotBlank() &&
            parts[1].contains(".") && !parts[1].startsWith(".") &&
            !parts[1].endsWith(".")
    }
}


/** حالة نهائية واحدة فقط لتبرع الشخص: صرف أو رجوع، مستحيل الاتنين. */
enum class DonationTerminalStatus { PENDING, COMPLETED, REFUNDED, CANCELLED }

/**
 * نموذج القفل الذري المطلوب من الخادم عند النشر، ومحاكاته في الاختبارات.
 * الخادم يطبق نفس القاعدة بتحديث شرطي واحد:
 * findOneAndUpdate({_id, status:"pending"}, {$set:{status:terminal,...}})
 * داخل transaction مع قيد ledger فريد. أول تحديث يكسب، وأي محاولة
 * بعدها ترجع الحالة النهائية نفسها من غير صرف أو رجوع تاني.
 *
 * حد الانتهاء صارم: إتمام مؤكد قبل expires_at يصرف للمستلم، وإتمام
 * عند expires_at أو بعده يرجع للمتبرع. وقت الخادم هو المرجع، مش ساعة
 * موبايل المستخدم.
 */
class DonationSettlementGate(
    val donationId: String,
    val expiresAtMs: Long,
) {
    private var status = DonationTerminalStatus.PENDING
    private var terminalKey: String? = null
    private var payoutCount = 0
    private var refundCount = 0

    @Synchronized
    fun completeReading(
        serverNowMs: Long,
        idempotencyKey: String,
    ): DonationTerminalStatus {
        if (status != DonationTerminalStatus.PENDING) return status
        return claimLocked(
            if (serverNowMs < expiresAtMs) {
                DonationTerminalStatus.COMPLETED
            } else {
                DonationTerminalStatus.REFUNDED
            },
            idempotencyKey,
        )
    }

    @Synchronized
    fun expire(
        serverNowMs: Long,
        idempotencyKey: String,
    ): DonationTerminalStatus {
        if (status != DonationTerminalStatus.PENDING) return status
        if (serverNowMs < expiresAtMs) return status
        return claimLocked(DonationTerminalStatus.REFUNDED, idempotencyKey)
    }

    @Synchronized
    fun adminCancel(idempotencyKey: String): DonationTerminalStatus {
        if (status != DonationTerminalStatus.PENDING) return status
        return claimLocked(DonationTerminalStatus.CANCELLED, idempotencyKey)
    }

    private fun claimLocked(
        terminal: DonationTerminalStatus,
        idempotencyKey: String,
    ): DonationTerminalStatus {
        check(status == DonationTerminalStatus.PENDING)
        status = terminal
        terminalKey = idempotencyKey
        when (terminal) {
            DonationTerminalStatus.COMPLETED -> payoutCount++
            DonationTerminalStatus.REFUNDED,
            DonationTerminalStatus.CANCELLED -> refundCount++
            DonationTerminalStatus.PENDING -> Unit
        }
        check(payoutCount + refundCount == 1)
        return status
    }

    @Synchronized fun status(): DonationTerminalStatus = status
    @Synchronized fun payoutCount(): Int = payoutCount
    @Synchronized fun refundCount(): Int = refundCount
    @Synchronized fun terminalKey(): String? = terminalKey
}
