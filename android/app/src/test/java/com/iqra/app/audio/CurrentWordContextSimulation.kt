package com.iqra.app.audio

/**
 * محاكاة سياق الكلمة الحالية بلا JUnit.
 * الهدف: الكلمة الواقف عليها القارئ تتحسب من acquiring/ambiguous
 * القوي من غير إعادة كلمتين قبلها وكلمتين بعدها، مع بقاء القفز
 * والغلط والدوشة صفر تقدم.
 */
private fun check(cond: Boolean, msg: String) {
    if (!cond) throw AssertionError(msg)
    println("PASS: $msg")
}

private fun specs() = listOf(
    GateAyah(2, 255, 10),
    GateAyah(2, 256, 6),
    GateAyah(2, 257, 4),
)

private fun cand(
    endWord: Int,
    startWord: Int = endWord,
    ayah: Int = 255,
    confidence: Double = 0.78,
    per: Double = 0.18,
) = GateCandidate(
    word = GateWord(2, ayah, endWord),
    spanStart = GateWord(2, ayah, startWord),
    spanEnd = GateWord(2, ayah, endWord),
    confidence = confidence,
    per = per,
)

private fun event(
    timeMs: Long,
    state: String,
    expectedWord: Int,
    candidates: List<GateCandidate>,
    hypotheses: List<GateCandidate> = emptyList(),
    expectedAyah: Int = 255,
    hold: String? = null,
    spanHold: Boolean = false,
) = GatePosition(
    timeMs = timeMs,
    state = state,
    expected = GateWord(2, expectedAyah, expectedWord),
    candidate = candidates.firstOrNull(),
    candidates = candidates,
    hypotheses = hypotheses,
    hold = hold,
    spanHold = spanHold,
)

fun main() {
    // 1) استئناف من نص آية: الكلمة الحالية لوحدها acquiring قوية
    // تتأكد بحدثين قريبين وتتحسب، من غير أي كلمة قبلها أو بعدها.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        check(gate.acceptedWords == 4, "resume starts at fifth word")
        var d = gate.onPosition(event(1_000, "acquiring", 5, listOf(cand(5, 5))))
        check(gate.acceptedWords == 4 && !d.changed,
            "first contextual signal waits for short confirmation")
        d = gate.onPosition(event(1_120, "acquiring", 5, listOf(cand(5, 5))))
        check(gate.acceptedWords == 5 && d.changed && d.completed.isEmpty(),
            "current word alone advances after two contextual signals")
    }

    // 2) إشارة قوية جدًا أو مؤيدة بـhypothesis تتحسب فورًا.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        gate.onPosition(event(
            1_000, "ambiguous", 5,
            listOf(cand(5, 5, confidence = 0.91, per = 0.10)),
        ))
        check(gate.acceptedWords == 5, "very strong current word advances immediately")

        val gate2 = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        gate2.onPosition(event(
            1_000, "ambiguous", 5,
            listOf(cand(5, 5, confidence = 0.76, per = 0.24)),
            hypotheses = listOf(cand(5, 5, confidence = 0.0, per = 0.0)),
        ))
        check(gate2.acceptedWords == 5,
            "hypothesis corroboration advances current word immediately")
    }

    // 3) سياق ديناميكي قبل/بعد: مدى يبدأ قبل الحالية وينتهي بعدها
    // بكلمة أو كلمتين يتقدم بنفس القدر فقط.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        gate.onPosition(event(1_000, "acquiring", 5, listOf(cand(6, 3))))
        gate.onPosition(event(1_120, "acquiring", 6, listOf(cand(6, 3))))
        check(gate.acceptedWords == 6,
            "context span previous-current-next advances two words")

        val gate2 = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        gate2.onPosition(event(1_000, "acquiring", 5, listOf(cand(7, 5))))
        gate2.onPosition(event(1_120, "acquiring", 7, listOf(cand(7, 5))))
        check(gate2.acceptedWords == 7,
            "context span current plus two following words advances three")
    }

    // 4) قفز: مدى يبدأ بعد الكلمة الحالية لا يتقدم مهما تكرر.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        repeat(3) { i ->
            gate.onPosition(event(
                1_000L + i * 120, "acquiring", 6,
                listOf(cand(6, 6, confidence = 0.95, per = 0.05)),
            ))
        }
        check(gate.acceptedWords == 4, "jump span starting after current word gives zero")
    }

    // 5) غلط/دوشة: ثقة واطية أو PER عالٍ أو lost أو hold = صفر.
    run {
        val cases = listOf(
            event(1_000, "acquiring", 5,
                listOf(cand(5, 5, confidence = 0.45, per = 0.18))),
            event(1_000, "acquiring", 5,
                listOf(cand(5, 5, confidence = 0.82, per = 0.55))),
            event(1_000, "lost", 5,
                listOf(cand(5, 5, confidence = 0.95, per = 0.05))),
            event(1_000, "acquiring", 5,
                listOf(cand(5, 5, confidence = 0.95, per = 0.05)), hold = "rival"),
            event(1_000, "acquiring", 5,
                listOf(cand(5, 5, confidence = 0.95, per = 0.05)), spanHold = true),
        )
        cases.forEachIndexed { i, e ->
            val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
            gate.onPosition(e)
            gate.onPosition(e.copy(timeMs = 1_120))
            check(gate.acceptedWords == 4, "weak/lost/held case $i gives zero")
        }
    }

    // 6) كلمة متكررة في موضع آخر منافس قريب: لا قبول سياقي.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        val e = event(
            1_000, "ambiguous", 5,
            listOf(
                cand(5, 5, confidence = 0.80, per = 0.16),
                cand(9, 9, confidence = 0.76, per = 0.20),
            ),
        )
        gate.onPosition(e)
        gate.onPosition(e.copy(timeMs = 1_120))
        check(gate.acceptedWords == 4,
            "near rival repeated word elsewhere blocks contextual advance")
    }

    // 7) بداية آية ونهاية آية: نهاية الآية بالسياق تكملها مرة واحدة.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10))
        gate.onPosition(event(1_000, "acquiring", 1, listOf(cand(1, 1))))
        gate.onPosition(event(1_120, "acquiring", 1, listOf(cand(1, 1))))
        check(gate.acceptedWords == 1, "ayah first word alone advances")

        val gate2 = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 9)
        gate2.onPosition(event(1_000, "acquiring", 10, listOf(cand(10, 10))))
        val d = gate2.onPosition(event(1_120, "acquiring", 10, listOf(cand(10, 10))))
        check(d.completed.map { it.key } == listOf("2:255") &&
            gate2.currentAyah.ayah == 256 && gate2.acceptedWords == 0,
            "ayah last word alone completes ayah once")
    }

    // 8) expected متجمد بعيد عن المؤشر يمنع السياق، فلا تخطي عبارة.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        val e = event(1_000, "acquiring", 1, listOf(cand(5, 5)))
        gate.onPosition(e)
        gate.onPosition(e.copy(timeMs = 1_120))
        check(gate.acceptedWords == 4, "stale expected far behind blocks contextual advance")
    }

    // 9) تأكيد قديم خارج النافذة لا يتجمع مع إشارة جديدة.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        gate.onPosition(event(1_000, "acquiring", 5, listOf(cand(5, 5))))
        gate.onPosition(event(2_500, "acquiring", 5, listOf(cand(5, 5))))
        check(gate.acceptedWords == 4, "stale contextual signal does not combine")
        gate.onPosition(event(2_620, "acquiring", 5, listOf(cand(5, 5))))
        check(gate.acceptedWords == 5, "fresh repeated contextual signal advances")
    }

    // 10) مد قصير سريع زي «إذا» من غير تطويل: ثقة أقل وPER أعلى
    // من الحد العام، لكن المدى هو الكلمة الحالية وحدها ويتأكد بسرعة.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        gate.onPosition(event(
            1_000, "acquiring", 5,
            listOf(cand(5, 5, confidence = 0.59, per = 0.41)),
        ))
        check(gate.acceptedWords == 4,
            "fast short madd first weak signal waits for confirmation")
        gate.onPosition(event(
            1_080, "acquiring", 5,
            listOf(cand(5, 5, confidence = 0.60, per = 0.40)),
        ))
        check(gate.acceptedWords == 5,
            "fast short madd exact current word advances after confirmation")
    }

    // 11) قارئ سريع: «إذا» ثم الكلمة التالية قبل تكرار نفس النهاية.
    // السلسلة المتصلة تؤكد الكلمتين من غير إعادة ما قبلهما.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        gate.onPosition(event(
            1_000, "acquiring", 5,
            listOf(cand(5, 5, confidence = 0.59, per = 0.41)),
        ))
        gate.onPosition(event(
            1_180, "acquiring", 6,
            listOf(cand(6, 5, confidence = 0.74, per = 0.24)),
        ))
        check(gate.acceptedWords == 6,
            "fast short madd plus following word confirms connected chain")
    }

    // 12) مد قصير قوي أو مؤيد يتحسب فورًا، ولو قالها لوحدها.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        gate.onPosition(event(
            1_000, "ambiguous", 5,
            listOf(cand(5, 5, confidence = 0.84, per = 0.24)),
        ))
        check(gate.acceptedWords == 5,
            "strong fast short madd advances immediately")

        val gate2 = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        gate2.onPosition(event(
            1_000, "ambiguous", 5,
            listOf(cand(5, 5, confidence = 0.70, per = 0.32)),
            hypotheses = listOf(cand(5, 5, confidence = 0.0, per = 0.0)),
        ))
        check(gate2.acceptedWords == 5,
            "corroborated fast short madd advances immediately")
    }

    // 13) الحد الأخف لا يفتح غلطًا أو دوشة أو قفزًا: ثقة أو PER
    // خارج الحد، أو مدى أوسع بنفس الجودة الضعيفة، أو بداية بعد
    // الحالية، أو منافس/حجز، كلها صفر تقدم.
    run {
        val cases = listOf(
            event(1_000, "acquiring", 5,
                listOf(cand(5, 5, confidence = 0.52, per = 0.41))),
            event(1_000, "acquiring", 5,
                listOf(cand(5, 5, confidence = 0.70, per = 0.50))),
            event(1_000, "acquiring", 6,
                listOf(cand(6, 5, confidence = 0.59, per = 0.41))),
            event(1_000, "acquiring", 6,
                listOf(cand(6, 6, confidence = 0.95, per = 0.05))),
            event(1_000, "ambiguous", 5,
                listOf(
                    cand(5, 5, confidence = 0.60, per = 0.40),
                    cand(9, 9, confidence = 0.58, per = 0.42),
                )),
            event(1_000, "acquiring", 5,
                listOf(cand(5, 5, confidence = 0.84, per = 0.24)),
                hold = "noise"),
        )
        cases.forEachIndexed { i, e ->
            val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
            gate.onPosition(e)
            gate.onPosition(e.copy(timeMs = 1_120))
            check(gate.acceptedWords == 4,
                "fast short madd guard case $i gives zero")
        }
    }

    // 14) قراءة سريعة متتابعة لكل الكلمات: أحداث acquiring كل
    // 120ms بمدى متصل يتقدم كلمة كل مرة، والمؤشر يفضل لاصقًا
    // في القارئ بلا تراكم تأخير.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10))
        var time = 1_000L
        for (word in 1..10) {
            gate.onPosition(event(
                time, "acquiring", word,
                listOf(cand(word, maxOf(1, word - 1),
                    confidence = 0.80, per = 0.16)),
            ))
            time += 60
            gate.onPosition(event(
                time, "acquiring", word,
                listOf(cand(word, maxOf(1, word - 1),
                    confidence = 0.82, per = 0.15)),
            ))
            check(
                (word < 10 && gate.acceptedWords == word) ||
                    (word == 10 && gate.currentAyah.ayah == 256 &&
                        gate.acceptedWords == 0),
                "fast sequential acquiring keeps pace at word $word",
            )
            time += 60
        }
    }

    // 15) حدث سياقي واحد وصل بعد أربع كلمات من المؤشر يمشي
    // بسلسلة متصلة، لكن بداية بعد الحالية تفضل قفزًا صفرًا.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        gate.onPosition(event(
            1_000, "acquiring", 9,
            listOf(cand(9, 5, confidence = 0.84, per = 0.14)),
        ))
        gate.onPosition(event(
            1_100, "acquiring", 9,
            listOf(cand(9, 5, confidence = 0.85, per = 0.13)),
        ))
        check(gate.acceptedWords == 9,
            "fast contextual span four words ahead advances connectedly")

        val jump = StrictReadingGate(specs(), GateAyah(2, 255, 10), startWord = 4)
        repeat(2) { i ->
            jump.onPosition(event(
                1_000L + i * 100, "acquiring", 9,
                listOf(cand(9, 6, confidence = 0.95, per = 0.05)),
            ))
        }
        check(jump.acceptedWords == 4,
            "fast span starting after current word remains jump")
    }

    // 16) دفعة locked سريعة قوية ومتصلة لحد 12 كلمة تمشي فورًا،
    // أما الضعيفة أو المحجوزة أو المستحيلة زمنيًا فلا تتجاوز فورًا.
    run {
        val gate = StrictReadingGate(specs(), GateAyah(2, 255, 10))
        gate.onPosition(event(
            1_000, "locked", 1,
            listOf(cand(1, 1, confidence = 0.90, per = 0.10)),
        ))
        val d = gate.onPosition(event(
            2_000, "locked", 10,
            listOf(cand(10, 2, confidence = 0.86, per = 0.16)),
        ))
        check(d.completed.map { it.key } == listOf("2:255") &&
            gate.currentAyah.ayah == 256,
            "strong connected locked fast burst advances immediately")

        val weak = StrictReadingGate(specs(), GateAyah(2, 255, 10))
        weak.onPosition(event(
            1_000, "locked", 1,
            listOf(cand(1, 1, confidence = 0.90, per = 0.10)),
        ))
        weak.onPosition(event(
            2_000, "locked", 10,
            listOf(cand(10, 2, confidence = 0.60, per = 0.45)),
        ))
        check(weak.acceptedWords == 1,
            "weak locked fast burst waits for confirmation")

        val held = StrictReadingGate(specs(), GateAyah(2, 255, 10))
        held.onPosition(event(
            1_000, "locked", 1,
            listOf(cand(1, 1, confidence = 0.90, per = 0.10)),
        ))
        held.onPosition(event(
            2_000, "locked", 10,
            listOf(cand(10, 2, confidence = 0.90, per = 0.10)),
            spanHold = true,
        ))
        check(held.acceptedWords == 1,
            "held locked fast burst waits for confirmation")
    }

    println("ALL CURRENT-WORD CONTEXT SIMULATIONS PASSED")
}
