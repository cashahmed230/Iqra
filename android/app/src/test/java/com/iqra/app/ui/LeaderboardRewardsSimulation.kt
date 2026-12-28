package com.iqra.app.ui

import java.util.Calendar
import java.util.TimeZone

/** محاكاة مكافآت الترتيب: حساب وتصفير وعدّاد بلا أصفار. */
object LeaderboardRewardsSimulation {
    private var checks = 0
    private fun check(condition: Boolean, name: String) {
        checks++
        check(condition) { "FAILED: $name" }
    }

    private fun cairoMillis(
        year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0,
        second: Int = 0,
    ): Long = Calendar.getInstance(TimeZone.getTimeZone("Africa/Cairo")).apply {
        set(year, month - 1, day, hour, minute, second)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @JvmStatic
    fun main(args: Array<String>) {
        val cfg = LeaderboardRewardConfig()
        check(leaderboardRewardPool(1_000_000, cfg) == 1_000L, "0.10% pool")
        check(
            leaderboardRewards(1_000_000, cfg) == listOf(500L, 300L, 200L),
            "50/30/20 split",
        )
        check(
            leaderboardRewardsFromPool(101, cfg) == listOf(51L, 30L, 20L),
            "remainder to largest fraction",
        )
        val five = LeaderboardRewardConfig(
            totalPercent = 0.25, winnerCount = 5,
            shares = LeaderboardRewardConfig.defaultShares(5),
        )
        check(leaderboardRewards(400_000, five).sum() == 1_000L, "five winners sum")
        val ten = LeaderboardRewardConfig(
            winnerCount = 10,
            shares = LeaderboardRewardConfig.defaultShares(10),
        )
        check(ten.shares.sum() == 100.0, "ten shares sum 100")

        // أي عدد فائزين براحة الأدمن، مش 3/5/10 بس.
        listOf(1, 2, 4, 7, 25, 100, 10_000, 100_000).forEach { count ->
            val arbitrary = LeaderboardRewardConfig(
                totalPercent = 1.25,
                winnerCount = count,
                shares = LeaderboardRewardConfig.defaultShares(count),
            ).normalized()
            check(arbitrary.winnerCount == count, "arbitrary winners $count")
            check(
                kotlin.math.abs(arbitrary.shares.sum() - 100.0) < 0.000001,
                "arbitrary shares sum $count",
            )
            val rewards = leaderboardRewards(8_000_000, arbitrary)
            check(rewards.size == count, "arbitrary rewards size $count")
            check(rewards.sum() == 100_000L, "arbitrary rewards sum $count")
        }
        val flexible = LeaderboardRewardConfig(
            totalPercent = 2.5,
            winnerCount = 4,
            shares = listOf(10.0, 20.0, 30.0, 40.0),
        )
        check(
            leaderboardRewards(1_000_000, flexible) ==
                listOf(2_500L, 5_000L, 7_500L, 10_000L),
            "flexible custom shares",
        )
        val disabled = cfg.copy(enabled = false)
        check(leaderboardRewardPool(1_000_000, disabled) == 0L,
            "disabled pool zero")
        check(
            leaderboardRewardsFromPool(1_000, disabled) ==
                listOf(0L, 0L, 0L),
            "disabled rewards zero",
        )
        val roundTrip = LeaderboardRewardConfig.fromJson(
            LeaderboardRewardConfig(
                enabled = false,
                totalPercent = 0.75,
                winnerCount = 7,
                shares = listOf(40.0, 20.0, 15.0, 10.0, 7.0, 5.0, 3.0),
            ).toJson(),
        )
        check(
            roundTrip?.enabled == false &&
                roundTrip.winnerCount == 7 &&
                roundTrip.totalPercent == 0.75,
            "enabled arbitrary config JSON round trip",
        )

        // 2026-12-26 سبت: اليومي ينتهي الأحد 00:00، الأسبوعي
        // الجمعة 2027-01-01، الشهري 2027-01-01 بتوقيت مصر.
        val now = cairoMillis(2026, 12, 26, 12)
        check(
            leaderboardPeriodEndMillis("daily", now) ==
                cairoMillis(2026, 12, 27),
            "daily midnight Cairo",
        )
        check(
            leaderboardPeriodEndMillis("weekly", now) ==
                cairoMillis(2027, 1, 1),
            "weekly Friday to Thursday",
        )
        check(
            leaderboardPeriodEndMillis("monthly", now) ==
                cairoMillis(2027, 1, 1),
            "monthly first to month end",
        )
        val oneHour = leaderboardCountdownText(
            "daily", cairoMillis(2026, 12, 26, 23),
        )
        check(
            oneHour == "الوقت المتبقي: ساعة",
            "exact remaining label, no seconds",
        )
        val underMinute = leaderboardCountdownText(
            "daily", cairoMillis(2026, 12, 26, 23, 59, 30),
        )
        check(
            underMinute == "الوقت المتبقي: أقل من دقيقة",
            "under minute without seconds",
        )
        val weeklyCountdown = leaderboardCountdownText("weekly", now)
        check(
            weeklyCountdown.startsWith("الوقت المتبقي: ") &&
                !weeklyCountdown.contains("ثان"),
            "weekly days hours minutes only",
        )
        // حدود دقيقة: الصندوق أرضية، والمجموع يساوي الصندوق دايمًا
        check(leaderboardRewardPool(999, cfg) == 0L, "edge pool 999")
        check(leaderboardRewards(1_000, cfg) == listOf(1L, 0L, 0L),
            "edge pool 1")
        check(
            leaderboardRewardsFromPool(2, cfg) == listOf(1L, 1L, 0L),
            "edge pool 2 remainder",
        )
        check(
            leaderboardRewardsFromPool(3, cfg) == listOf(1L, 1L, 1L),
            "edge pool 3 remainder",
        )
        check(
            leaderboardRewardPool(999_999_999_999L, cfg) == 999_999_999L,
            "huge exact floor",
        )
        val invalid = LeaderboardRewardConfig(
            totalPercent = 250.0, shares = listOf(10.0, 10.0, 10.0),
        ).normalized()
        check(invalid.totalPercent == 100.0, "percent capped")
        check(invalid.shares == listOf(50.0, 30.0, 20.0),
            "invalid shares default")
        check(
            leaderboardRewardsFromPool(101, invalid).sum() == 101L,
            "rewards sum equals pool",
        )
        println("LeaderboardRewardsSimulation OK: $checks checks")
    }
}
