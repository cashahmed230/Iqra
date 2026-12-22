package com.iqra.app.audio

/**
 * بوابة قراءة صارمة فوق أحداث Tilawa.
 *
 * دلالات Tilawa 2.5.1 كما في المحرك المدمج داخل الـAAR:
 * - Position.state == "locked" فقط يعني أن المحرك ملتقط موضعًا؛
 *   acquiring/ambiguous/lost لا تصلح دليل تقدم.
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

    private var pointer: Int = ayahStartIndex[indexOfAyah(start)]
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
    private val suspectedSinceMs = mutableMapOf<String, Long>()
    private val suspectedCountByAyah = mutableMapOf<Int, Int>()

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
            if (ai in finalized || ai in completedAwaitingReview) {
                boundaryCursor++
                continue
            }
            if (isDirty(ai)) {
                heldCompletions.add(ai)
                break // لا نتجاوز آية موقوفة للمراجعة حتى لا تختل سلسلة الجواهر
            }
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

    fun onPosition(event: GatePosition): GateDecision {
        var changed = false
        var invalidated: List<GateAyah> = emptyList()

        // كلمات سحبها المحرك: نرجع قبل أولها، ونلغي أي إتمام لم يُرسل بعد.
        val withdrawnIdx = event.withdrawn.mapNotNull { wordIndex[it] }
            .filter { it < pointer }
            .minOrNull()
        if (withdrawnIdx != null) {
            val ai = ayahs.indices.last { ayahStartIndex[it] <= withdrawnIdx }
            if (ai !in finalized) {
                invalidated = invalidateFrom(ai)
                pointer = withdrawnIdx
                boundaryCursor = ai
                changed = true
            }
        }

        val candidate = event.candidate
        if (event.state != "locked" || candidate == null || event.hold != null ||
            event.spanHold
        ) {
            return GateDecision(invalidated = invalidated, changed = changed)
        }

        val endIdx = wordIndex[candidate.word] ?: return GateDecision(
            invalidated = invalidated, changed = changed, rejectedJump = true,
        )
        val spanStartIdx = wordIndex[candidate.spanStart] ?: return GateDecision(
            invalidated = invalidated, changed = changed, rejectedJump = true,
        )

        if (endIdx < pointer) {
            // إعادة/رجوع بلا خطأ مؤكد: لا تقدم ولا تراجع تلقائي.
            return GateDecision(invalidated = invalidated, changed = changed)
        }

        // قلب البوابة: المدى المستمر لازم يغطي الكلمة اللي عليها الدور.
        // قفز أول كلمة -> آخر كلمة/آية تالية يبدأ بعدها، فيُرفض كله بصفر تقدم.
        if (spanStartIdx > pointer) {
            return GateDecision(
                invalidated = invalidated, changed = changed, rejectedJump = true,
            )
        }

        // ثغرة 1.0.3 (تجربة أحمد: تخطي «وهم يوقنون» وقول الآية التالية):
        // spanStart هو بداية المدى الملتقط كله من أول المقطع، لا بداية
        // الكلام الجديد، فكان يغطي المؤشر دائمًا ويمرر التخطي. العلامة
        // الحقيقية: expected يتجمد عند الكلمة المتخطاة بينما observed
        // يقفز بعدها بمسافة. في القراءة الطبيعية expected عند الكلمة
        // الملتقطة أو قبلها بكلمة/كلمتين على الأكثر أثناء التجميع السريع.
        val expectedIdx = event.expected?.let { wordIndex[it] }
        if (expectedIdx != null && expectedIdx <= pointer &&
            endIdx - expectedIdx > MAX_EXPECTED_LAG
        ) {
            return GateDecision(
                invalidated = invalidated, changed = changed, rejectedJump = true,
            )
        }
        // relocated يعني المحرك نقل موضعه لمكان آخر: لا تقدم منه أبدًا
        // إلا لو النقل عند المؤشر نفسه أو قبله.
        val relocatedIdx = event.relocatedTo?.let { wordIndex[it] }
        if (relocatedIdx != null && relocatedIdx > pointer) {
            return GateDecision(
                invalidated = invalidated, changed = changed, rejectedJump = true,
            )
        }

        val advance = endIdx + 1 - pointer
        if (advance <= 0) return GateDecision(invalidated = invalidated, changed = changed)

        // حماية إضافية من مدى مُلصق غلط يغطي آية طويلة في زمن مستحيل:
        // القراءة السريعة الصحيحة المتجمعة تمر لأن زمن الصوت نفسه يكفيها.
        val elapsed = (event.timeMs - (lastPositionTimeMs ?: clockBaseMs)).coerceAtLeast(0L)
        if (advance > BURST_WORDS && elapsed < (advance - BURST_WORDS) * MIN_MS_PER_WORD) {
            return GateDecision(
                invalidated = invalidated, changed = changed, rejectedJump = true,
            )
        }

        // تأكيد التقدم: قفزة متجمعة أكبر من كلمتين لا تُعتمد من حدث واحد؛
        // الحدث التالي لو أكد نفس الموضع أو بعده نعتمد، وإلا نفضل واقفين.
        if (advance > CONFIRM_ADVANCE_WORDS && pendingEndIdx < 0) {
            pendingEndIdx = endIdx
            pendingSinceMs = System.currentTimeMillis()
            return GateDecision(invalidated = invalidated, changed = changed)
        }
        if (pendingEndIdx >= 0 && endIdx < pendingEndIdx) {
            // لم يتأكد التقدم الكبير؛ ننساه ونكمل من المؤشر الحالي
            pendingEndIdx = -1
            if (advance > CONFIRM_ADVANCE_WORDS) {
                pendingEndIdx = endIdx
                pendingSinceMs = System.currentTimeMillis()
                return GateDecision(invalidated = invalidated, changed = changed)
            }
        }
        pendingEndIdx = -1

        pointer = endIdx + 1
        lastPositionTimeMs = event.timeMs
        changed = true
        val completed = releaseCompletions()
        return GateDecision(
            completed = completed,
            invalidated = invalidated,
            changed = changed,
        )
    }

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
                // سياسة تأكيد الخطأ: شبهة واحدة لا تعيد آية لسه فيها؛
                // نعيد فقط لو عبرنا الآية فعلًا (إتمامها في خطر) أو تكررت
                // الشبهة المستحقة في نفس الآية تأكيدًا ثانيًا.
                val crossed = pointer >= ayahStartIndex[ai] + ayahs[ai].wordCount
                val count = (suspectedCountByAyah[ai] ?: 0) + 1
                suspectedCountByAyah[ai] = count
                if (ai in finalized || ayahStartIndex[ai] > pointer ||
                    (!crossed && count < 3)
                ) {
                    suspectedDue[event.id] = event
                    if (event.timeMs > 0) suspectedSinceMs[event.id] = event.timeMs
                    return GateDecision(changed = true)
                }
                val invalidated = invalidateFrom(ai)
                suspectedDue.entries.removeAll {
                    val locAi = ayahIndexOf(it.value.location)
                    locAi != null && locAi >= ai
                }
                suspectedCountByAyah.keys.removeAll { it >= ai }
                pointer = ayahStartIndex[ai]
                boundaryCursor = ai
                lastPositionTimeMs = null
                GateDecision(
                    invalidated = invalidated,
                    resetAyah = ayahs[ai],
                    changed = true,
                )
            }
            "confirmed" -> {
                if (!seenConfirmedIds.add(event.id)) return GateDecision()
                // رجوع كاذب: مؤكد بثقة واطية (دوشة/كلام جنبه) لا يعيد
                // آية بيقراها صح؛ يتحجز الإتمام بس لحد ما يتحسم أو
                // يتأكد تاني. أخطاء الحروف عتبتها أعلى لأن الصرامة في
                // حروف الكلمة لا في نطقها الدقيق.
                val threshold = if (event.errorClass.lowercase()
                        .startsWith("consonant_")) 0.80 else 0.60
                if (event.confidence in 0.0..threshold) {
                    suspectedDue[event.id] = event
                    if (event.timeMs > 0) suspectedSinceMs[event.id] = event.timeMs
                    return GateDecision(changed = true)
                }
                if (ai in finalized) return GateDecision()
                // غلط واضح مؤكد في آية حالية/سابقة لم تُرسل: إعادة نفس الآية
                // بصريًا فقط. القرار لا يحمل نصًا ولا اهتزازًا؛ الواجهة ترجع
                // كلماتها باهتة وتنتظر قراءتها من أولها بالترتيب.
                if (ayahStartIndex[ai] > pointer) return GateDecision() // آية مستقبلية لم نصلها
                val invalidated = invalidateFrom(ai)
                suspectedDue.entries.removeAll {
                    val locAi = ayahIndexOf(it.value.location)
                    locAi != null && locAi >= ai
                }
                suspectedCountByAyah.keys.removeAll { it >= ai }
                pointer = ayahStartIndex[ai]
                boundaryCursor = ai
                lastPositionTimeMs = null
                GateDecision(
                    invalidated = invalidated,
                    resetAyah = ayahs[ai],
                    changed = true,
                )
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
    fun tick(nowMs: Long): GateDecision {
        var changed = false
        val completed = mutableListOf<GateAyah>()
        if (pendingEndIdx >= 0 && pendingSinceMs > 0 &&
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

    fun finish(): GateDecision {
        suspectedDue.clear()
        suspectedSinceMs.clear()
        suspectedCountByAyah.clear()
        pendingEndIdx = -1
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
        private const val MIN_MS_PER_WORD = 160L
        // أقصى تأخر مسموح لـexpected وراء الكلمة الملتقطة في قراءة طبيعية
        private const val MAX_EXPECTED_LAG = 3
        private const val CONFIRM_ADVANCE_WORDS = 3
        private const val PENDING_CONFIRM_TIMEOUT_MS = 1_200L
        private const val SUSPECTED_TIMEOUT_MS = 5_000L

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
