package com.iqra.app.audio

/**
 * محاكاة منطق البوابة بلا JUnit (غير متاح في مستودع البناء المحلي).
 * تُجمّع وتُشغّل يدويًا بـKotlin compiler؛ أي فشل يرمي AssertionError.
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
) = GatePosition(
    timeMs = timeMs,
    state = state,
    expected = end,
    candidate = GateCandidate(end, spanStart, end),
    withdrawn = withdrawn,
)

fun main() {
    // 1) قفز: أول كلمة ثم آخر كلمة (مدى يبدأ عند آخر كلمة) = صفر تقدم/إتمام
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        var d = gate.onPosition(pos(600, GateWord(1, 1, 1), GateWord(1, 1, 1)))
        check(gate.acceptedWords == 1 && d.completed.isEmpty(), "first word accepted")
        d = gate.onPosition(pos(1200, GateWord(1, 1, 4), GateWord(1, 1, 4)))
        check(d.rejectedJump && gate.acceptedWords == 1 && d.completed.isEmpty(),
            "jump first->last: zero progress, zero completion")
        d = gate.onPosition(pos(1800, GateWord(1, 2, 1), GateWord(1, 2, 1)))
        check(d.rejectedJump && gate.currentAyah.ayah == 1 && gate.acceptedWords == 1,
            "jump to next ayah: zero progress")
    }

    // 2) قراءة كاملة بالترتيب، أحداث متجمعة سريعة بمدى مستمر = إتمام كامل
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        var d = gate.onPosition(pos(900, GateWord(1, 1, 3), GateWord(1, 1, 1)))
        check(gate.acceptedWords == 3 && d.completed.isEmpty(),
            "coalesced fast correct span advances 3 words immediately (1.0.17)")
        d = gate.onPosition(pos(1500, GateWord(1, 2, 2), GateWord(1, 1, 1)))
        check(d.completed.map { it.key } == listOf("1:1") &&
            gate.currentAyah.ayah == 2 && gate.acceptedWords == 2,
            "crossing ayah end in order completes it and continues")
        d = gate.onPosition(pos(2600, GateWord(1, 2, 4), GateWord(1, 1, 1)))
        check(d.completed.map { it.key } == listOf("1:2") && gate.currentAyah.ayah == 3,
            "second ayah completes in order")
    }

    // 3) دفعة آية طويلة مرة واحدة = تعليق كامل بصفر تقدم/جواهر
    // لحد تأكيد لاحق (سلوك 1.0.68 ضد فخ تأخر القراءة السريعة)،
    // مش اعتماد فوري ولا تقليص جزئي.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 3, 10))
        val d = gate.onPosition(pos(500, GateWord(1, 3, 10), GateWord(1, 3, 1)))
        check(gate.acceptedWords == 0 && d.completed.isEmpty(),
            "large full-ayah burst held with zero progress and zero gems")
        Thread.sleep(90)
        val d2 = gate.onPosition(pos(3200, GateWord(1, 3, 10), GateWord(1, 3, 1)))
        check(d2.completed.map { it.key } == listOf("1:3"),
            "confirming event releases held span and completes")
    }

    // 4) كلمة غلط مؤكدة = لا إتمام وإعادة نفس الآية من أولها
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        gate.onPosition(pos(1200, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        gate.onPosition(pos(1400, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        gate.onPosition(pos(1400, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        check(gate.currentAyah.ayah == 2, "provisionally crossed to next ayah")
        val d = gate.onChecker(
            GateChecker("e1", "confirmed", "wrong_word", GateWord(1, 1, 3), due = true)
        )
        check(d.resetAyah?.key == "1:1" && d.invalidated.map { it.key } == listOf("1:1") &&
            gate.currentAyah.ayah == 1 && gate.acceptedWords == 0,
            "confirmed wrong word invalidates completion and resets same ayah")
        gate.onPosition(pos(2400, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        val d2 = gate.onPosition(pos(2600, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        check(d2.completed.map { it.key } == listOf("1:1"),
            "rereading reset ayah in order completes it again")
    }

    // 5) تخطي مؤكد أو شبهة مستحقة أثناء الآية يعيدها فورًا بصريًا
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        gate.onPosition(pos(800, GateWord(1, 1, 2), GateWord(1, 1, 1)))
        var d = gate.onChecker(
            GateChecker("s1", "suspected", "omitted_word", GateWord(1, 1, 2), due = true)
        )
        check(d.resetAyah == null && gate.acceptedWords == 2,
            "single due suspicion does not reset ayah reader is still in")
        d = gate.onPosition(pos(1600, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        check(d.completed.isEmpty(),
            "crossing with due suspicion holds completion, zero gems yet")
        d = gate.onChecker(
            GateChecker("s2", "suspected", "omitted_word", GateWord(1, 1, 2), due = true)
        )
        check(d.resetAyah?.key == "1:1" && gate.acceptedWords == 0,
            "second confirming suspicion resets same ayah")
        gate.onPosition(pos(2400, GateWord(1, 1, 2), GateWord(1, 1, 1)))
        d = gate.onPosition(pos(3000, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        check(d.completed.map { it.key } == listOf("1:1"),
            "rereading after reset completes in order")

        val gate2 = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        gate2.onPosition(pos(800, GateWord(1, 1, 3), GateWord(1, 1, 1)))
        val d2 = gate2.onChecker(
            GateChecker("k1", "confirmed", "skipped_passage", GateWord(1, 1, 2), due = true)
        )
        check(d2.resetAyah?.key == "1:1" && gate2.acceptedWords == 0,
            "confirmed skip resets same ayah")
    }

    // 6) تجويد/تشكيل/غنة/مد لا يمنع؛ بديل حرف مؤكد يمنع ويعيد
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
        val d = gate.onChecker(
            GateChecker("c1", "confirmed", "consonant_qaf_kaf", GateWord(1, 1, 2), due = true)
        )
        check(d.resetAyah?.key == "1:1" && gate.acceptedWords == 0,
            "confirmed consonant substitution resets same ayah")
    }

    // 7) حالات غير locked وwithdrawn
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        var d = gate.onPosition(
            pos(600, GateWord(1, 1, 4), GateWord(1, 1, 1), state = "lost")
        )
        check(gate.acceptedWords == 0 && d.completed.isEmpty(),
            "lost position gives zero progress")
        gate.onPosition(pos(1200, GateWord(1, 1, 3), GateWord(1, 1, 1)))
        d = gate.onPosition(
            pos(1500, GateWord(1, 1, 2), GateWord(1, 1, 1),
                withdrawn = listOf(GateWord(1, 1, 3)))
        )
        check(gate.acceptedWords == 2, "withdrawn word rolls progress back")
    }

    // 8) تجربة أحمد 1.0.3: تخطي عبارة «وهم يوقنون» وقول الآية التالية.
    // spanStart يبدأ من أول المدى الملتقط (يغطي المؤشر) لكن expected
    // متجمد عند العبارة المتخطاة: صفر تقدم وصفر جواهر.
    run {
        val baqara = listOf(GateAyah(2, 4, 12), GateAyah(2, 5, 5))
        val gate = StrictReadingGate(baqara, GateAyah(2, 4, 12))
        gate.onPosition(pos(4000, GateWord(2, 4, 8), GateWord(2, 4, 1)))
        gate.onPosition(pos(4300, GateWord(2, 4, 8), GateWord(2, 4, 1)))
        check(gate.acceptedWords == 8, "read in order up to skipped phrase")
        val jump = GatePosition(
            timeMs = 8000, state = "locked",
            expected = GateWord(2, 4, 9),
            candidate = GateCandidate(
                GateWord(2, 5, 5), GateWord(2, 4, 1), GateWord(2, 5, 5),
            ),
        )
        var d = gate.onPosition(jump)
        check(d.rejectedJump && gate.acceptedWords == 8 &&
            gate.currentAyah.ayah == 4 && d.completed.isEmpty(),
            "skipping a whole phrase: zero progress, zero completion")
        // spanHold أيضًا لا يمرر تقدمًا
        d = gate.onPosition(jump.copy(spanHold = true, expected = GateWord(2, 5, 5)))
        check(gate.acceptedWords == 8 && d.completed.isEmpty(),
            "spanHold event gives zero progress")
        // قول العبارة المتخطاة بالترتيب يكمل الآية
        gate.onPosition(pos(11000, GateWord(2, 4, 12), GateWord(2, 4, 1)))
        d = gate.onPosition(pos(11300, GateWord(2, 4, 12), GateWord(2, 4, 1)))
        check(d.completed.map { it.key } == listOf("2:4"),
            "saying skipped phrase in order completes the ayah")
    }


    // 9) حسم بالمهلة 1.0.8: تقدم متجمع معلّق وشبهة قديمة لا يحبسان إتمامًا
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        var d = gate.onPosition(pos(1000, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        check(d.completed.isEmpty() && gate.acceptedWords == 0,
            "burst advance waits for confirmation")
        d = gate.tick(System.currentTimeMillis() + 500)
        check(d.completed.isEmpty(), "pending advance not released before timeout")
        d = gate.tick(System.currentTimeMillis() + 1_300)
        check(d.completed.map { it.key } == listOf("1:1"),
            "pending advance released by timeout, completion not trapped")
    }
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        gate.onPosition(pos(800, GateWord(1, 1, 2), GateWord(1, 1, 1)))
        gate.onChecker(GateChecker("s9", "suspected", "omitted_word",
            GateWord(1, 1, 2), due = true, timeMs = 1000))
        var d = gate.onPosition(pos(1600, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        check(d.completed.isEmpty(), "due suspicion holds completion")
        d = gate.tick(9001)
        check(d.completed.map { it.key } == listOf("1:1"),
            "stale suspicion expires and releases completion")
    }
    
    // 1.0.17: مؤكد بثقة واطية (دوشة/كلام جنبه) لا يعيد آية صح
    run {
        val gate = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        gate.onPosition(pos(1200, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        gate.onPosition(pos(1400, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        var d = gate.onChecker(GateChecker("n1", "confirmed", "wrong_word",
            GateWord(1, 1, 3), due = true, timeMs = 1300, confidence = 0.40))
        check(d.resetAyah == null && gate.currentAyah.ayah == 2,
            "low-confidence confirmed (noise) does not reset correct ayah")
        d = gate.tick(1300 + 5_100)
        check(d.resetAyah == null && gate.currentAyah.ayah == 2,
            "low-confidence noise never invalidates completed ayah")
        // مؤكد بثقة عالية لسه يعيد
        val gate2 = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        gate2.onPosition(pos(1200, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        gate2.onPosition(pos(1400, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        val d2 = gate2.onChecker(GateChecker("n2", "confirmed", "wrong_word",
            GateWord(1, 1, 3), due = true, timeMs = 1300, confidence = 0.95))
        check(d2.resetAyah?.key == "1:1",
            "high-confidence confirmed wrong word still resets")
        // خطأ حرف بثقة متوسطة لا يعيد (الصرامة في الكلمة لا النطق)
        val gate3 = StrictReadingGate(specs(), GateAyah(1, 1, 4))
        gate3.onPosition(pos(1200, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        gate3.onPosition(pos(1400, GateWord(1, 1, 4), GateWord(1, 1, 1)))
        val d3 = gate3.onChecker(GateChecker("n3", "confirmed", "consonant_sad_sin",
            GateWord(1, 1, 3), due = true, timeMs = 1300, confidence = 0.70))
        check(d3.resetAyah == null,
            "mid-confidence consonant error does not reset")
    }
    println("ALL GATE SIMULATIONS PASSED")
}
