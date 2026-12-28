package com.iqra.app.audio

/**
 * بوابة قراءة صارمة فوق أحداث Tilawa.
 *
 * دلالات Tilawa 2.5.1 كما في المحرك المدمج داخل الـAAR:
 * - Position.state == "locked" هو الالتقاط الكامل. لكن المحرك قد
 *   يحتاج كلمات لاحقة ليعلن lock، فالكلمة الحالية وحدها قد تظهر
 *   acquiring/ambiguous ولا تتحسب. لذلك توجد طبقة سياق ديناميكية
 *   ضيقة: مرشح غير locked لا يتقدم إلا لو مداه يشمل الكلمة الحالية
 *   نفسها، ويبدأ عندها أو قبلها بقليل، وينتهي عندها أو بعدها
 *   بكلمة/كلمتين، وبثقة عالية وPER واطٍ وتكرار قصير أو قوة
 *   استثنائية. أي مدى يبدأ بعد الكلمة الحالية قفز ويُرفض، وlost
 *   لا يتقدم أبدًا.
 * - Candidate.word هو آخر كلمة في المدى الملتقط، وspanStart أول كلمة
 *   في نفس المدى المستمر. لذلك حدث واحد متجمع أثناء قراءة سريعة صحيحة
 *   قد يقفز بالمؤشر عدة كلمات، بشرط أن يبدأ مداه عند الكلمة المطلوبة
 *   أو قبلها. أما القفز المتعمد فيبدأ مداه بعد الكلمة المطلوبة فيُرفض كله.
 * - expected ليس "الكلمة التالية": عند الالتقاط الطبيعي يساوي غالبًا
 *   الكلمة الملتقطة، وفي وضع الحفظ قد يتجمد عند موضع البيت عند الضياع/القفز
 *   بينما observed يذهب لمكان آخر. لا نستخدمه وحده للتقدم أبدًا.
 * - withdrawn كلمات سحبها المحرك بعد إضاءتها، فنرجع بالمؤشر قبلها.
 * - Checker بأصناف wrong_word/omitted_word/skipped_passage وأخطاء
 *   الحروف consonant_* فقط يمنع الإتمام. أخطاء التشكيل/الغنة/المد/الشدة
 *   لا تمنع، التزامًا بقاعدة: الصرامة في حروف الكلمة لا في التجويد.
 */
data class GateAyah(val surah: Int, val ayah: Int, val wordCount: Int) {
    val key: String get() = "$surah:$ayah"
}

data class GateWord(val surah: Int, val ayah: Int, val word: Int)

data class GateCandidate(
    val word: GateWord,
    val spanStart: GateWord,
    val spanEnd: GateWord,
    val confidence: Double = 1.0,
    val per: Double = 0.0,
)

data class GatePosition(
    val timeMs: Long,
    val state: String,
    val expected: GateWord?,
    val candidate: GateCandidate?,
    val hold: String? = null,
    val spanHold: Boolean = false,
    val relocatedTo: GateWord? = null,
    val withdrawn: List<GateWord> = emptyList(),
    val candidates: List<GateCandidate> = emptyList(),
    val hypotheses: List<GateCandidate> = emptyList(),
)

data class GateChecker(
    val id: String,
    val state: String,
    val errorClass: String,
    val location: GateWord,
    val due: Boolean = false,
    val timeMs: Long = 0L,
    val confidence: Double = 1.0,
)

data class GateDecision(
    val completed: List<GateAyah> = emptyList(),
    val invalidated: List<GateAyah> = emptyList(),
    val resetAyah: GateAyah? = null,
    val rejectedJump: Boolean = false,
    val changed: Boolean = false,
)

class StrictReadingGate(
    private val ayahs: List<GateAyah>,
    start: GateAyah,
    startWord: Int = 0,
) {
    init {
        require(ayahs.isNotEmpty()) { "gate needs ayahs" }
        require(ayahs.all { it.wordCount > 0 }) { "wordCount must be positive" }
    }

    private val ayahStartIndex: List<Int> = buildList {
        var acc = 0
        for (a in ayahs) {
            add(acc)
            acc += a.wordCount
        }
    }
    private val totalWords: Int = ayahStartIndex.last() + ayahs.last().wordCount
    private val wordIndex: Map<GateWord, Int> = buildMap {
        ayahs.forEachIndexed { ai, a ->
            for (w in 1..a.wordCount) {
                put(GateWord(a.surah, a.ayah, w), ayahStartIndex[ai] + w - 1)
            }
        }
    }

    // استئناف عند نفس الكلمة بعد خروج ودخول (أحمد 1.0.30)
    private var pointer: Int = ayahStartIndex[indexOfAyah(start)] +
        startWord.coerceIn(0, ayahs[indexOfAyah(start)].wordCount)
    private var boundaryCursor: Int = indexOfAyah(start)

    private val completedAwaitingReview = linkedSetOf<Int>()
    private val heldCompletions = linkedSetOf<Int>()
    private val finalized = mutableSetOf<Int>()
    private val suspectedDue = linkedMapOf<String, GateChecker>()
    private val seenConfirmedIds = mutableSetOf<String>()

    private var lastPositionTimeMs: Long? = null
    private var clockBaseMs: Long = 0L
    // سياسة تأكيد (من تحليل مشكاة): لا نثق بإشارة تقدم واحدة كبيرة،
    // نستنى حدثًا مؤكدًا قبل تجاوز كلمات، ولا نعيد آية بشبهة واحدة.
    private var pendingEndIdx: Int = -1
    private var pendingSinceMs: Long = 0L
    // تقدم متردد hold أكبر من كلمتين: يتعّلق لحد حدث مؤكد،
    // وما يتحررش بالمهلة ولا عند الإيقاف (1.0.67).
    private var pendingHeld: Boolean = false
    // دفتر أدلة (1.0.68): أبعد كلمة ثبتت بسلسلة مديات متصلة،
    // ومديات أمامية محفوظة للحاق بدل رميها كقفز للأبد.
    private var provenThrough: Int = pointer - 1
    private val forwardEvidence = mutableListOf<Pair<Int, Int>>()
    private val suspectedSinceMs = mutableMapOf<String, Long>()
    private val suspectedCountByAyah = mutableMapOf<Int, Int>()
    // تأكيد سياق الكلمة الحالية من أحداث acquiring/ambiguous.
    private var contextualPointer: Int = -1
    private var contextualEnd: Int = -1
    private var contextualCount: Int = 0
    private var contextualSinceMs: Long = 0L
    private var contextualLastMs: Long = 0L

    val currentAyah: GateAyah
        get() = ayahs[ayahIndexAtPointer()]

    /** عدد الكلمات المقبولة بالترتيب في الآية الحالية. */
    val acceptedWords: Int
        get() {
            val ai = ayahIndexAtPointer()
            return (pointer - ayahStartIndex[ai]).coerceIn(0, ayahs[ai].wordCount)
        }

    val isAtAyahBoundary: Boolean
        get() = acceptedWords == 0 && pointer > ayahStartIndex[boundaryCursor.coerceAtMost(ayahs.lastIndex)]

    private fun indexOfAyah(ref: GateAyah): Int {
        val i = ayahs.indexOfFirst { it.surah == ref.surah && it.ayah == ref.ayah }
        require(i >= 0) { "start ayah not in gate specs" }
        return i
    }

    private fun ayahIndexAtPointer(): Int {
        if (pointer >= totalWords) return ayahs.lastIndex
        var ai = boundaryCursor.coerceIn(0, ayahs.lastIndex)
        while (ai < ayahs.lastIndex && pointer >= ayahStartIndex[ai] + ayahs[ai].wordCount) ai++
        while (ai > 0 && pointer < ayahStartIndex[ai]) ai--
        return ai
    }

    private fun ayahIndexOf(word: GateWord): Int? =
        wordIndex[word]?.let { idx ->
            ayahs.indices.lastOrNull { ayahStartIndex[it] <= idx }
        }

    private fun isDirty(ai: Int): Boolean {
        val a = ayahs[ai]
        return suspectedDue.values.any {
            it.location.surah == a.surah && it.location.ayah == a.ayah
        }
    }

    /** يطلق إتمامات الآيات التي عبرها المؤشر بالترتيب ولا شبهة مؤكدة/مستحقة عليها. */
    private fun releaseCompletions(): List<GateAyah> {
        val out = mutableListOf<GateAyah>()
        while (boundaryCursor <= ayahs.lastIndex) {
            val ai = boundaryCursor
            val end = ayahStartIndex[ai] + ayahs[ai].wordCount
            if (pointer < end) break
            val blockingChecker = suspectedDue.values.any {
                it.state == "confirmed" && it.confidence >= 0.8 &&
                    ayahIndexOf(it.location) == ai
            }
            if (blockingChecker) break
            if (ai in finalized || ai in completedAwaitingReview) {
                boundaryCursor++
                continue
            }
            // جواهر وقتي فورًا لحظيًا (أحمد 1.0.30): آية عدّاها المؤشر
            // كلمة كلمة بالترتيب إتمامها يطلع فورًا ولا يتحجز بشبهة
            // Checker؛ الغلط أصلًا لا يحرّك المؤشر فلا يعدي للي بعدها.
            heldCompletions.remove(ai)
            completedAwaitingReview.add(ai)
            out.add(ayahs[ai])
            boundaryCursor++
        }
        return out
    }

    private fun invalidateFrom(ai: Int): List<GateAyah> {
        val invalidated = (completedAwaitingReview + heldCompletions)
            .filter { it >= ai }
            .sorted()
            .map { ayahs[it] }
        completedAwaitingReview.removeAll { it >= ai }
        heldCompletions.removeAll { it >= ai }
        return invalidated
    }

    private fun clearContextual() {
        contextualPointer = -1
        contextualEnd = -1
        contextualCount = 0
        contextualSinceMs = 0L
        contextualLastMs = 0L
    }

    /**
     * الكلمة الواقف عليها القارئ قد لا تصل إلى locked إلا بعد كلمات
     * لاحقة، خصوصًا عند استئناف من نص آية لأن جلسة Tilawa تبدأ من
     * أول الآية ولا يوجد startAt لكلمة داخلها في SDK 2.5.1.
     * هنا نستخدم سياقًا ديناميكيًا حوالين المؤشر فقط: قبلها بقليل،
     * هي نفسها، وبعدها كلمة أو كلمتان. لا قبول لمدى يبدأ بعدها،
     * ولا لثقة واطية/PER عالٍ، ولا لمنافس قريب في مكان آخر.
     */
    private fun contextualAdvance(
        event: GatePosition,
        spans: List<Triple<Int, Int, GateCandidate>>,
        expectedIdx: Int?,
    ): GateDecision? {
        if (event.state !in setOf("acquiring", "ambiguous")) return null
        if (event.hold != null || event.spanHold) return null
        if (pointer >= totalWords) return null

        val contextual = spans.filter { (start, end, cand) ->
            // كلمة قصيرة/مد سريع زي «إذا» قد تنخفض ثقتها ويرتفع PER
            // لأن المد لم يُطوَّل. نسمح بحد أخف فقط لو المدى هو
            // الكلمة الحالية وحدها بالضبط، ولا نفتح الحد ده لأي مدى
            // أوسع أو قفز. القبول لسه يحتاج تأكيدًا أو قوة/تأييدًا.
            val exactCurrent = start == pointer && end == pointer
            val qualityOk =
                (cand.confidence >= CONTEXT_MIN_CONFIDENCE &&
                    cand.per <= CONTEXT_MAX_PER) ||
                    (exactCurrent &&
                        cand.confidence >= SHORT_MADD_MIN_CONFIDENCE &&
                        cand.per <= SHORT_MADD_MAX_PER)
            start in (pointer - CONTEXT_BEFORE_WORDS)..pointer &&
                end in pointer..(pointer + CONTEXT_AFTER_WORDS) &&
                qualityOk &&
                (expectedIdx == null ||
                    expectedIdx in (pointer - 2)..(end + 1))
        }.sortedWith(
            compareByDescending<Triple<Int, Int, GateCandidate>> { it.third.confidence }
                .thenBy { it.third.per }
                .thenByDescending { it.second }
        )
        val chosen = contextual.firstOrNull() ?: return null
        val (start, end, cand) = chosen
        val exactCurrent = start == pointer && end == pointer

        // منافس قريب خارج السياق، أو مدى قفز يبدأ بعد الكلمة الحالية،
        // يوقف القبول السياقي. تكرار نفس الكلمة في موضع آخر لا يكفي.
        val rival = spans.any { (rStart, rEnd, rCand) ->
            val sameContext = rStart <= pointer &&
                rEnd in pointer..(pointer + CONTEXT_AFTER_WORDS)
            !sameContext &&
                rCand.confidence >= cand.confidence - CONTEXT_RIVAL_MARGIN &&
                rCand.per <= cand.per + CONTEXT_RIVAL_MARGIN
        }
        if (rival) {
            clearContextual()
            return null
        }

        val corroborated = event.hypotheses.any { h ->
            val hStart = wordIndex[h.spanStart]
            val hEnd = wordIndex[h.word]
            hStart != null && hEnd == end && hStart <= pointer
        }
        val veryStrong =
            (cand.confidence >= CONTEXT_STRONG_CONFIDENCE &&
                cand.per <= CONTEXT_STRONG_PER) ||
                (exactCurrent &&
                    cand.confidence >= SHORT_MADD_STRONG_CONFIDENCE &&
                    cand.per <= SHORT_MADD_STRONG_PER)
        val corroboratedStrong = corroborated &&
            ((cand.confidence >= CONTEXT_CORROBORATED_CONFIDENCE &&
                cand.per <= CONTEXT_CORROBORATED_PER) ||
                (exactCurrent &&
                    cand.confidence >= SHORT_MADD_CORROBORATED_CONFIDENCE &&
                    cand.per <= SHORT_MADD_CORROBORATED_PER))

        // القارئ السريع قد يقول «إذا» ثم الكلمة التالية قبل أن تتكرر
        // إشارة بنفس النهاية. لذلك التأكيد سلسلة متصلة: نفس المؤشر،
        // والنهاية تتقدم كلمة أو كلمتين خلال نافذة قصيرة، بشرط أن كل
        // مدى يبدأ عند الكلمة الحالية أو قبلها. ده يؤكد الحالية بما
        // بعدها من غير إعادة ما قبلها ومن غير قبول قفز.
        val sameChain = contextualPointer == pointer &&
            end in contextualEnd..(contextualEnd + CONTEXT_AFTER_WORDS) &&
            event.timeMs >= contextualLastMs &&
            event.timeMs - contextualSinceMs <= CONTEXT_CONFIRM_WINDOW_MS &&
            event.timeMs - contextualLastMs <= CONTEXT_CHAIN_GAP_MS
        if (sameChain) {
            contextualCount++
            contextualEnd = end
            contextualLastMs = event.timeMs
        } else {
            contextualPointer = pointer
            contextualEnd = end
            contextualCount = 1
            contextualSinceMs = event.timeMs
            contextualLastMs = event.timeMs
        }
        if (!veryStrong && !corroboratedStrong &&
            contextualCount < CONTEXT_CONFIRM_EVENTS
        ) {
            return GateDecision()
        }

        pointer = end + 1
        provenThrough = maxOf(provenThrough, end)
        lastPositionTimeMs = event.timeMs
        clearContextual()
        val completed = releaseCompletions()
        return GateDecision(completed = completed, changed = true)
    }

    @Synchronized
  fun onPosition(event: GatePosition): GateDecision {
        val all = (event.candidates + listOfNotNull(event.candidate)).distinct()
        if (all.isEmpty()) return GateDecision()
        val spans = all.mapNotNull { c ->
            val end = wordIndex[c.word] ?: return@mapNotNull null
            val start = wordIndex[c.spanStart] ?: return@mapNotNull null
            Triple(start, end, c)
        }.filter { it.second >= pointer - 1 }
        if (spans.isEmpty()) return GateDecision(rejectedJump = true)
        val expectedIdx = event.expected?.let { wordIndex[it] }
        fun expectedOk(end: Int): Boolean =
            expectedIdx == null || end - expectedIdx <= MAX_EXPECTED_LAG ||
                provenThrough >= end
        // حفظ الأدلة وتوسيع السلسلة المتصلة من المؤشر، حتى من
        // أحداث غير locked، بدل رميها ثم اعتبار اللحاق قفزًا.
        spans.forEach { (start, end, _) ->
            if (end >= pointer) forwardEvidence.add(start to end)
        }
        var grew = true
        while (grew) {
            grew = false
            for ((start, rawEnd) in forwardEvidence.toList()) {
                // expected متجمد عند كلمة متخطاة لا يثبت ما بعد حد التأخر
                val cap = if (expectedIdx != null &&
                    expectedIdx in (pointer - 2)..pointer
                ) expectedIdx + MAX_EXPECTED_LAG else rawEnd
                val end = minOf(rawEnd, cap)
                if (start <= provenThrough + 1 && end > provenThrough &&
                    end - provenThrough <= 16
                ) {
                    provenThrough = end
                    grew = true
                }
            }
        }
        forwardEvidence.removeAll { it.second < pointer }
        if (event.state != "locked") {
            return contextualAdvance(event, spans, expectedIdx) ?: GateDecision()
        }
        clearContextual()

        // الأبعد الصالح أولًا، ولو رُفض نجرب اللي بعده في نفس الحدث.
        val sorted = spans.sortedByDescending { it.second }
        for ((spanStartIdx, endIdx, cand) in sorted) {
            if (endIdx < pointer) continue
            val repeatCurrent = endIdx == pointer && spanStartIdx <= pointer + 1
            val connected = spanStartIdx <= provenThrough + 1
            if (!repeatCurrent && !connected) continue
            if (!repeatCurrent && !expectedOk(endIdx)) continue
            if (cand.confidence < 0.5 || cand.per > 0.6) continue
            val advance = endIdx + 1 - pointer
            val held = event.hold != null || event.spanHold
            val elapsed = (event.timeMs - (lastPositionTimeMs ?: event.timeMs))
                .coerceAtLeast(0L)
            val burstImpossible = advance > BURST_WORDS &&
                lastPositionTimeMs != null &&
                elapsed < (advance - BURST_WORDS) * MIN_MS_PER_WORD
            // قراءة سريعة متتابعة: دفعة متصلة تبدأ عند المؤشر أو قبله،
            // بجودة قوية وزمن ممكن، تمشي فورًا لحد 12 كلمة بدل تعليقها
            // وراء القارئ. الحجز أو الاستحالة الزمنية أو الجودة الضعيفة
            // ترجع لسياسة التأكيد القديمة.
            val fastConnected = !held && !burstImpossible &&
                spanStartIdx <= pointer &&
                advance <= FAST_LOCKED_ADVANCE_WORDS &&
                cand.confidence >= FAST_LOCKED_MIN_CONFIDENCE &&
                cand.per <= FAST_LOCKED_MAX_PER
            // دفعة كبيرة/مترددة/مستحيلة زمنيًا: تعليق كامل بلا
            // تقليص جزئي يصنع فخ تأخر، وتتحرر بتأكيد أو مهلة.
            if (((advance > CONFIRM_ADVANCE_WORDS && !fastConnected) ||
                    (held && advance > 2) ||
                    burstImpossible) && pendingEndIdx < endIdx
            ) {
                // حدث مؤكد لاحق وصل لنفس الموضع أو بعده يحررها فورًا
                if (pendingEndIdx >= 0 && endIdx >= pendingEndIdx - 1 &&
                    System.currentTimeMillis() - pendingSinceMs >= 80L
                ) {
                    // أكمل للاعتماد تحت
                } else {
                    pendingEndIdx = maxOf(pendingEndIdx, endIdx)
                    // الحجز أو الاستحالة الزمنية لا يتحرران بالمهلة
                    // ولا عند الإيقاف؛ لازم حدث مؤكد لاحق.
                    pendingHeld = pendingHeld || held || burstImpossible
                    if (pendingSinceMs == 0L ||
                        System.currentTimeMillis() - pendingSinceMs >= PENDING_CONFIRM_TIMEOUT_MS
                    ) pendingSinceMs = System.currentTimeMillis()
                    return GateDecision()
                }
            }
            pendingEndIdx = -1
            pendingSinceMs = 0L
            pendingHeld = false
            pointer = endIdx + 1
            provenThrough = maxOf(provenThrough, endIdx)
            lastPositionTimeMs = event.timeMs
            val completed = releaseCompletions()
            return GateDecision(completed = completed, changed = true)
        }
        return GateDecision(rejectedJump = true)
    }

    @Synchronized
  fun onChecker(event: GateChecker): GateDecision {
        if (!isBlocking(event.errorClass)) return GateDecision()
        val ai = ayahIndexOf(event.location) ?: return GateDecision()

        return when (event.state) {
            "resolved", "uncertain" -> {
                val before = suspectedDue.size
                suspectedDue.remove(event.id)
                suspectedSinceMs.remove(event.id)
                suspectedDue.entries.removeAll {
                    it.value.location == event.location &&
                        it.value.errorClass == event.errorClass
                }
                suspectedCountByAyah.remove(ai) // الحسم يصفّر عداد الشبهات
                val completed = releaseCompletions()
                GateDecision(
                    completed = completed,
                    changed = completed.isNotEmpty() || suspectedDue.size != before,
                )
            }
            "suspected" -> {
                if (!event.due) return GateDecision()
                // شبهة (دوشة/كلام جانبي غالبًا): تحجز الإتمام فقط
                // لحد ما تتحسم أو تنتهي مهلتها، والمؤشر ما يرجعش
                // لورا أبدًا مهما تكررت (أحمد 1.0.24).
                if (ai in finalized || ayahStartIndex[ai] > pointer) {
                    return GateDecision()
                }
                suspectedDue[event.id] = event
                // مهلة الحسم بساعة الحائط لا بزمن الصوت: خلطهما كان
                // يجعل الشبهة إما تنتهي فورًا أو تحجز الإتمام للأبد.
                suspectedSinceMs[event.id] = System.currentTimeMillis()
                GateDecision(changed = true)
            }
            "confirmed" -> {
                if (!seenConfirmedIds.add(event.id)) return GateDecision()
                if (ai in finalized || ayahStartIndex[ai] > pointer) {
                    return GateDecision()
                }
                // غلط واضح أو دوشة: المؤشر يقف وما يرجعش لورا خالص
                // (أحمد 1.0.24). الإتمام يتحجز بس: بثقة واطية
                // (دوشة/كلام جنبه) يتحسم بالمهلة، وبثقة عالية
                // (غلط واضح) يفضل محجوز لحد ما يتحسم بقراءة صح
                // (resolved) فلا جواهر عن غلط، والتقدم ثابت.
                suspectedDue[event.id] = event
                // سبب ضياع جواهر أحمد المتكرر (1.0.30): خطأ Checker
                // «مؤكد» عالي الثقة كان يحجز إتمام آية كاملة للأبد
                // بلا مهلة، فلا جواهر ولا تقدم بعد الخروج والدخول.
                // الحجز مؤقت بساعة الحائط؛ لو القارئ كمّل بالترتيب
                // وعدّى الآية فدليل الكلمات الإيجابي أقوى من إشارة
                // Checker واحدة قد تكون دوشة أو كلامًا جانبيًا.
                suspectedSinceMs[event.id] = System.currentTimeMillis()
                GateDecision(changed = true)
            }
            else -> GateDecision()
        }
    }

    /**
     * عند إيقاف الجلسة: أخطاء Checker النهائية تُطبق أولًا من المستدعي،
     * ثم الشبهات غير المؤكدة لا تحبس آية كاملة قُرئت بالترتيب.
     */
    /**
     * حسم بالمهلة يُستدعى دوريًا أثناء الجلسة حتى لا تُحبس الإتمامات:
     * تقدم متجمع معلّق بلا حدث مؤكد يُعتمد بعد مهلة قصيرة (القارئ
     * سكت/بطّأ)، وشبهة Checker قديمة بلا حسم تُنسى وتُطلق الآية
     * المحتجزة مع تصفير عداد شبهاتها. الغلط المؤكد لا ينتظر المهلة.
     */
    @Synchronized
  fun tick(nowMs: Long): GateDecision {
        var changed = false
        val completed = mutableListOf<GateAyah>()
        if (pendingEndIdx >= 0 && !pendingHeld && pendingSinceMs > 0 &&
            nowMs - pendingSinceMs >= PENDING_CONFIRM_TIMEOUT_MS
        ) {
            val endIdx = pendingEndIdx
            pendingEndIdx = -1
            if (endIdx + 1 > pointer) {
                pointer = endIdx + 1
                changed = true
                completed += releaseCompletions()
            }
        }
        val stale = suspectedSinceMs.filterValues {
            nowMs - it >= SUSPECTED_TIMEOUT_MS
        }.keys
        if (stale.isNotEmpty()) {
            val affected = stale.mapNotNull { id ->
                suspectedDue[id]?.let { ayahIndexOf(it.location) }
            }
            stale.forEach { suspectedDue.remove(it); suspectedSinceMs.remove(it) }
            affected.forEach { suspectedCountByAyah.remove(it) }
            changed = true
            completed += releaseCompletions()
        }
        return GateDecision(completed = completed, changed = changed)
    }

    @Synchronized
  fun finish(): GateDecision {
        // عند الإيقاف: آية عدّاها المؤشر كلمة كلمة بالترتيب إتمامها
        // لا يضيع بسبب شبهة/خطأ Checker لم يتحسم. ده الحل النهائي
        // لضياع الجواهر المتكرر؛ القفز أصلًا لا يحرّك المؤشر.
        suspectedDue.clear()
        suspectedSinceMs.clear()
        suspectedCountByAyah.clear()
        // سبب ضياع آخر آية (أحمد 1.0.26): تقدم متجمع معلّق للتأكيد
        // كان بيترمي عند الإيقاف فالآية الأخيرة ما تكملش أبدًا ولا
        // جواهر ولا تقدم بعد الخروج والدخول. عند الإيقاف يتحسم
        // زي مهلة tick بالظبط: المدى عدّى فحوص القفز والزمن أصلًا.
        if (pendingEndIdx >= 0 && !pendingHeld &&
            pendingEndIdx + 1 > pointer
        ) {
            pointer = pendingEndIdx + 1
        }
        pendingEndIdx = -1
        pendingHeld = false
        val completed = releaseCompletions()
        return GateDecision(completed = completed, changed = completed.isNotEmpty())
    }

    /** يُستدعى قبل إرسال الإتمام فعليًا؛ بعدها لا يمكن سحب الجواهر محليًا. */
    fun markFinalized(ref: GateAyah) {
        val ai = ayahs.indexOfFirst { it.surah == ref.surah && it.ayah == ref.ayah }
        if (ai >= 0) {
            completedAwaitingReview.remove(ai)
            heldCompletions.remove(ai)
            finalized.add(ai)
        }
    }

    companion object {
        private const val BURST_WORDS = 3
        private const val MIN_MS_PER_WORD = 80L
        // أقصى تأخر مسموح لـexpected وراء الكلمة الملتقطة في قراءة طبيعية
        private const val MAX_EXPECTED_LAG = 6
        private const val CONFIRM_ADVANCE_WORDS = 6
        private const val FAST_LOCKED_ADVANCE_WORDS = 12
        private const val FAST_LOCKED_MIN_CONFIDENCE = 0.72
        private const val FAST_LOCKED_MAX_PER = 0.32
        private const val PENDING_CONFIRM_TIMEOUT_MS = 350L
        private const val SUSPECTED_TIMEOUT_MS = 5_000L
        // سياق الكلمة الحالية: قبلها لحد 6 كلمات من مدى مستمر،
        // وبعدها كلمتان بالكتير. القبول أضيق من locked العادي.
        private const val CONTEXT_BEFORE_WORDS = 6
        // قراءة سريعة متتابعة: حدث واحد قد يصل بعد أربع كلمات من
        // المؤشر، بشرط بدايته عند الحالية أو قبلها وجودته ومنع المنافس.
        private const val CONTEXT_AFTER_WORDS = 4
        private const val CONTEXT_MIN_CONFIDENCE = 0.62
        private const val CONTEXT_MAX_PER = 0.38
        private const val CONTEXT_STRONG_CONFIDENCE = 0.86
        private const val CONTEXT_STRONG_PER = 0.22
        private const val CONTEXT_CORROBORATED_CONFIDENCE = 0.72
        private const val CONTEXT_CORROBORATED_PER = 0.30
        private const val CONTEXT_RIVAL_MARGIN = 0.12
        private const val CONTEXT_CONFIRM_EVENTS = 2
        private const val CONTEXT_CONFIRM_WINDOW_MS = 900L
        private const val CONTEXT_CHAIN_GAP_MS = 650L
        // حد أخف للكلمة الحالية وحدها فقط، لمد قصير سريع بلا تطويل.
        private const val SHORT_MADD_MIN_CONFIDENCE = 0.57
        private const val SHORT_MADD_MAX_PER = 0.43
        private const val SHORT_MADD_STRONG_CONFIDENCE = 0.82
        private const val SHORT_MADD_STRONG_PER = 0.26
        private const val SHORT_MADD_CORROBORATED_CONFIDENCE = 0.68
        private const val SHORT_MADD_CORROBORATED_PER = 0.34

        private val BLOCKING = setOf(
            "wrong_word",
            "omitted_word",
            "skipped_passage",
        )

        /** أخطاء حروف الكلمة تمنع؛ التجويد/التشكيل/الغنة/المد/الشدة لا تمنع. */
        fun isBlocking(errorClass: String): Boolean {
            val cls = errorClass.lowercase()
            return cls in BLOCKING || cls.startsWith("consonant_")
        }

        /** أصناف النطق الوحيدة المطلوبة من Tilawa: بدائل الحروف فقط. */
        val CONSONANT_CLASSES = listOf(
            "consonant_h_ha",
            "consonant_ain_hamza",
            "consonant_sad_sin",
            "consonant_dad_dal",
            "consonant_ta_ta",
            "consonant_qaf_kaf",
            "consonant_dhal_zay",
            "consonant_tha_sin",
            "consonant_zha_dhal",
            "consonant_kha_ha",
            "consonant_shin_sin",
        )
    }
}
