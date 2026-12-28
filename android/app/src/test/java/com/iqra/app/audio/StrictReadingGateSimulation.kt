package com.iqra.app.audio

/**
 * محاكاة منطق البوابة بلا JUnit (غير متاح في مستودع البناء المحلي).
 * تُجمّع وتُشغّل يدويًا بـKotlin compiler؛ أي فشل يرمي AssertionError.
 *
 * السلوك المعتمد الحالي:
 * - دفعة قوية متصلة تمشي فورًا مع القارئ السريع.
 * - دفعة ضعيفة كبيرة تنتظر تأكيدًا أو مهلة قصيرة.
 * - spanHold لا يتحرر بالمهلة ولا بالإيقاف؛ لازم حدث مؤكد لاحق.
 * - Checker لا يرجع بالمؤشر ولا يبطل إتمامًا أُعلن؛ المؤكد عالي
 *   الثقة قبل عبور الآية يحجز الإتمام مؤقتًا فقط.
 * - withdrawn لا يرجع بالتقدم للخلف.
 */
private fun check(cond: Boolean, msg: String) {
    if (!cond) throw AssertionError(msg)
    println("PASS: $msg")
}

private fun specs() = listOf(
    GateAyah(1, 1, 4),
    GateAyah(1, 2, 4),
    GateAyah(1, 3, 10),
    GateAyah(2, 1, 3),
)

private fun pos(
    timeMs: Long,
    end: GateWord,
    spanStart: GateWord,
    state: String = "locked",
    withdrawn: List<GateWord> = emptyList(),
    confidence: Double = 1.0,
    per: Double = 0.0,
    spanHold: Boolean = false,
) = GatePosition(
    timeMs = timeMs,
    state = state,
    expected = end,
    candidate = GateCandidate(end, spanStart, end, confidence, per),
    withdrawn = withdrawn,
    spanHold = spanHold,
)

fun main() {
    // 1) قفز: أول كلمة ثم آخر كلمة = صفر تقدم وصفر إتمام.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        var d = gate.onPosition(pos(600, GateWord(1, 1, 1), GateWord(1, 1, 1)))
        check(gate.acceptedWords == 1 && d.completed.isEmpty(), "first word accepted")
        d = gate.onPosition(pos(1200, GateWord(1, 1, 4), GateWord(1, 1, 4)))
        check(
            d.rejectedJump && gate.acceptedWords == 1 && d.completed.isEmpty(),
            "jump first->last: zero progress, zero completion",
        )
        d = gate.onPosition(pos(1800, GateWord(1, 2, 1), GateWord(1, 2, 1)))
        check(
            d.rejectedJump && gate.currentAyah.ayah == 1 && gate.acceptedWords == 1,
            "jump to next ayah: zero progress",
        )
    }

    // 2) قراءة كاملة بالترتيب، أحداث متجمعة سريعة بمدى مستمر.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        var d = gate.onPosition(pos(900, GateWord(1, 1, 3), GateWord(1, 1, 1)))
        check(
            gate.acceptedWords == 3 && d.completed.isEmpty(),
            "coalesced fast correct span advances immediately",
        )
        d = gate.onPosition(pos(1500, GateWord(1, 2, 2), GateWord(1, 1, 1)))
        check(
            d.completed.map { it.key } == listOf("1:1") &&
                gate.currentAyah.ayah == 2 && gate.acceptedWords == 2,
            "crossing ayah end in order completes it and continues",
        )
        d = gate.onPosition(pos(2600, GateWord(1, 2, 4), GateWord(1, 1, 1)))
        check(
            d.completed.map { it.key } == listOf("1:2") &&
                gate.currentAyah.ayah == 3,
            "second ayah completes in order",
        )
    }

    // 3) دفعة آية كاملة قوية ومتصلة تمشي فورًا مع القارئ السريع.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 3, 10))
        val d = gate.onPosition(pos(500, GateWord(1, 3, 10), GateWord(1, 3, 1)))
        check(
            d.completed.map { it.key } == listOf("1:3"),
            "strong connected full-ayah burst completes immediately",
        )
    }

    // 4) دفعة كبيرة ضعيفة الجودة تنتظر، وتتحرر بالمهلة القصيرة.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 3, 10))
        var d = gate.onPosition(
            pos(
                500, GateWord(1, 3, 10), GateWord(1, 3, 1),
                confidence = 0.60, per = 0.40,
            )
        )
        check(
            gate.acceptedWords == 0 && d.completed.isEmpty(),
            "weak large burst waits for confirmation",
        )
        d = gate.tick(System.currentTimeMillis() + 100)
        check(d.completed.isEmpty(), "weak burst not released before timeout")
        d = gate.tick(System.currentTimeMillis() + 500)
        check(
            d.completed.map { it.key } == listOf("1:3"),
            "weak burst released by short timeout",
        )
    }

    // 5) spanHold لا يتحرر بالمهلة ولا عند الإيقاف؛ حدث مؤكد يحرره.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 3, 10))
        var d = gate.onPosition(
            pos(500, GateWord(1, 3, 10), GateWord(1, 3, 1), spanHold = true)
        )
        check(
            gate.acceptedWords == 0 && d.completed.isEmpty(),
            "spanHold burst gives zero progress",
        )
        d = gate.tick(System.currentTimeMillis() + 10_000)
        check(
            gate.acceptedWords == 0 && d.completed.isEmpty(),
            "spanHold is not released by tick",
        )
        d = gate.finish()
        check(
            gate.acceptedWords == 0 && d.completed.isEmpty(),
            "spanHold is not released by finish",
        )
        Thread.sleep(90)
        d = gate.onPosition(pos(3200, GateWord(1, 3, 10), GateWord(1, 3, 1)))
        check(
            d.completed.map { it.key } == listOf("1:3"),
            "confirming locked event releases spanHold",
        )
    }

    // 6) Checker بعد إتمام مُعلن لا يرجع بالمؤشر ولا يبطل الإتمام.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        val d = gate.onPosition(pos(1200, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        check(d.completed.map { it.key } == listOf("1:1"), "ayah completes first")
        val checker = gate.onChecker(
            GateChecker(
                "e1", "confirmed", "wrong_word", GateWord(1, 1, 3),
                due = true, confidence = 0.95,
            )
        )
        check(
            checker.resetAyah == null && checker.invalidated.isEmpty() &&
                gate.currentAyah.ayah == 2,
            "checker after announced completion does not reset or invalidate",
        )
    }

    // 7) شبهة وحدها لا تحجز إتمامًا عبره المؤشر ولا ترجع به.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        gate.onPosition(pos(800, GateWord(1, 1, 2), GateWord(1, 1, 1)))
        var d = gate.onChecker(
            GateChecker(
                "s1", "suspected", "omitted_word", GateWord(1, 1, 2),
                due = true,
            )
        )
        check(
            d.resetAyah == null && gate.acceptedWords == 2,
            "single suspicion does not reset ayah",
        )
        d = gate.onPosition(pos(1600, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        check(
            d.completed.map { it.key } == listOf("1:1"),
            "suspicion alone does not hold completion",
        )
    }

    // 8) مؤكد عالي الثقة قبل عبور الآية يحجز الإتمام مؤقتًا،
    // ويتحرر بالحسم أو انتهاء المهلة، من غير رجوع بالمؤشر.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        gate.onPosition(pos(800, GateWord(1, 1, 2), GateWord(1, 1, 1)))
        gate.onChecker(
            GateChecker(
                "c1", "confirmed", "wrong_word", GateWord(1, 1, 2),
                due = true, confidence = 0.95,
            )
        )
        var d = gate.onPosition(pos(1600, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        check(
            d.completed.isEmpty() && gate.currentAyah.ayah == 2,
            "high-confidence confirmed checker holds completion without rollback",
        )
        d = gate.onChecker(
            GateChecker(
                "c1", "resolved", "wrong_word", GateWord(1, 1, 2),
                due = true, confidence = 0.95,
            )
        )
        check(
            d.completed.map { it.key } == listOf("1:1"),
            "resolved checker releases held completion",
        )

        val gate2 = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        gate2.onPosition(pos(800, GateWord(1, 1, 2), GateWord(1, 1, 1)))
        gate2.onChecker(
            GateChecker(
                "c2", "confirmed", "skipped_passage", GateWord(1, 1, 2),
                due = true, confidence = 0.95,
            )
        )
        gate2.onPosition(pos(1600, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        val released = gate2.tick(System.currentTimeMillis() + 5_100)
        check(
            released.completed.map { it.key } == listOf("1:1"),
            "stale confirmed checker expires and releases completion",
        )
    }

    // 9) تجويد/تشكيل/غنة/مد لا يمنع؛ بديل حرف مؤكد قبل العبور
    // يحجز الإتمام مؤقتًا ولا يعيد الآية من أولها.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        for ((i, cls) in listOf(
            "short_vowel", "missing_shadda", "madd_natural", "ghunna", "added_word",
        ).withIndex()) {
            val d = gate.onChecker(
                GateChecker("t$i", "confirmed", cls, GateWord(1, 1, 1), due = true)
            )
            check(d.resetAyah == null, "non-letter class $cls does not block")
        }
        gate.onPosition(pos(900, GateWord(1, 1, 2), GateWord(1, 1, 1)))
        gate.onChecker(
            GateChecker(
                "c3", "confirmed", "consonant_qaf_kaf", GateWord(1, 1, 2),
                due = true, confidence = 0.95,
            )
        )
        val d = gate.onPosition(pos(1500, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        check(
            d.completed.isEmpty() && d.resetAyah == null &&
                gate.currentAyah.ayah == 2,
            "confirmed consonant holds completion without resetting ayah",
        )
    }

    // 10) lost صفر تقدم، وwithdrawn لا يرجع بالتقدم للخلف.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        var d = gate.onPosition(
            pos(600, GateWord(1, 1, 4), GateWord(1, 1, 1), state = "lost")
        )
        check(
            gate.acceptedWords == 0 && d.completed.isEmpty(),
            "lost position gives zero progress",
        )
        gate.onPosition(pos(1200, GateWord(1, 1, 3), GateWord(1, 1, 1)))
        d = gate.onPosition(
            pos(
                1500, GateWord(1, 1, 2), GateWord(1, 1, 1),
                withdrawn = listOf(GateWord(1, 1, 3)),
            )
        )
        check(gate.acceptedWords == 3, "withdrawn does not roll progress back")
    }

    // 11) تخطي عبارة كاملة مع expected متجمد عندها: صفر تقدم.
    run {
        val baqara = listOf(GateAyah(2, 4, 12), GateAyah(2, 5, 5))
        val gate = StrictReadingGate(baqara, GateAyah(2, 4, 12))
        gate.onPosition(pos(4000, GateWord(2, 4, 8), GateWord(2, 4, 1)))
        check(gate.acceptedWords == 8, "read in order up to skipped phrase")
        val jump = GatePosition(
            timeMs = 8000, state = "locked",
            expected = GateWord(2, 4, 9),
            candidate = GateCandidate(
                GateWord(2, 5, 5), GateWord(2, 4, 1), GateWord(2, 5, 5),
            ),
        )
        var d = gate.onPosition(jump)
        check(
            d.rejectedJump && gate.acceptedWords == 8 &&
                gate.currentAyah.ayah == 4 && d.completed.isEmpty(),
            "skipping a whole phrase: zero progress, zero completion",
        )
        d = gate.onPosition(
            jump.copy(spanHold = true, expected = GateWord(2, 5, 5))
        )
        check(
            gate.acceptedWords == 8 && d.completed.isEmpty(),
            "spanHold jump gives zero progress",
        )
        d = gate.onPosition(pos(11000, GateWord(2, 4, 12), GateWord(2, 4, 1)))
        check(
            d.completed.map { it.key } == listOf("2:4"),
            "saying skipped phrase in order completes the ayah",
        )
    }

    // 12) دفعة ضعيفة معلقة تتحسم عند الإيقاف، لا تضيع آخر آية.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        var d = gate.onPosition(
            pos(
                1000, GateWord(1, 1, 4), GateWord(1, 1, 1),
                confidence = 0.60, per = 0.40,
            )
        )
        // أربع كلمات فقط لا تحتاج تأكيد دفعة كبيرة، فتكمل فورًا.
        check(
            d.completed.map { it.key } == listOf("1:1"),
            "small connected advance completes immediately",
        )

        val gate2 = StrictReadingGate(specs(), GateAyah(1, 3, 10))
        gate2.onPosition(
            pos(
                1000, GateWord(1, 3, 10), GateWord(1, 3, 1),
                confidence = 0.60, per = 0.40,
            )
        )
        d = gate2.finish()
        check(
            d.completed.map { it.key } == listOf("1:3"),
            "weak pending burst is settled on finish",
        )
    }

    println("ALL GATE SIMULATIONS PASSED")
}
