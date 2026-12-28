package com.iqra.app.data

/** خبرة الليفل من القراءة فقط: أي مصدر تاني رصيد بس. */
object LevelXpSimulation {
    private var checks = 0
    private fun check(condition: Boolean, name: String) {
        checks++
        check(condition) { "FAILED: $name" }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val reader = Me(gems = 9_999, totalGems = 9_999, readingXpGems = 9_999)
        check(reader.level == 0L, "9999 reading xp level 0")
        check(reader.levelProgress == 9_999L, "9999 reading progress")

        val rewarded = reader.copy(
            gems = reader.gems + 50_000,
            totalGems = reader.totalGems + 50_000,
        )
        check(rewarded.effectiveReadingXpGems == 9_999L, "non-reading no xp")
        check(rewarded.level == 0L, "non-reading no level")
        check(rewarded.levelProgress == 9_999L, "non-reading no progress")

        val readOneMore = rewarded.copy(
            gems = rewarded.gems + 1,
            totalGems = rewarded.totalGems + 1,
            readingXpGems = rewarded.effectiveReadingXpGems + 1,
        )
        check(readOneMore.level == 1L, "reading crosses level")
        check(readOneMore.levelProgress == 0L, "reading progress resets")

        val manual = readOneMore.copy(serverLevel = 7)
        check(manual.level == 7L, "manual admin level separate")
        check(manual.effectiveReadingXpGems == 10_000L, "manual level no xp change")

        println("LevelXpSimulation OK: $checks checks")
    }
}
