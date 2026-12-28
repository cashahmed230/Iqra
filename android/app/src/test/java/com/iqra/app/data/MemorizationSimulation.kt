package com.iqra.app.data

import org.json.JSONObject

/** محاكاة حفظ ومراجعة: نطاقات وتقدم وتلميحات وانتهاء شهر. */
object MemorizationSimulation {
    private var checks = 0

    private fun check(condition: Boolean, name: String) {
        checks++
        check(condition) { "FAILED: $name" }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val single = MemorizationSelection(
            mode = MemorizationMode.MEMORIZE,
            fromSurah = 112,
            toSurah = 112,
            fromAyah = 4,
            toAyah = 2,
            repetitions = 3,
        ).normalized()
        check(single.fromAyah == 2 && single.toAyah == 4,
            "single surah ayah range ordered")
        check(single.refs() == listOf(112 to 2, 112 to 3, 112 to 4),
            "single surah refs exact")

        val clamped = MemorizationSelection(
            mode = MemorizationMode.MEMORIZE,
            fromSurah = 2,
            toSurah = 2,
            fromAyah = 0,
            toAyah = 999,
            repetitions = 0,
        ).normalized()
        check(clamped.fromAyah == 1 && clamped.toAyah == 286,
            "ayah range clamped to surah")
        check(clamped.repetitions == 1, "repetitions minimum one")
        check(
            MemorizationSelection(repetitions = 999).normalized()
                .repetitions == MemorizationSelection.MAX_REPETITIONS,
            "repetitions maximum",
        )

        val multi = MemorizationSelection(
            mode = MemorizationMode.MEMORIZE,
            fromSurah = 114,
            toSurah = 112,
            fromAyah = 3,
            toAyah = 5,
            repetitions = 2,
        ).normalized()
        check(multi.fromSurah == 112 && multi.toSurah == 114,
            "multi surah ordered")
        check(multi.fromAyah == 1 && multi.toAyah == 6,
            "multi surah whole surahs")
        check(multi.refs().size == 4 + 5 + 6,
            "multi surah ref count")
        check(multi.refs().first() == 112 to 1 &&
            multi.refs().last() == 114 to 6,
            "multi surah first and last")

        val review = MemorizationSelection(
            mode = MemorizationMode.REVIEW,
            fromSurah = 112,
            toSurah = 112,
            fromAyah = 3,
            toAyah = 4,
            repetitions = 5,
        ).normalized()
        check(review.fromAyah == 1 && review.toAyah == 4,
            "review ignores ayah choice")
        check(review.refs().size == 4, "review whole surah")

        check(
            memorizationProgressPercent(
                completedRounds = 0,
                wordsBeforeCurrent = 0,
                currentWord = 0,
                wordsPerRound = 20,
                repetitions = 3,
            ) == 0,
            "progress zero",
        )
        check(
            memorizationProgressPercent(
                completedRounds = 1,
                wordsBeforeCurrent = 10,
                currentWord = 0,
                wordsPerRound = 20,
                repetitions = 3,
            ) == 50,
            "progress includes repetitions",
        )
        check(
            memorizationProgressPercent(
                completedRounds = 3,
                wordsBeforeCurrent = 20,
                currentWord = 0,
                wordsPerRound = 20,
                repetitions = 3,
            ) == 100,
            "progress complete",
        )
        check(
            memorizationProgressPercent(0, 0, 0, 0, 3) == 0,
            "progress empty safe",
        )

        val now = 1_800_000_000_000L
        val log = MemorizationSessionLog(
            id = "session-1",
            username = "user@example.com",
            email = "user@example.com",
            displayName = "مستخدم",
            selection = single,
            repetitionsCompleted = 2,
            startedAtMs = now - 120_000,
            endedAtMs = now,
            durationMs = 120_000,
            completed = false,
            actualStartSurah = 112,
            actualStartAyah = 2,
            stoppedSurah = 112,
            stoppedAyah = 3,
            stoppedWord = 2,
            hintCounts = mapOf(
                "112:2" to 2,
                "112:3" to 5,
                "bad" to 9,
            ),
        ).normalized()
        check(log.hintTotal == 7, "hint total cleaned")
        check(log.mostHintAyah == ("112:3" to 5),
            "most hint ayah")
        val parsed = MemorizationSessionLog.fromJson(log.toJson())
        check(parsed != null && parsed.id == log.id &&
            parsed.selection == log.selection &&
            parsed.hintCounts == log.hintCounts &&
            parsed.hasExactPosition &&
            parsed.actualStartSurah == 112 &&
            parsed.actualStartAyah == 2 &&
            parsed.stoppedSurah == 112 &&
            parsed.stoppedAyah == 3 && parsed.stoppedWord == 2,
            "log exact start stop json round trip")

        val reviewLog = log.copy(
            id = "session-review",
            selection = review,
            hintCounts = mapOf("112:1" to 3),
        ).normalized()
        check(reviewLog.hintTotal == 0,
            "review hints always zero")


        // اختيارات وعداد وموضع كل وضع محفوظة لوحدها.
        val memorizeCheckpoint = MemorizationCheckpoint(
            selection = single,
            singleSurah = true,
            completedRounds = 1,
            currentSurah = 112,
            currentAyah = 3,
            currentWord = 2,
            doneKeys = setOf("112:2", "999:1"),
        ).normalized()
        check(memorizeCheckpoint.hasProgress &&
            memorizeCheckpoint.doneKeys == setOf("112:2"),
            "checkpoint progress cleaned")
        val reviewCheckpoint = MemorizationCheckpoint(
            selection = review,
            singleSurah = true,
            completedRounds = 2,
            currentSurah = 112,
            currentAyah = 4,
            currentWord = 1,
        )
        val prefs = MemorizationPreferences()
            .withCheckpoint(memorizeCheckpoint)
            .withCheckpoint(reviewCheckpoint)
        val parsedPrefs = MemorizationPreferences.fromJson(prefs.toJson())
        check(parsedPrefs.lastMode == MemorizationMode.REVIEW &&
            parsedPrefs.memorize == memorizeCheckpoint &&
            parsedPrefs.review == reviewCheckpoint.normalized(),
            "memorize review preferences persist separately")
        val changed = memorizeCheckpoint.resetFor(
            single.copy(fromAyah = 3, repetitions = 5), true,
        )
        check(changed.completedRounds == 0 &&
            changed.currentAyah == 3 && changed.currentWord == 0 &&
            !changed.hasProgress,
            "changing choice resets counter and position")

        val old = log.copy(
            id = "old",
            startedAtMs = now - MemorizationSessionLog.RETENTION_MS - 2_000,
            endedAtMs = now - MemorizationSessionLog.RETENTION_MS - 1_000,
        )
        val pruned = MemorizationSessionLog.prune(
            listOf(old, log, log), nowMs = now,
        )
        check(pruned.map { it.id } == listOf("session-1"),
            "month expiry and duplicate removal")

        val cfg = MemorizationConfig.fromJson(
            JSONObject().put("memorization_enabled", false)
        )
        check(cfg != null && !cfg.enabled, "admin disable config")
        check(MemorizationConfig().enabled, "enabled by default")

        println("MemorizationSimulation OK: $checks checks")
    }
}
