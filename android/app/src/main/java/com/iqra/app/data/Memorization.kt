package com.iqra.app.data

import org.json.JSONArray
import org.json.JSONObject

/** حفظ: آيات مخفية وتظهر كلمة كلمة. مراجعة: سور كاملة. */
enum class MemorizationMode(val id: String, val title: String) {
    MEMORIZE("memorize", "حفظ"),
    REVIEW("review", "مراجعة");

    companion object {
        fun fromId(id: String): MemorizationMode =
            entries.firstOrNull { it.id == id } ?: MEMORIZE
    }
}

/**
 * تحكم الأدمن في خانة الحفظ والمراجعة و«شجّع ابنك وبنتك».
 * الحد الأقصى للمدة مشترك مع تبرع شخص، وافتراضيه 30 يومًا.
 */
data class MemorizationConfig(
    val enabled: Boolean = true,
    val encourageEnabled: Boolean = true,
    val encourageMinGems: Long = DEFAULT_ENCOURAGE_MIN_GEMS,
    val maxDurationDays: Int = DEFAULT_MAX_DURATION_DAYS,
) {
    val encourageAllowed: Boolean get() = enabled && encourageEnabled

    fun normalized(): MemorizationConfig = copy(
        encourageMinGems = encourageMinGems.coerceIn(
            1, MAX_ENCOURAGE_MIN_GEMS,
        ),
        maxDurationDays = maxDurationDays.coerceIn(
            1, HARD_MAX_DURATION_DAYS,
        ),
    )

    fun toJson(): JSONObject = normalized().let { cfg ->
        JSONObject()
            .put("memorization_enabled", cfg.enabled)
            .put("memorization_review_enabled", cfg.enabled)
            .put("memorization_encourage_enabled", cfg.encourageEnabled)
            .put("encourage_child_enabled", cfg.encourageEnabled)
            .put(
                "memorization_encourage_min_gems",
                cfg.encourageMinGems,
            )
            .put("encourage_child_min_gems", cfg.encourageMinGems)
            .put("memorization_encourage_max_days", cfg.maxDurationDays)
            .put("encourage_child_max_days", cfg.maxDurationDays)
            .put("donation_max_duration_days", cfg.maxDurationDays)
            .put("person_donation_max_duration_days", cfg.maxDurationDays)
    }

    companion object {
        const val DEFAULT_ENCOURAGE_MIN_GEMS = 5_000L
        const val MAX_ENCOURAGE_MIN_GEMS = 1_000_000_000L
        const val DEFAULT_MAX_DURATION_DAYS = 30
        const val HARD_MAX_DURATION_DAYS = 30

        private val ENABLED_KEYS = listOf(
            "memorization_enabled",
            "memorization_review_enabled",
            "hifz_enabled",
        )
        private val ENCOURAGE_ENABLED_KEYS = listOf(
            "memorization_encourage_enabled",
            "encourage_child_enabled",
            "child_encouragement_enabled",
            "memorization_child_encouragement_enabled",
        )
        private val ENCOURAGE_MIN_KEYS = listOf(
            "memorization_encourage_min_gems",
            "encourage_child_min_gems",
            "child_encouragement_min_gems",
        )
        private val MAX_DAYS_KEYS = listOf(
            "memorization_encourage_max_days",
            "encourage_child_max_days",
            "child_encouragement_max_days",
            "donation_max_duration_days",
            "person_donation_max_duration_days",
            "donations_max_duration_days",
        )

        fun fromJson(
            obj: JSONObject?,
            fallback: MemorizationConfig = MemorizationConfig(),
        ): MemorizationConfig? {
            if (obj == null) return null
            val keys = ENABLED_KEYS + ENCOURAGE_ENABLED_KEYS +
                ENCOURAGE_MIN_KEYS + MAX_DAYS_KEYS
            if (keys.none { obj.has(it) && !obj.isNull(it) }) return null
            fun boolValue(
                candidates: List<String>,
                default: Boolean,
            ): Boolean = candidates.firstOrNull {
                obj.has(it) && !obj.isNull(it)
            }?.let { obj.optBoolean(it, default) } ?: default
            fun longValue(
                candidates: List<String>,
                default: Long,
            ): Long = candidates.firstOrNull {
                obj.has(it) && !obj.isNull(it)
            }?.let { obj.optLong(it, default) } ?: default
            return MemorizationConfig(
                enabled = boolValue(ENABLED_KEYS, fallback.enabled),
                encourageEnabled = boolValue(
                    ENCOURAGE_ENABLED_KEYS,
                    fallback.encourageEnabled,
                ),
                encourageMinGems = longValue(
                    ENCOURAGE_MIN_KEYS,
                    fallback.encourageMinGems,
                ),
                maxDurationDays = longValue(
                    MAX_DAYS_KEYS,
                    fallback.maxDurationDays.toLong(),
                ).toInt(),
            ).normalized()
        }
    }
}

/**
 * اختيار جلسة حفظ/مراجعة.
 *
 * الحفظ من سورة واحدة يقدر يحدد آية البداية والنهاية. الحفظ أو
 * المراجعة من سورة لسورة ياخد السور كاملة. المراجعة لا تستخدم
 * أرقام آيات أصلًا حتى لو وصلت من بيانات قديمة.
 */
data class MemorizationSelection(
    val mode: MemorizationMode = MemorizationMode.MEMORIZE,
    val fromSurah: Int = 112,
    val toSurah: Int = 112,
    val fromAyah: Int = 1,
    val toAyah: Int = 4,
    val repetitions: Int = 3,
) {
    fun normalized(): MemorizationSelection {
        val firstSurah = minOf(fromSurah, toSurah).coerceIn(1, 114)
        val lastSurah = maxOf(fromSurah, toSurah).coerceIn(1, 114)
        val single = firstSurah == lastSurah
        val firstAyah = if (mode == MemorizationMode.MEMORIZE && single) {
            minOf(fromAyah, toAyah).coerceIn(1, AYAH_COUNTS[firstSurah - 1])
        } else 1
        val lastAyah = if (mode == MemorizationMode.MEMORIZE && single) {
            maxOf(fromAyah, toAyah).coerceIn(firstAyah, AYAH_COUNTS[lastSurah - 1])
        } else AYAH_COUNTS[lastSurah - 1]
        return copy(
            fromSurah = firstSurah,
            toSurah = lastSurah,
            fromAyah = firstAyah,
            toAyah = lastAyah,
            repetitions = repetitions.coerceIn(1, MAX_REPETITIONS),
        )
    }

    /** كل آيات الاختيار بالترتيب، من غير أي قفز أو اختيار سورة خارج النطاق. */
    fun refs(): List<Pair<Int, Int>> {
        val s = normalized()
        val out = ArrayList<Pair<Int, Int>>()
        for (surah in s.fromSurah..s.toSurah) {
            val first = if (surah == s.fromSurah) s.fromAyah else 1
            val last = if (surah == s.toSurah) s.toAyah else AYAH_COUNTS[surah - 1]
            for (ayah in first..last) out += surah to ayah
        }
        return out
    }

    fun rangeText(surahName: (Int) -> String): String {
        val s = normalized()
        return if (s.fromSurah == s.toSurah) {
            if (s.mode == MemorizationMode.MEMORIZE) {
                "سورة ${surahName(s.fromSurah)}، من آية ${fmt(s.fromAyah)} لآية ${fmt(s.toAyah)}"
            } else {
                "سورة ${surahName(s.fromSurah)} كاملة"
            }
        } else {
            "من سورة ${surahName(s.fromSurah)} لسورة ${surahName(s.toSurah)}"
        }
    }

    fun toJson(): JSONObject {
        val s = normalized()
        return JSONObject()
            .put("mode", s.mode.id)
            .put("from_surah", s.fromSurah)
            .put("to_surah", s.toSurah)
            .put("from_ayah", s.fromAyah)
            .put("to_ayah", s.toAyah)
            .put("repetitions", s.repetitions)
    }

    companion object {
        const val MAX_REPETITIONS = 100

        fun fromJson(obj: JSONObject?): MemorizationSelection {
            if (obj == null) return MemorizationSelection()
            return MemorizationSelection(
                mode = MemorizationMode.fromId(obj.strOf("mode", "type")),
                fromSurah = obj.intOf("from_surah", "surah_from", default = 112),
                toSurah = obj.intOf("to_surah", "surah_to", default = 112),
                fromAyah = obj.intOf("from_ayah", "ayah_from", default = 1),
                toAyah = obj.intOf("to_ayah", "ayah_to", default = 4),
                repetitions = obj.intOf(
                    "repetitions", "repetitions_target", "repeat_count",
                    default = 3,
                ),
            ).normalized()
        }
    }
}


/**
 * اختيارات وموضع وقوف وضع واحد. يفضل محفوظًا على الجهاز لكل
 * حساب لحد ما المستخدم يغير الاختيار بنفسه؛ تغيير الاختيار
 * يبدأ العداد والموضع من أول الاختيار الجديد.
 */
data class MemorizationCheckpoint(
    val selection: MemorizationSelection = MemorizationSelection(),
    val singleSurah: Boolean = true,
    val completedRounds: Int = 0,
    val currentSurah: Int = selection.normalized().fromSurah,
    val currentAyah: Int = selection.normalized().fromAyah,
    val currentWord: Int = 0,
    val doneKeys: Set<String> = emptySet(),
    val completed: Boolean = false,
) {
    fun normalized(): MemorizationCheckpoint {
        val sel = selection.normalized()
        val refs = sel.refs()
        val current = (currentSurah to currentAyah)
            .takeIf { it in refs } ?: refs.first()
        val currentIndex = refs.indexOf(current)
        val cleanDone = doneKeys.filter { key ->
            val parts = key.split(":")
            val ref = (parts.getOrNull(0)?.toIntOrNull() ?: 0) to
                (parts.getOrNull(1)?.toIntOrNull() ?: 0)
            parts.size == 2 && ref in refs &&
                refs.indexOf(ref) < currentIndex
        }.toSet()
        val rounds = completedRounds.coerceIn(0, sel.repetitions)
        return copy(
            selection = sel,
            singleSurah = singleSurah || sel.fromSurah == sel.toSurah,
            completedRounds = rounds,
            currentSurah = current.first,
            currentAyah = current.second,
            currentWord = currentWord.coerceIn(0, 1_000),
            doneKeys = cleanDone,
            completed = completed || rounds >= sel.repetitions,
        )
    }

    val hasProgress: Boolean
        get() {
            val c = normalized()
            val first = c.selection.refs().first()
            return !c.completed && (c.completedRounds > 0 ||
                c.currentSurah != first.first ||
                c.currentAyah != first.second || c.currentWord > 0)
        }

    fun resetFor(
        newSelection: MemorizationSelection,
        newSingleSurah: Boolean,
    ): MemorizationCheckpoint {
        val sel = newSelection.normalized()
        return MemorizationCheckpoint(
            selection = sel,
            singleSurah = newSingleSurah,
            currentSurah = sel.fromSurah,
            currentAyah = sel.fromAyah,
        ).normalized()
    }

    fun toJson(): JSONObject {
        val c = normalized()
        return JSONObject()
            .put("selection", c.selection.toJson())
            .put("single_surah", c.singleSurah)
            .put("completed_rounds", c.completedRounds)
            .put("current_surah", c.currentSurah)
            .put("current_ayah", c.currentAyah)
            .put("current_word", c.currentWord)
            .put("done_keys", JSONArray(c.doneKeys.sorted()))
            .put("completed", c.completed)
    }

    companion object {
        fun fromJson(
            obj: JSONObject?,
            fallbackMode: MemorizationMode,
        ): MemorizationCheckpoint {
            if (obj == null) {
                return MemorizationCheckpoint(
                    selection = MemorizationSelection(mode = fallbackMode),
                ).normalized()
            }
            val selectionObj = obj.optJSONObject("selection") ?: obj
            val selection = MemorizationSelection.fromJson(selectionObj)
                .copy(mode = fallbackMode).normalized()
            val done = obj.optJSONArray("done_keys")?.let { arr ->
                List(arr.length()) { arr.optString(it) }
                    .filter { it.isNotBlank() }.toSet()
            } ?: emptySet()
            return MemorizationCheckpoint(
                selection = selection,
                singleSurah = obj.boolOf(
                    "single_surah", default = selection.fromSurah == selection.toSurah,
                ),
                completedRounds = obj.intOf("completed_rounds"),
                currentSurah = obj.intOf(
                    "current_surah", default = selection.fromSurah,
                ),
                currentAyah = obj.intOf(
                    "current_ayah", default = selection.fromAyah,
                ),
                currentWord = obj.intOf("current_word"),
                doneKeys = done,
                completed = obj.boolOf("completed"),
            ).normalized()
        }
    }
}

/** اختيارات الحفظ والمراجعة منفصلة، وآخر وضع اختاره المستخدم. */
data class MemorizationPreferences(
    val lastMode: MemorizationMode = MemorizationMode.MEMORIZE,
    val memorize: MemorizationCheckpoint = MemorizationCheckpoint(),
    val review: MemorizationCheckpoint = MemorizationCheckpoint(
        selection = MemorizationSelection(mode = MemorizationMode.REVIEW),
    ),
) {
    fun checkpoint(mode: MemorizationMode): MemorizationCheckpoint =
        if (mode == MemorizationMode.MEMORIZE) memorize else review

    fun withCheckpoint(
        checkpoint: MemorizationCheckpoint,
    ): MemorizationPreferences {
        val c = checkpoint.normalized()
        return if (c.selection.mode == MemorizationMode.MEMORIZE) {
            copy(lastMode = c.selection.mode, memorize = c)
        } else {
            copy(lastMode = c.selection.mode, review = c)
        }
    }

    fun toJson(): JSONObject = JSONObject()
        .put("last_mode", lastMode.id)
        .put("memorize", memorize.normalized().toJson())
        .put("review", review.normalized().toJson())

    companion object {
        fun fromJson(obj: JSONObject?): MemorizationPreferences {
            if (obj == null) return MemorizationPreferences()
            return MemorizationPreferences(
                lastMode = MemorizationMode.fromId(obj.strOf("last_mode")),
                memorize = MemorizationCheckpoint.fromJson(
                    obj.optJSONObject("memorize"),
                    MemorizationMode.MEMORIZE,
                ),
                review = MemorizationCheckpoint.fromJson(
                    obj.optJSONObject("review"),
                    MemorizationMode.REVIEW,
                ),
            )
        }
    }
}

/** سجل جلسة واحدة. لا جواهر ولا خبرة ولا ليفل في أي حقل هنا. */
data class MemorizationSessionLog(
    val id: String,
    val username: String = "",
    val email: String = "",
    val displayName: String = "",
    val selection: MemorizationSelection = MemorizationSelection(),
    val repetitionsCompleted: Int = 0,
    val startedAtMs: Long = 0,
    val endedAtMs: Long = 0,
    val durationMs: Long = 0,
    val completed: Boolean = false,
    val actualStartSurah: Int = 0,
    val actualStartAyah: Int = 0,
    val stoppedSurah: Int = 0,
    val stoppedAyah: Int = 0,
    val stoppedWord: Int = 0,
    val hintCounts: Map<String, Int> = emptyMap(),
    val encouragementTaskId: String = "",
    val pendingSync: Boolean = true,
) {
    val mode: MemorizationMode get() = selection.mode
    val hasExactPosition: Boolean
        get() = actualStartSurah in 1..114 && actualStartAyah > 0 &&
            stoppedSurah in 1..114 && stoppedAyah > 0
    val hintTotal: Int get() = hintCounts.values.sum()
    /** جلسة مهمة ولي أمر: الابن يشوفها لكن ما يقدرش يحذفها. */
    val protectedFromRecipientDelete: Boolean
        get() = encouragementTaskId.isNotBlank()
    val mostHintAyah: Pair<String, Int>?
        get() = hintCounts.entries
            .filter { it.value > 0 }
            .maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }
                .thenBy { it.key })
            ?.let { it.key to it.value }
    val expiresAtMs: Long
        get() = maxOf(startedAtMs, endedAtMs) + RETENTION_MS

    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs in 1..nowMs

    fun normalized(): MemorizationSessionLog {
        val sel = selection.normalized()
        val cleanHints = if (sel.mode == MemorizationMode.REVIEW) {
            emptyMap()
        } else {
            hintCounts.filterKeys { key ->
                val parts = key.split(":")
                val surah = parts.getOrNull(0)?.toIntOrNull() ?: 0
                val ayah = parts.getOrNull(1)?.toIntOrNull() ?: 0
                parts.size == 2 && surah in 1..114 &&
                    ayah in 1..AYAH_COUNTS[surah - 1]
            }.mapValues { it.value.coerceIn(0, 100_000) }
                .filterValues { it > 0 }
                .entries.sortedByDescending { it.value }
                .take(500)
                .associate { it.key to it.value }
        }
        val refs = sel.refs()
        fun exactRef(surah: Int, ayah: Int): Pair<Int, Int> =
            if ((surah to ayah) in refs) surah to ayah else 0 to 0
        val exactStart = exactRef(actualStartSurah, actualStartAyah)
        val exactStop = exactRef(stoppedSurah, stoppedAyah)
        val safeEnded = maxOf(endedAtMs, startedAtMs)
        return copy(
            selection = sel,
            repetitionsCompleted = repetitionsCompleted
                .coerceIn(0, sel.repetitions),
            endedAtMs = safeEnded,
            durationMs = when {
                durationMs > 0 -> durationMs.coerceAtMost(MAX_DURATION_MS)
                safeEnded > startedAtMs -> (safeEnded - startedAtMs)
                    .coerceAtMost(MAX_DURATION_MS)
                else -> 0
            },
            actualStartSurah = exactStart.first,
            actualStartAyah = exactStart.second,
            stoppedSurah = exactStop.first,
            stoppedAyah = exactStop.second,
            stoppedWord = if (exactStop.first == 0) 0
                else stoppedWord.coerceIn(0, 1_000),
            hintCounts = cleanHints,
            encouragementTaskId = encouragementTaskId.trim().take(128),
        )
    }

    fun toJson(): JSONObject {
        val log = normalized()
        return JSONObject()
            .put("id", log.id)
            .put("username", log.username)
            .put("email", log.email.ifBlank { log.username })
            .put("display_name", log.displayName)
            .put("mode", log.selection.mode.id)
            .put("from_surah", log.selection.fromSurah)
            .put("to_surah", log.selection.toSurah)
            .put("from_ayah", log.selection.fromAyah)
            .put("to_ayah", log.selection.toAyah)
            .put("repetitions_target", log.selection.repetitions)
            .put("repetitions_completed", log.repetitionsCompleted)
            .put("started_at_ms", log.startedAtMs)
            .put("ended_at_ms", log.endedAtMs)
            .put("duration_ms", log.durationMs)
            .put("completed", log.completed)
            .put("actual_start_surah", log.actualStartSurah)
            .put("actual_start_ayah", log.actualStartAyah)
            .put("stopped_surah", log.stoppedSurah)
            .put("stopped_ayah", log.stoppedAyah)
            .put("stopped_word", log.stoppedWord)
            .put("hint_total", log.hintTotal)
            .put(
                "hint_counts",
                JSONObject().also { obj ->
                    log.hintCounts.toSortedMap().forEach { (k, v) -> obj.put(k, v) }
                },
            )
            .put("expires_at_ms", log.expiresAtMs)
            .put("encouragement_task_id", log.encouragementTaskId)
            .put(
                "protected_from_recipient_delete",
                log.protectedFromRecipientDelete,
            )
            .put("pending_sync", log.pendingSync)
    }

    companion object {
        const val RETENTION_MS = 30L * 24 * 60 * 60 * 1000
        const val MAX_DURATION_MS = 7L * 24 * 60 * 60 * 1000
        const val MAX_LOCAL_LOGS = 500

        fun fromJson(obj: JSONObject?): MemorizationSessionLog? {
            if (obj == null) return null
            val id = obj.strOf("id", "_id", "session_id")
            if (id.isBlank()) return null
            val hints = mutableMapOf<String, Int>()
            val hintObj = obj.optJSONObject("hint_counts")
                ?: obj.optJSONObject("hints_by_ayah")
                ?: obj.optJSONObject("reciter_hints")
            if (hintObj != null) {
                val keys = hintObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val count = hintObj.optInt(key, 0)
                    if (count > 0) hints[key] = count
                }
            }
            val hintArr = obj.optJSONArray("hint_uses")
                ?: obj.optJSONArray("reciter_hint_uses")
            if (hintArr != null) {
                for (i in 0 until hintArr.length()) {
                    val item = hintArr.optJSONObject(i) ?: continue
                    val surah = item.intOf("surah")
                    val ayah = item.intOf("ayah")
                    val count = item.intOf("count", "uses", default = 1)
                    if (surah in 1..114 && ayah > 0 && count > 0) {
                        val key = "$surah:$ayah"
                        hints[key] = (hints[key] ?: 0) + count
                    }
                }
            }
            val started = obj.longOf("started_at_ms", "start_ms")
                .takeIf { it > 0 }
                ?: parseServerMillis(obj.strOf("started_at", "start_at", "created_at"))
            val ended = obj.longOf("ended_at_ms", "end_ms", "finished_at_ms")
                .takeIf { it > 0 }
                ?: parseServerMillis(obj.strOf("ended_at", "finished_at", "end_at"))
            return MemorizationSessionLog(
                id = id,
                username = obj.strOf("username", "user_username", "email"),
                email = obj.strOf("email", "username"),
                displayName = obj.strOf("display_name", "name"),
                selection = MemorizationSelection.fromJson(obj),
                repetitionsCompleted = obj.intOf(
                    "repetitions_completed", "completed_repetitions",
                ),
                startedAtMs = started,
                endedAtMs = ended,
                durationMs = obj.longOf("duration_ms"),
                completed = obj.boolOf("completed", "is_completed"),
                actualStartSurah = obj.intOf(
                    "actual_start_surah", "read_from_surah", "started_surah",
                ),
                actualStartAyah = obj.intOf(
                    "actual_start_ayah", "read_from_ayah", "started_ayah",
                ),
                stoppedSurah = obj.intOf(
                    "stopped_surah", "stopped_at_surah", "ended_surah",
                ),
                stoppedAyah = obj.intOf(
                    "stopped_ayah", "stopped_at_ayah", "ended_ayah",
                ),
                stoppedWord = obj.intOf(
                    "stopped_word", "stopped_at_word", "ended_word",
                ),
                hintCounts = hints,
                encouragementTaskId = obj.strOf(
                    "encouragement_task_id", "task_id",
                    "child_encouragement_task_id",
                ),
                pendingSync = obj.boolOf("pending_sync", default = false),
            ).normalized()
        }

        fun listFromJson(array: JSONArray?): List<MemorizationSessionLog> {
            if (array == null) return emptyList()
            return List(array.length()) { array.optJSONObject(it) }
                .mapNotNull { fromJson(it) }
        }

        fun listToJson(logs: List<MemorizationSessionLog>): JSONArray =
            JSONArray().also { arr -> logs.forEach { arr.put(it.toJson()) } }

        /** أحدث الأول، وحذف ما عدى شهر، وسقف محلي خفيف على الجهاز. */
        fun prune(
            logs: List<MemorizationSessionLog>,
            nowMs: Long = System.currentTimeMillis(),
        ): List<MemorizationSessionLog> = logs
            .map { it.normalized() }
            .filter { it.protectedFromRecipientDelete || !it.isExpired(nowMs) }
            .distinctBy { it.id }
            .sortedByDescending { maxOf(it.endedAtMs, it.startedAtMs) }
            .take(MAX_LOCAL_LOGS)
    }
}

/** نسبة التقدم الكلية شاملة كل مرات التكرار، من 0 ل100. */
fun memorizationProgressPercent(
    completedRounds: Int,
    wordsBeforeCurrent: Int,
    currentWord: Int,
    wordsPerRound: Int,
    repetitions: Int,
): Int {
    if (wordsPerRound <= 0 || repetitions <= 0) return 0
    val total = wordsPerRound.toLong() * repetitions.toLong()
    val done = completedRounds.toLong() * wordsPerRound.toLong() +
        wordsBeforeCurrent.toLong() + currentWord.toLong()
    return ((done.coerceIn(0, total) * 100) / total).toInt()
}
