package com.iqra.app.audio

/**
 * محاكاة قواعد أمان محرك رقم ٤ (Gemini) بلا JUnit، زي باقي
 * محاكاة المشروع. تُجمّع وتُشغّل يدويًا بـKotlin compiler مع
 * GeminiTranscriptGate وGeminiWebSocketCodec؛ أي فشل يرمي
 * AssertionError.
 *
 * اللي بنثبته هنا:
 * - تسلسل من الكلمة الحالية بس يعدي، والقفز صفر.
 * - كلمة واحدة لوحدها ما تعديش، وصوت قليل ما يعديش.
 * - هلوسة طويلة من صوت قصير تتقص لحد الممكن زمنيًا.
 * - Gemini لوحده ما يتحررش للبوابة؛ لازم تأييد محلي،
 *   والتأييد بعد انتهاء النافذة ما ينفعش.
 * - ترميز/فك WebSocket سليم مع التجميع والبينج.
 */
private fun check(cond: Boolean, msg: String) {
    if (!cond) throw AssertionError(msg)
    println("PASS: $msg")
}

private fun expected() = listOf(
    ExpectedWord(1, 1, 1, "بسم"),
    ExpectedWord(1, 1, 2, "الله"),
    ExpectedWord(1, 1, 3, "الرحمن"),
    ExpectedWord(1, 1, 4, "الرحيم"),
    ExpectedWord(1, 2, 1, "الحمد"),
    ExpectedWord(1, 2, 2, "لله"),
)

fun main() {
    val exp = expected()

    // تسلسل صح من الحالية
    check(
        GeminiTranscriptGate.acceptedCount("بسم الله الرحمن", exp, 1_500) == 3,
        "correct sequence from current word accepted",
    )
    // بسملة/كلمة زيادة قبلها مسموحة بحد كلمتين
    check(
        GeminiTranscriptGate.acceptedCount("قال بسم الله", exp, 1_200) == 2,
        "one leading word tolerated",
    )
    // قفز: بدء من كلمة بعد الحالية = صفر
    check(
        GeminiTranscriptGate.acceptedCount("الرحمن الرحيم", exp, 1_200) == 0,
        "jump ahead rejected",
    )
    // كلمة غلط في النص توقف التسلسل عند اللي قبلها
    check(
        GeminiTranscriptGate.acceptedCount("بسم الشمس الرحمن", exp, 1_500) == 0,
        "wrong second word: single word never passes",
    )
    // كلمة واحدة لوحدها ما تعديش مهما كانت صح
    check(
        GeminiTranscriptGate.acceptedCount("بسم", exp, 900) == 0,
        "single word rejected",
    )
    // صوت حقيقي قليل: هلوسة سكوت ما تعديش
    check(
        GeminiTranscriptGate.acceptedCount("بسم الله الرحمن الرحيم", exp, 200) == 0,
        "too little voiced audio rejected",
    )
    // هلوسة طويلة من صوت قصير تتقص زمنيًا
    check(
        GeminiTranscriptGate.acceptedCount(
            "بسم الله الرحمن الرحيم الحمد لله", exp, 450,
        ) == 5,
        "long hallucination capped by voiced duration",
    )
    // تشكيل وهمزات ما يبوظوش المطابقة
    check(
        GeminiTranscriptGate.acceptedCount("بِسْمِ ٱللَّهِ", exp, 1_000) == 2,
        "diacritics and wasla normalized",
    )
    // ذيل طويل بعد التسلسل: الكلام مش هو التسلسل الحالي
    check(
        GeminiTranscriptGate.acceptedCount(
            "بسم الله كلام تاني خالص هنا", exp, 2_000,
        ) == 0,
        "long unrelated tail rejected",
    )

    // Gemini لوحده ما يتحررش أبدًا
    run {
        val c = GeminiCorroborator()
        val candidate = GeminiCandidate(exp, 4, atMs = 1_000)
        check(
            c.onGeminiCandidate(candidate, 1_000) == null && c.hasPending,
            "gemini alone never releases to gate",
        )
        // تأييد محلي لأول كلمة يحرر الامتداد
        val released = c.onLocalConfirmed(1, 1, 1, 2_000)
        check(
            released?.count == 4 && released.last.word == 4,
            "local confirmation of first word releases extension",
        )
    }
    // تأييد محلي وصل لآخر المرشح: مفيش امتداد يتحرر
    run {
        val c = GeminiCorroborator()
        c.onGeminiCandidate(GeminiCandidate(exp, 2, atMs = 0), 0)
        check(
            c.onLocalConfirmed(1, 1, 2, 500) == null,
            "local already beyond candidate: nothing released",
        )
    }
    // تأييد بره تسلسل المرشح ما يحرروش
    run {
        val c = GeminiCorroborator()
        c.onGeminiCandidate(GeminiCandidate(exp, 3, atMs = 0), 0)
        check(
            c.onLocalConfirmed(2, 1, 1, 500) == null && c.hasPending,
            "unrelated local confirmation does not release",
        )
    }
    // النافذة انتهت: التأييد المتأخر ما ينفعش
    run {
        val c = GeminiCorroborator(windowMs = 4_000)
        c.onGeminiCandidate(GeminiCandidate(exp, 3, atMs = 0), 0)
        check(
            c.onLocalConfirmed(1, 1, 1, 4_001) == null && !c.hasPending,
            "expired candidate dropped",
        )
    }
    // تأييد محلي قبل وصول Gemini ولسه في النافذة يحرر فورًا
    run {
        val c = GeminiCorroborator()
        c.onLocalConfirmed(1, 1, 2, 1_000)
        val released = c.onGeminiCandidate(
            GeminiCandidate(exp, 4, atMs = 1_500), 1_500,
        )
        check(released?.count == 4, "prior local confirmation releases")
    }

    // WebSocket: مصافحة وترميز وفك مع تجميع وبينج
    run {
        check(
            GeminiWebSocketCodec.expectedAccept(
                "dGhlIHNhbXBsZSBub25jZQ==",
            ) == "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=",
            "websocket accept matches RFC 6455 example",
        )
        check(
            GeminiWebSocketCodec.base64Encode(
                "hello".toByteArray(),
            ) == "aGVsbG8=",
            "base64 encode",
        )
        // إطار خادم نصي غير مقنّع
        val decoder = GeminiWsDecoder()
        val payload = "{\"setupComplete\":{}}".toByteArray()
        val frame = byteArrayOf(0x81.toByte(), payload.size.toByte()) + payload
        val events = decoder.feed(frame, frame.size)
        check(
            events.size == 1 &&
                (events[0] as GeminiWsEvent.Text).text.contains("setupComplete"),
            "server text frame decoded",
        )
        // رسالة مجمعة على إطارين + بينج في النص
        val d2 = GeminiWsDecoder()
        val part1 = "بسم ".toByteArray()
        val part2 = "الله".toByteArray()
        val f1 = byteArrayOf(0x01, part1.size.toByte()) + part1
        val ping = byteArrayOf(0x89.toByte(), 0)
        val f2 = byteArrayOf(0x80.toByte(), part2.size.toByte()) + part2
        val all = f1 + ping + f2
        // تغذية بايت بايت تثبت الفك التدفقي
        val collected = mutableListOf<GeminiWsEvent>()
        for (b in all) collected += d2.feed(byteArrayOf(b), 1)
        check(
            collected.any { it is GeminiWsEvent.Ping } &&
                collected.filterIsInstance<GeminiWsEvent.Text>()
                    .single().text == "بسم الله",
            "fragmented message and ping decoded byte by byte",
        )
        // إطار عميل مقنّع يفكه نفس المفكك ويرجع النص
        val clientFrame = GeminiWebSocketCodec.encodeText("سلام")
        val d3 = GeminiWsDecoder()
        val roundTrip = d3.feed(clientFrame, clientFrame.size)
        check(
            (roundTrip.single() as GeminiWsEvent.Text).text == "سلام",
            "masked client frame round trip",
        )
    }

    println("ALL GEMINI ENGINE CHECKS PASSED")
}
