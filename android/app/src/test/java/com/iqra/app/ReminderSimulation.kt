package com.iqra.app

/** محاكاة عبارات التدبر: عشوائي بلا تكرار ورا بعض ومدة آمنة. */
object ReminderSimulation {
    private var checks = 0
    private fun check(condition: Boolean, name: String) {
        checks++
        check(condition) { "FAILED: $name" }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val phrases = Reminder.defaultBootPhrases
        check(phrases.size >= 10, "default phrases")
        val random = java.util.Random(42)
        var last = ""
        repeat(500) {
            val next = Reminder.chooseBootPhrase(phrases, last, random)
            check(next != null && next != last, "no consecutive repeat $it")
            last = next!!
        }
        check(
            Reminder.chooseBootPhrase(listOf("عبارة واحدة"), "عبارة واحدة") == null,
            "single phrase not repeated",
        )
        check(
            Reminder.chooseBootPhrase(emptyList(), "") == null,
            "empty phrases",
        )
        check(
            Reminder.chooseBootPhrase(
                listOf("أ", "أ", "ب"), "أ", java.util.Random(1)) == "ب",
            "duplicates removed before choice",
        )
        check(
            Reminder.bootPhraseIntervalMs(6.0) == 6L * 60 * 60 * 1000,
            "six hours default interval",
        )
        check(
            Reminder.bootPhraseIntervalMs(0.1) == 60L * 60 * 1000,
            "minimum one hour no annoyance",
        )
        check(
            Reminder.bootPhraseIntervalMs(10_000.0) ==
                720L * 60 * 60 * 1000,
            "maximum interval capped",
        )
        println("ReminderSimulation OK: $checks checks")
    }
}
