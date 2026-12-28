package com.iqra.app.ui

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * مكافآت الترتيب (تجريبي 1.0.73 بأمر أحمد):
 * تحكم كامل من خانة «الترتيب» في الأدمن: تشغيل/تعطيل، نسبة
 * إجمالية من جواهر الفترة، أي عدد فائزين يكتبه الأدمن، ونسبة
 * كل مركز. الافتراضي شغال و0.10% وأول 3 بنسب 50/30/20.
 */
data class LeaderboardRewardConfig(
    val enabled: Boolean = true,
    val totalPercent: Double = 0.10,
    val winnerCount: Int = 3,
    val shares: List<Double> = listOf(50.0, 30.0, 20.0),
) {
    fun normalized(): LeaderboardRewardConfig {
        // أي عدد موجب يكتبه الأدمن. السقف التقني الواسع ده بس
        // لحماية الذاكرة والخادم من رقم مستحيل، مش اختيار 3/5/10.
        val count = winnerCount.coerceIn(1, MAX_WINNER_COUNT)
        val candidate = List(count) { i ->
            shares.getOrNull(i)?.takeIf { it.isFinite() && it >= 0.0 }
        }
        val sum = candidate.filterNotNull().sum()
        // النسب الصالحة لازم تكون بعدد الفائزين ومجموعها 100%.
        // أي نقص/زيادة/قيمة فاسدة ترجع لتوزيع افتراضي لنفس العدد،
        // فالمجموع لا يزيد عن الصندوق أبدًا.
        val fixed = if (candidate.all { it != null } &&
            kotlin.math.abs(sum - 100.0) < 0.000001) {
            candidate.filterNotNull()
        } else defaultShares(count)
        return copy(
            totalPercent = totalPercent.takeIf { it.isFinite() }
                ?.coerceIn(0.0, 100.0) ?: 0.10,
            winnerCount = count,
            shares = fixed,
        )
    }

    fun toJson(): JSONObject = normalized().let { cfg ->
        JSONObject()
            .put("leaderboard_rewards_enabled", cfg.enabled)
            .put("leaderboard_reward_total_percent", cfg.totalPercent)
            .put("leaderboard_reward_winner_count", cfg.winnerCount)
            .put(
                "leaderboard_reward_shares",
                JSONArray().also { arr -> cfg.shares.forEach { arr.put(it) } },
            )
    }

    companion object {
        const val MAX_WINNER_COUNT = 100_000

        /**
         * توزيع افتراضي لأي عدد: 3 و5 و10 بنفس النسب المعتمدة،
         * وأي عدد تاني أوزان متناقصة بسلاسة مجموعها 100% بالظبط
         * في حدود دقة العرض، وآخر مركز ياخد باقي التقريب.
         */
        fun defaultShares(count: Int): List<Double> {
            val n = count.coerceIn(1, MAX_WINNER_COUNT)
            return when (n) {
                1 -> listOf(100.0)
                2 -> listOf(60.0, 40.0)
                3 -> listOf(50.0, 30.0, 20.0)
                5 -> listOf(40.0, 25.0, 15.0, 10.0, 10.0)
                10 -> listOf(30.0, 20.0, 15.0, 10.0, 7.0, 5.0, 4.0, 4.0, 3.0, 2.0)
                else -> {
                    // وزن المركز يقل تدريجيًا، فالأول ياخد أكتر من
                    // الأخير حتى مع آلاف الفائزين، من غير صفر مبكر.
                    val weights = List(n) { i -> 1.0 / kotlin.math.sqrt(i + 1.0) }
                    val totalWeight = weights.sum()
                    val shares = weights.map { it * 100.0 / totalWeight }
                        .toMutableList()
                    shares[n - 1] += 100.0 - shares.sum()
                    shares
                }
            }
        }

        fun fromJson(obj: JSONObject?): LeaderboardRewardConfig? {
            if (obj == null) return null
            val hasAny = obj.has("leaderboard_rewards_enabled") ||
                obj.has("leaderboard_reward_enabled") ||
                obj.has("leaderboard_reward_total_percent") ||
                obj.has("leaderboard_reward_winner_count") ||
                obj.has("leaderboard_reward_shares")
            if (!hasAny) return null
            val count = obj.optInt("leaderboard_reward_winner_count", 3)
                .coerceIn(1, MAX_WINNER_COUNT)
            val arr = obj.optJSONArray("leaderboard_reward_shares")
            val shares = if (arr == null) {
                defaultShares(count)
            } else {
                List(arr.length()) { arr.optDouble(it, 0.0) }
            }
            return LeaderboardRewardConfig(
                enabled = when {
                    obj.has("leaderboard_rewards_enabled") ->
                        obj.optBoolean("leaderboard_rewards_enabled", true)
                    obj.has("leaderboard_reward_enabled") ->
                        obj.optBoolean("leaderboard_reward_enabled", true)
                    else -> true
                },
                totalPercent = obj.optDouble(
                    "leaderboard_reward_total_percent", 0.10,
                ),
                winnerCount = count,
                shares = shares,
            ).normalized()
        }
    }
}

/** إجمالي صندوق مكافأة الفترة بالجواهر الصحيحة. */
fun leaderboardRewardPool(totalPeriodGems: Long, config: LeaderboardRewardConfig): Long {
    if (totalPeriodGems <= 0) return 0
    val cfg = config.normalized()
    if (!cfg.enabled) return 0
    // حساب عشري دقيق بلا كسور ثنائية: 0.10% من مليون = 1000 بالظبط
    return BigDecimal.valueOf(totalPeriodGems)
        .multiply(BigDecimal.valueOf(cfg.totalPercent))
        .divide(BigDecimal(100))
        .setScale(0, RoundingMode.FLOOR)
        .toLong().coerceAtLeast(0)
}

/**
 * مكافأة كل مركز بالجواهر الصحيحة. الباقي من التقريب يتوزع
 * جوهرة جوهرة على أكبر كسر، ولو تساوى الكسر فالمركز الأسبق،
 * فالمجموع لا يزيد عن الصندوق أبدًا.
 */
fun leaderboardRewards(
    totalPeriodGems: Long,
    config: LeaderboardRewardConfig,
): List<Long> = leaderboardRewardsFromPool(
    leaderboardRewardPool(totalPeriodGems, config), config,
)

fun leaderboardRewardsFromPool(
    poolGems: Long,
    config: LeaderboardRewardConfig,
): List<Long> {
    val cfg = config.normalized()
    if (!cfg.enabled) return List(cfg.winnerCount) { 0L }
    val pool = poolGems.coerceAtLeast(0)
    if (pool <= 0) return List(cfg.winnerCount) { 0L }
    val exact = cfg.shares.map {
        BigDecimal.valueOf(pool).multiply(BigDecimal.valueOf(it))
            .divide(BigDecimal(100))
    }
    val rewards = exact.map {
        it.setScale(0, RoundingMode.FLOOR).toLong()
    }.toMutableList()
    // مجموع النسب 100%، فالباقي دايمًا أقل من عدد الفائزين؛
    // جوهرة واحدة لكل مركز بأكبر كسر، والأسبق عند تساوي الكسر.
    var remainder = (pool - rewards.sum()).coerceAtLeast(0)
    val order = exact.indices.sortedWith(
        compareByDescending<Int> {
            exact[it].subtract(
                exact[it].setScale(0, RoundingMode.FLOOR))
        }.thenBy { it }
    )
    for (idx in order) {
        if (remainder <= 0) break
        rewards[idx] += 1
        remainder -= 1
    }
    return rewards
}

/**
 * نهاية الفترة الحالية بتوقيت مصر:
 * اليومي 12 بالليل، الأسبوعي الجمعة للخميس (ينتهي الجمعة
 * 12 بالليل)، الشهري من يوم 1 لآخر الشهر (ينتهي يوم 1 اللي بعده).
 */
fun leaderboardPeriodEndMillis(
    period: String,
    nowMillis: Long,
    dailyResetHourCairo: Int = 0,
): Long {
    val cairo = TimeZone.getTimeZone("Africa/Cairo")
    val cal = Calendar.getInstance(cairo).apply { timeInMillis = nowMillis }
    cal.set(
        Calendar.HOUR_OF_DAY,
        if (period == "daily") dailyResetHourCairo.coerceIn(0, 23) else 0,
    )
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    when (period) {
        "weekly" -> {
            // Calendar.FRIDAY بداية الأسبوع عند أحمد
            var add = (Calendar.FRIDAY - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7
            if (add == 0) add = 7
            cal.add(Calendar.DAY_OF_YEAR, add)
        }
        "monthly" -> {
            cal.set(Calendar.DAY_OF_MONTH, 1)
            cal.add(Calendar.MONTH, 1)
        }
        else -> if (cal.timeInMillis <= nowMillis) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
    }
    return cal.timeInMillis
}

/** بداية الفترة الحالية بتوقيت مصر، بنفس حدود النهاية فوق. */
fun leaderboardPeriodStartMillis(
    period: String,
    nowMillis: Long,
    dailyResetHourCairo: Int = 0,
): Long {
    val end = leaderboardPeriodEndMillis(
        period, nowMillis, dailyResetHourCairo)
    val cairo = TimeZone.getTimeZone("Africa/Cairo")
    val cal = Calendar.getInstance(cairo).apply { timeInMillis = end }
    when (period) {
        "weekly" -> cal.add(Calendar.DAY_OF_YEAR, -7)
        "monthly" -> cal.add(Calendar.MONTH, -1)
        else -> cal.add(Calendar.DAY_OF_YEAR, -1)
    }
    return cal.timeInMillis
}

/** عدّاد متبقي ديناميكي بلا أصفار: الوحدة الصفر ما تظهرش خالص. */
fun leaderboardCountdownText(
    period: String,
    nowMillis: Long,
    dailyResetHourCairo: Int = 0,
): String {
    val end = leaderboardPeriodEndMillis(
        period, nowMillis, dailyResetHourCairo)
    var seconds = ((end - nowMillis) / 1000).coerceAtLeast(0)
    if (seconds == 0L) return "المكافأة بتتحسب دلوقتي"
    val days = seconds / 86_400; seconds %= 86_400
    val hours = seconds / 3_600; seconds %= 3_600
    val minutes = seconds / 60
    fun unit(value: Long, one: String, two: String, few: String, many: String): String? =
        when {
            value <= 0 -> null
            value == 1L -> one
            value == 2L -> two
            value in 3..10 -> "$value $few"
            else -> "$value $many"
        }
    val parts = listOfNotNull(
        unit(days, "يوم", "يومين", "أيام", "يوم"),
        unit(hours, "ساعة", "ساعتين", "ساعات", "ساعة"),
        unit(minutes, "دقيقة", "دقيقتين", "دقائق", "دقيقة"),
    )
    if (parts.isEmpty()) return "الوقت المتبقي: أقل من دقيقة"
    return "الوقت المتبقي: " + parts.joinToString(" و")
}
