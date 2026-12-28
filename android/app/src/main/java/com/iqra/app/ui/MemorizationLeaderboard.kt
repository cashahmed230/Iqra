package com.iqra.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.app.AppState
import com.iqra.app.data.Api
import com.iqra.app.data.ApiException
import com.iqra.app.data.fmt
import com.iqra.app.data.longOf
import com.iqra.app.data.strOf
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * ترتيب الحفظ والمراجعة: نفس فكرة ترتيب القراءة بالضبط،
 * الفرق إن الترتيب بعدد التفاح (كل آية حفظ أو مراجعة مكتملة
 * بالبوابة = تفاحة) والمكافأة جواهر. تحكم مستقل للأدمن في
 * التشغيل والنسبة وعدد الفائزين ونسبة كل مركز، بنفس
 * الافتراضي: شغال، صندوق 0.10%، أول 3 بنسب 50/30/20.
 * الصندوق نسبة من جواهر قراءة الفترة زي ترتيب القراءة،
 * فالمكافأة نفس مكافأة القراءة. التفاح نفسه ما يزوّدش
 * جواهر ولا ليفل ولا ترتيب قراءة.
 */
data class MemorizationLeaderboardConfig(
    val enabled: Boolean = true,
    val totalPercent: Double = 0.10,
    val winnerCount: Int = 3,
    val shares: List<Double> = listOf(50.0, 30.0, 20.0),
) {
    fun normalized(): MemorizationLeaderboardConfig {
        val base = LeaderboardRewardConfig(
            enabled, totalPercent, winnerCount, shares,
        ).normalized()
        return MemorizationLeaderboardConfig(
            base.enabled, base.totalPercent, base.winnerCount, base.shares,
        )
    }

    fun asRewardConfig(): LeaderboardRewardConfig = normalized().let {
        LeaderboardRewardConfig(
            it.enabled, it.totalPercent, it.winnerCount, it.shares,
        )
    }

    fun toJson(): JSONObject = normalized().let { cfg ->
        JSONObject()
            .put("memorization_leaderboard_enabled", cfg.enabled)
            .put(
                "memorization_leaderboard_reward_total_percent",
                cfg.totalPercent,
            )
            .put(
                "memorization_leaderboard_reward_winner_count",
                cfg.winnerCount,
            )
            .put(
                "memorization_leaderboard_reward_shares",
                JSONArray().also { arr -> cfg.shares.forEach { arr.put(it) } },
            )
    }

    companion object {
        fun fromJson(obj: JSONObject?): MemorizationLeaderboardConfig? {
            if (obj == null) return null
            val hasAny = obj.has("memorization_leaderboard_enabled") ||
                obj.has("memorization_leaderboard_reward_total_percent") ||
                obj.has("memorization_leaderboard_reward_winner_count") ||
                obj.has("memorization_leaderboard_reward_shares")
            if (!hasAny) return null
            val count = obj.optInt(
                "memorization_leaderboard_reward_winner_count", 3,
            ).coerceIn(1, LeaderboardRewardConfig.MAX_WINNER_COUNT)
            val arr = obj.optJSONArray(
                "memorization_leaderboard_reward_shares",
            )
            return MemorizationLeaderboardConfig(
                enabled = obj.optBoolean(
                    "memorization_leaderboard_enabled", true,
                ),
                totalPercent = obj.optDouble(
                    "memorization_leaderboard_reward_total_percent", 0.10,
                ),
                winnerCount = count,
                shares = if (arr == null) {
                    LeaderboardRewardConfig.defaultShares(count)
                } else {
                    List(arr.length()) { arr.optDouble(it, 0.0) }
                },
            ).normalized()
        }
    }
}

/**
 * شارات التوالي الدائمة: مستويات 2 و7 و10 و20 مرة أول على
 * التوالي. الشارة تفضل مع صاحبها حتى لو التوالي اتصفر بعدها،
 * وآخر شارة وصلها هي اللي تظهر تحت اسمه في الترتيب. تحفيز
 * بس، من غير أي جواهر زيادة.
 */
internal data class StreakBadge(val level: Long, val title: String)

internal fun streakBadgeFor(streak: Long): StreakBadge? = when {
    streak >= 20 -> StreakBadge(20, "👑 أسطورة الصدارة ×20")
    streak >= 10 -> StreakBadge(10, "💎 نجم الصدارة ×10")
    streak >= 7 -> StreakBadge(7, "🌟 أسبوع كامل في الصدارة")
    streak >= 2 -> StreakBadge(2, "🔥 توالي الصدارة ×2")
    else -> null
}

/** أعلى توالي وصل له، من الخادم أو التوالي الحالي أيهما أكبر. */
internal fun JSONObject.highestStreak(): Long = maxOf(
    longOf("highest_streak", "best_streak", "max_streak"),
    firstStreak(),
)

/** آخر شارة دائمة: من الخادم لو بعتها، وإلا من أعلى توالي. */
internal fun JSONObject.latestBadge(): StreakBadge? {
    val badge = optJSONObject("latest_badge") ?: optJSONObject("badge")
    val title = badge?.strOf("title", "name").orEmpty()
    if (title.isNotBlank()) {
        return StreakBadge(badge?.longOf("level") ?: 0L, title)
    }
    val level = longOf("badge_level", "latest_badge_level")
    return streakBadgeFor(maxOf(level, highestStreak()))
}

/** شارة دائمة حلوة تخطف العين تحت الاسم، آخر شارة بس. */
@Composable
internal fun LatestBadgePill(row: JSONObject, onPodium: Boolean = false) {
    val badge = row.latestBadge() ?: return
    Box(
        Modifier.fillMaxWidth().heightIn(min = 36.dp)
            .clip(RoundedCornerShape(50))
            .background(
                Brush.horizontalGradient(
                    if (onPodium) {
                        listOf(
                            Color.White.copy(alpha = 0.34f),
                            Color.White.copy(alpha = 0.16f),
                        )
                    } else {
                        listOf(Color(0xFFFFF3C4), Color(0xFFFFD54F))
                    },
                ),
            )
            .border(
                1.dp,
                if (onPodium) Color.White.copy(alpha = 0.65f)
                else Color(0xFFC9A227),
                RoundedCornerShape(50),
            )
            .padding(horizontal = 5.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            badge.title,
            color = if (onPodium) Color.White else Color(0xFF7C4A03),
            fontWeight = FontWeight.ExtraBold,
            fontSize = if (onPodium) 10.sp else 12.sp,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
        )
    }
}

/** لقب الأول في الحفظ والمراجعة تحت اسمه. */
@Composable
internal fun MemorizationChampionTitle(onPodium: Boolean = false) {
    Text(
        "🍎🏆 بطل الحفظ والمراجعة",
        color = if (onPodium) Color.White else Color(0xFF166534),
        fontWeight = FontWeight.ExtraBold,
        fontSize = if (onPodium) 11.sp else 12.5.sp,
        maxLines = 1,
        softWrap = false,
        textAlign = TextAlign.Center,
    )
}

/**
 * ملف عام لأي شخص في الترتيب: صورة واسم وليفل وختم كام مرة
 * وواقف عند سورة وآية وشاراته وأعلى توالي بس. خصوصية مقفولة:
 * ما يظهرش بريد ولا سجل دخول ولا آخر فتح ولا رصيد أبدًا، حتى
 * لو الخادم بعتها بالغلط، لأن العرض بيقرأ الحقول دي بس.
 */
@Composable
internal fun PublicProfileDialog(
    state: AppState,
    row: JSONObject,
    onClose: () -> Unit,
    onAdminDetail: ((String) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var profile by remember(row) { mutableStateOf(row) }
    val username = row.strOf("username", "user")
    LaunchedEffect(username) {
        if (username.isNotBlank()) {
            runCatching { Api.publicProfile(username) }
                .onSuccess { data ->
                    val fetched = data.optJSONObject("profile")
                        ?: data.optJSONObject("user") ?: data
                    // دمج آمن: الحقول العامة بس تتاخد من الرد.
                    val merged = JSONObject(row.toString())
                    listOf(
                        "display_name", "avatar_url", "level",
                        "khatm_count", "completed_khatmas", "khatma",
                        "current_surah", "current_ayah", "surah", "ayah",
                        "first_streak", "highest_streak", "best_streak",
                        "badge_level", "latest_badge_level",
                    ).forEach { key ->
                        if (fetched.has(key) && !fetched.isNull(key)) {
                            merged.put(key, fetched.opt(key))
                        }
                    }
                    fetched.optJSONArray("badges")?.let {
                        merged.put("badges", it)
                    }
                    fetched.optJSONObject("latest_badge")?.let {
                        merged.put("latest_badge", it)
                    }
                    profile = merged
                }
        }
    }
    val displayName = profile.strOf("display_name")
        .ifBlank { username.substringBefore("@") }
    val isMe = username == state.me?.username
    val level = profile.longOf("level", default = -1)
    val khatmCount = when {
        profile.has("khatm_count") -> profile.longOf("khatm_count")
        profile.has("completed_khatmas") ->
            profile.longOf("completed_khatmas")
        profile.has("khatma") ->
            (profile.longOf("khatma", default = 1) - 1).coerceAtLeast(0)
        else -> -1L
    }
    val surah = profile.longOf("current_surah", "surah", default = 0)
        .toInt()
    val ayah = profile.longOf("current_ayah", "ayah", default = 0)
    val highest = profile.highestStreak()
    val badges = buildList {
        val arr = profile.optJSONArray("badges")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i)
                val title = item?.strOf("title", "name")
                    ?: arr.optString(i)
                if (title.isNotBlank()) add(title)
            }
        }
        if (isEmpty()) {
            listOf(20L, 10L, 7L, 2L)
                .filter { highest >= it }
                .mapNotNull { streakBadgeFor(it)?.title }
                .forEach { add(it) }
        }
    }.distinct()

    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Text(
                if (isMe) "$displayName (أنت)" else displayName,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        text = {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                FramedAvatar(
                    displayName.ifBlank { "؟" },
                    profile.strOf("avatar_url").ifBlank { null },
                    profile.longOf("rank", default = 0), 64,
                )
                Spacer(Modifier.height(10.dp))
                profile.latestBadge()?.let { badge ->
                    Text(
                        badge.title,
                        color = Color(0xFF7C4A03),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                if (level >= 0) {
                    Text(
                        "ليفل ${fmt(level)}",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                    )
                }
                if (khatmCount >= 0) {
                    Text(
                        "ختم القرآن ${fmt(khatmCount)} " +
                            if (khatmCount == 1L) "مرة" else "مرات",
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (surah in 1..114 && ayah > 0) {
                    Text(
                        "واقف عند سورة ${surahDisplayName(surah)} " +
                            "آية ${fmt(ayah)}",
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (highest > 0) {
                    Text(
                        "أعلى توالي أول: ${fmt(highest)} " +
                            if (highest == 1L) "مرة" else "مرات",
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFC2410C),
                    )
                }
                if (badges.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "شاراته الدائمة",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    badges.forEach { title ->
                        Box(
                            Modifier.fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            Color(0xFFFFF3C4),
                                            Color(0xFFFFD54F),
                                        ),
                                    ),
                                )
                                .border(
                                    1.dp, Color(0xFFC9A227),
                                    RoundedCornerShape(50),
                                )
                                .padding(vertical = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                title,
                                color = Color(0xFF7C4A03),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (state.me?.isAdmin == true && onAdminDetail != null &&
                    username.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { onAdminDetail(username) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            "تفاصيل الأدمن",
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onClose) {
                Text("قفل", fontWeight = FontWeight.ExtraBold)
            }
        },
    )
}

/**
 * زرار «دعم» أخضر صغير لأول 3 بس في الترتيبين. المستخدم حر
 * يدعم التلاتة كلهم، مرة واحدة لكل شخص في كل فترة وكل
 * ترتيب، والدعم يتصفر مع تجديد الفترة. دعم النفس ممنوع.
 * الضغط يزود قلب ويظهر «دعم = العدد» + أيقونة قلب.
 */
@Composable
internal fun LeaderboardSupportPill(
    state: AppState,
    board: String,
    period: String,
    row: JSONObject,
    onPodium: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val recipient = row.strOf("username", "user")
    if (recipient.isBlank()) return
    val isMe = recipient == state.me?.username
    val serverCount = row.longOf(
        "support_count", "supports", "hearts",
    )
    val supported = state.hasSupported(board, period, recipient) ||
        row.optBoolean("supported_by_me", false)
    val count = state.supportCount(board, period, recipient, serverCount)
    Box(
        Modifier.fillMaxWidth().heightIn(min = 36.dp)
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    supported -> Color(0xFF166534)
                    isMe -> Color(0xFF16A34A).copy(alpha = 0.45f)
                    else -> Color(0xFF16A34A)
                },
            )
            .border(
                1.dp,
                if (onPodium) Color.White.copy(alpha = 0.65f)
                else Color(0xFF86EFAC),
                RoundedCornerShape(50),
            )
            .then(
                if (!supported && !isMe) {
                    Modifier.clickable {
                        if (state.recordLeaderboardSupport(
                                board, period, recipient, serverCount,
                            )) {
                            scope.launch {
                                try {
                                    val res = Api.supportLeaderboard(
                                        board, period, recipient,
                                    )
                                    state.applyServerSupportCount(
                                        board, period, recipient,
                                        res.longOf("support_count"),
                                    )
                                } catch (e: ApiException) {
                                    // رفض صريح بس يرجع الدعم؛
                                    // قطع نت بعد إعادة المحاولة
                                    // يفضل محلي ويتزامن لوحده مع
                                    // تحديث الترتيب الجاي.
                                    if (e.code in setOf(400, 403, 409, 422)) {
                                        state.rollbackLeaderboardSupport(
                                            board, period, recipient,
                                        )
                                        // أول 3 اتبدلوا: حدّث على
                                        // طول عشان الضغطة الجاية
                                        // تبقى على اللي ظاهر فعلًا
                                        if (board == "memorization") {
                                            state.refreshMemorizationLeaderboard(period)
                                        } else {
                                            state.refreshLeaderboard(period)
                                        }
                                    }
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }
                } else Modifier,
            )
            .padding(horizontal = 5.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (supported) "✓ دعم = ${fmt(count)} ❤️" else "دعم = ${fmt(count)} ❤️",
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = if (onPodium) 11.sp else 12.5.sp,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * «متابعة» زرقا تشد النظر جنب الشخص في الترتيب. ضغطة بتأكيد،
 * ويقدر يلغيها بتأكيد. الإشعار عند انتهاء قراءة المتابَع بس،
 * مش كل دخول وخروج. متابعة النفس ممنوعة.
 */
@Composable
internal fun LeaderboardFollowPill(
    state: AppState,
    row: JSONObject,
    onPodium: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val target = row.strOf("username", "user")
    if (target.isBlank() || target == state.me?.username) return
    val displayName = row.strOf("display_name")
        .ifBlank { target.substringBefore("@") }
    val serverFollowing = row.optBoolean("followed_by_me", false)
    // فعل المستخدم الفوري يغلب صف خادم قديم لحد ما الصف يتحدث،
    // فإلغاء متابعة الخادم قالها ما يفضلش شكله «بتتابعه».
    var followOverride by remember(target, serverFollowing) {
        mutableStateOf<Boolean?>(null)
    }
    val following = followOverride ?: (state.isFollowing(target) ||
        serverFollowing)
    var confirm by remember(target) { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth().heightIn(min = 36.dp)
            .clip(RoundedCornerShape(50))
            .background(
                Brush.horizontalGradient(
                    if (following) listOf(Color(0xFF1E40AF), Color(0xFF1D4ED8))
                    else listOf(Color(0xFF2563EB), Color(0xFF38BDF8)),
                ),
            )
            .border(
                1.dp,
                if (onPodium) Color.White.copy(alpha = 0.75f)
                else Color(0xFF93C5FD),
                RoundedCornerShape(50),
            )
            .clickable { confirm = true }
            .padding(horizontal = 5.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (following) "✓ بتتابعه" else "＋ متابعة",
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = if (onPodium) 11.sp else 12.5.sp,
            maxLines = 1, softWrap = false,
            textAlign = TextAlign.Center,
        )
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = {
                Text(
                    if (following) "إلغاء متابعة $displayName؟"
                    else "متابعة $displayName؟",
                    fontWeight = FontWeight.ExtraBold,
                )
            },
            text = {
                Text(
                    if (following) {
                        "مش هيوصلك إشعار لما يخلص قراءته."
                    } else {
                        "هيوصلك إشعار بس لما يخلص قراءته خالص " +
                            "ويقرأ إيه، مش كل دخول وخروج."
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    val next = !following
                    if (state.setFollowing(target, next)) {
                        followOverride = next
                        scope.launch {
                            try {
                                Api.setFollowing(target, next)
                            } catch (e: ApiException) {
                                if (e.code in setOf(400, 403, 409)) {
                                    state.setFollowing(target, !next)
                                    followOverride = !next
                                }
                            } catch (_: Exception) {
                            }
                        }
                    }
                }) {
                    Text(
                        if (following) "نعم، إلغاء المتابعة"
                        else "نعم، متابعة",
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF2563EB),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) {
                    Text("لا", fontWeight = FontWeight.Bold)
                }
            },
        )
    }
}

/** خانة «الترتيب» جنب «شجّع ابنك وبنتك» بتنسيق متناسق. */
@Composable
internal fun MemorizationLeaderboardEntryRow(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier.height(58.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF16A34A), Color(0xFF166534)),
                ),
            )
            .border(1.5.dp, Color(0xFFC9A227), RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.EmojiEvents,
                contentDescription = null,
                tint = Color(0xFFFFD54F),
                modifier = Modifier.size(25.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "الترتيب",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                maxLines = 1,
            )
            Spacer(Modifier.width(5.dp))
            Text("🍎", fontSize = 20.sp, maxLines = 1)
        }
    }
}

@Composable
private fun AppleRewardPill(amount: Long, onPodium: Boolean = false) {
    val label = "مكافأة = ${fmt(amount)}"
    Box(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(
                if (onPodium) Color.White.copy(alpha = 0.22f)
                else Color(0xFFC9A227).copy(alpha = 0.16f),
            )
            .border(
                1.dp,
                if (onPodium) Color.White.copy(alpha = 0.55f)
                else Color(0xFFC9A227).copy(alpha = 0.55f),
                RoundedCornerShape(50),
            )
            .padding(horizontal = 4.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                color = if (onPodium) Color.White
                else MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.ExtraBold,
                fontSize = when {
                    label.length <= 16 -> if (onPodium) 11.sp else 13.sp
                    label.length <= 20 -> if (onPodium) 10.sp else 12.sp
                    label.length <= 24 -> 11.sp
                    else -> 10.sp
                },
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.width(3.dp))
            GemIcon(Modifier.size(if (onPodium) 13.dp else 15.dp))
        }
    }
}

private fun JSONObject.apples(): Long =
    longOf("apples", "apple_count", "ayahs", "score")

/** توالي الأول من بيانات الخادم: مرات متتالية جاب الأول. */
internal fun JSONObject.firstStreak(): Long =
    longOf("first_streak", "consecutive_firsts", "streak")

/**
 * شارة التوالي للتحفيز بس، من غير أي مكافأة زيادة: تظهر جنب
 * اللي جاب الأول مرتين ورا بعض أو أكتر. لو مرة ما جابش الأول
 * الخادم يصفّر التوالي ويبدأ من جديد.
 */
@Composable
internal fun FirstStreakPill(streak: Long, onPodium: Boolean = false) {
    if (streak < 2) return
    Box(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(
                if (onPodium) Color.White.copy(alpha = 0.24f)
                else Color(0xFFF97316).copy(alpha = 0.14f),
            )
            .border(
                1.dp,
                if (onPodium) Color.White.copy(alpha = 0.55f)
                else Color(0xFFF97316).copy(alpha = 0.55f),
                RoundedCornerShape(50),
            )
            .padding(horizontal = 4.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "🔥 الأول ${fmt(streak)} مرات على التوالي",
            color = if (onPodium) Color.White else Color(0xFFC2410C),
            fontWeight = FontWeight.ExtraBold,
            fontSize = if (onPodium) 10.sp else 12.sp,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * صفحة ترتيب الحفظ والمراجعة لوحدها: يومي وأسبوعي وشهري،
 * منصة أول 3 وقائمة أعلى 50 وصف «أنت»، العدد + تفاحة بس،
 * وشارة مكافأة الجواهر للفائزين. النسبة والإجماليات ما
 * تظهرش للناس، زي ترتيب القراءة بالضبط.
 */
@Composable
internal fun MemorizationLeaderboardPage(
    state: AppState,
    onBack: () -> Unit,
) {
    var selectedPeriod by remember { mutableStateOf("daily") }
    var publicProfileRow by remember { mutableStateOf<JSONObject?>(null) }
    val config = state.memorizationLeaderboardConfig.normalized()
    val rewardsEnabled = config.enabled
    val period = if (rewardsEnabled) selectedPeriod else "daily"
    val items = state.memorizationLeaderboardByPeriod[period]
        ?: emptyList()
    LaunchedEffect(period) {
        state.refreshMemorizationLeaderboard(period)
        state.refreshLeaderboard(period)
    }
    LaunchedEffect(period) {
        while (true) {
            kotlinx.coroutines.delay(15_000)
            state.refreshMemorizationLeaderboard(period)
        }
    }
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(period) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            kotlinx.coroutines.delay(1_000)
        }
    }
    val myInfo = state.memorizationLeaderboardMeByPeriod[period]
    val serverMyApples = myInfo?.apples() ?: 0L
    val localMyApples = state.myMemorizationApples(period)
    val myApples = maxOf(serverMyApples, localMyApples)
    // السبب الحقيقي لعدم الظهور: التفاح كان محليًا والصفحة
    // تعرض قائمة الخادم بس، وخادم الناس الحالي ما يعرفش ترتيب
    // الحفظ أصلًا. ندمج صفي المحلي في القائمة فورًا، ومن غير
    // جمع مزدوج: الأكبر بين الخادم والمحلي، مش مجموعهما.
    val displayItems = run {
        val me = state.me
        val withoutMe = items.filter {
            it.strOf("username", "user") != me?.username
        }
        val merged = if (myApples > 0 && me != null) {
            val serverRow = items.firstOrNull {
                it.strOf("username", "user") == me.username
            }
            val myRow = JSONObject(serverRow?.toString() ?: "{}")
                .put("username", me.username)
                .put("display_name", me.displayName.ifBlank {
                    serverRow?.strOf("display_name").orEmpty()
                })
                .put("avatar_url", me.avatarUrl.orEmpty())
                .put("apples", myApples)
                .put(
                    "reached_at_ms",
                    state.myMemorizationAppleReachedMs(period),
                )
            withoutMe + myRow
        } else items
        // حماية أخيرة قبل العرض: لا صف مكرر لنفس المستخدم
        // مهما كان مصدره، فمفاتيح القائمة ما تتصادمش أبدًا
        val uniqueMerged = merged
            .filter { it.strOf("username", "user").isNotBlank() }
            .groupBy { it.strOf("username", "user") }
            .values.map { dupes -> dupes.maxByOrNull { it.apples() }!! }
        uniqueMerged.sortedWith(
            compareByDescending<JSONObject> { it.apples() }
                .thenBy {
                    it.optLong("reached_at_ms", Long.MAX_VALUE)
                        .takeIf { ms -> ms > 0 } ?: Long.MAX_VALUE
                },
        ).take(50).mapIndexed { index, row ->
            JSONObject(row.toString()).put("rank", index + 1)
        }
    }
    val myListedIndex = displayItems.indexOfFirst {
        it.strOf("username", "user") == state.me?.username
    }
    val myRank = if (myListedIndex >= 0) {
        (myListedIndex + 1).toLong()
    } else {
        myInfo?.longOf("rank", default = -1) ?: -1
    }
    // صندوق المكافأة نفس صندوق ترتيب القراءة: نسبة من جواهر
    // قراءة الفترة. الخادم عند النشر يبعت الصندوق الجاهز.
    val meta = state.memorizationLeaderboardMetaByPeriod[period]
    val readingMeta = state.leaderboardRewardMetaByPeriod[period]
    val periodTotalGems = listOf(
        "period_total_gems", "total_period_gems", "period_gems",
    ).firstNotNullOfOrNull { key ->
        meta?.optLong(key, 0L)?.takeIf { it > 0 }
            ?: readingMeta?.optLong(key, 0L)?.takeIf { it > 0 }
    } ?: state.leaderboardByPeriod[period].orEmpty()
        .sumOf { it.longOf("gems", "total_gems", "earned", "score") }
    // المتوقع يظهر زي ترتيب القراءة بالضبط: من إجمالي جواهر
    // الفترة عند الخادم، ولو لسه ما وصلش فمن مجموع قراءة
    // أعلى 50 كتقدير مؤقت. ما يتحسبش من التفاح أبدًا.
    val periodTotalGemsOrZero = periodTotalGems
    val rewardPool = meta?.optLong("reward_pool_gems", 0L)
        ?.takeIf { it > 0 }
        ?: leaderboardRewardPool(
            periodTotalGemsOrZero, config.asRewardConfig(),
        )
    val expectedRewards = leaderboardRewardsFromPool(
        rewardPool, config.asRewardConfig(),
    )

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onBack,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(
                        horizontal = 10.dp, vertical = 4.dp,
                    ),
                ) {
                    Icon(
                        Icons.Rounded.ArrowBack,
                        contentDescription = "رجوع",
                        modifier = Modifier.size(19.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("رجوع", fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.width(10.dp))
                Text("🍎", fontSize = 26.sp)
                Spacer(Modifier.width(6.dp))
                Text(
                    "ترتيب الحفظ والمراجعة",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "كل آية حفظ أو مراجعة تخلصها = تفاحة 🍎",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (rewardsEnabled) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "daily" to "اليوم",
                        "weekly" to "الأسبوع",
                        "monthly" to "الشهر",
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = selectedPeriod == key,
                            onClick = { selectedPeriod = key },
                            label = { Text(label) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    CountdownRankRow(
                        leaderboardCountdownText(
                            period, nowMillis,
                            state.dailyTasksConfig
                                .leaderboardDailyResetHourCairo,
                        ),
                        myRank,
                    )
                }
            }
        }
        if (displayItems.isEmpty()) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("🍎", fontSize = 44.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "لسه مفيش حفظ أو مراجعة متسجلة في " +
                                "الفترة دي. ابدأ أنت وكون الأول 🏆",
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = 24.sp,
                        )
                        if (myApples > 0) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "تفاحك في الفترة دي: ${fmt(myApples)} 🍎",
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                    }
                }
            }
        } else {
            item {
                val top = displayItems.take(3)
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    listOf(1, 0, 2).forEach { idx ->
                        val u = top.getOrNull(idx)
                        if (u == null) {
                            Spacer(Modifier.weight(1f))
                            return@forEach
                        }
                        val username = u.strOf("username", "user")
                        val displayName = u.strOf("display_name")
                            .ifBlank { username.substringBefore("@") }
                        val isMe = username == state.me?.username
                        val (grad, icon) = when (idx) {
                            0 -> listOf(
                                Color(0xFFF6D365), Color(0xFFC9A227),
                                Color(0xFF8A6D1F),
                            ) to Icons.Rounded.EmojiEvents
                            1 -> listOf(
                                Color(0xFFE8EEF2), Color(0xFF9AA7B1),
                                Color(0xFF5F6B73),
                            ) to Icons.Rounded.WorkspacePremium
                            else -> listOf(
                                Color(0xFFF0B27A), Color(0xFFB87333),
                                Color(0xFF7C4A1E),
                            ) to Icons.Rounded.MilitaryTech
                        }
                        Column(
                            Modifier.weight(1f)
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { publicProfileRow = u }
                                .background(Brush.verticalGradient(grad))
                                .then(
                                    if (isMe) {
                                        Modifier.border(
                                            2.dp, Color(0xFF0B7A67),
                                            RoundedCornerShape(20.dp),
                                        )
                                    } else Modifier,
                                )
                                .padding(
                                    horizontal = 6.dp,
                                    vertical = if (idx == 0) 16.dp else 11.dp,
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                icon, contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(
                                    if (idx == 0) 40.dp else 30.dp,
                                ),
                            )
                            Spacer(Modifier.height(6.dp))
                            FramedAvatar(
                                displayName.ifBlank { "؟" },
                                u.strOf("avatar_url").ifBlank { null },
                                (idx + 1).toLong(),
                                if (idx == 0) 40 else 34,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                leaderboardName(displayName, isMe),
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = if (idx == 0) 15.sp else 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (idx == 0) {
                                MemorizationChampionTitle(onPodium = true)
                            }
                            if (u.latestBadge() != null) {
                                Spacer(Modifier.height(3.dp))
                                LatestBadgePill(u, onPodium = true)
                            }
                            Text(
                                fmt(idx + 1),
                                color = Color.White.copy(alpha = 0.92f),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    fmt(u.apples()),
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp,
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("🍎", fontSize = 16.sp)
                            }
                            if (rewardsEnabled && idx < config.winnerCount) {
                                Spacer(Modifier.height(3.dp))
                                AppleRewardPill(
                                    expectedRewards.getOrElse(idx) { 0L },
                                    onPodium = true,
                                )
                            }
                            if (u.firstStreak() >= 2) {
                                Spacer(Modifier.height(3.dp))
                                FirstStreakPill(
                                    u.firstStreak(), onPodium = true,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            LeaderboardSupportPill(
                                state = state,
                                board = "memorization",
                                period = period,
                                row = u,
                                onPodium = true,
                            )
                            Spacer(Modifier.height(4.dp))
                            LeaderboardFollowPill(state, u, onPodium = true)
                        }
                    }
                }
            }
            items(
                displayItems.drop(3).withIndex().toList(),
                key = { (i, u) ->
                    // مفتاح فريد دائمًا حتى لو وصل صف مكرر من كاش قديم
                    "mem-${period}-${i + 4}-" +
                        u.strOf("username", "user").ifBlank { "row" }
                },
            ) { (i, u) ->
                val rank = (i + 4).toLong()
                val username = u.strOf("username", "user")
                val displayName = u.strOf("display_name")
                    .ifBlank { username.substringBefore("@") }
                val isMe = username == state.me?.username
                GlassCard(
                    Modifier.fillMaxWidth()
                        .clickable { publicProfileRow = u }
                        .then(
                            if (isMe) {
                                Modifier.border(
                                    1.5.dp, Color(0xFFC9A227),
                                    RoundedCornerShape(22.dp),
                                )
                            } else Modifier,
                        ),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(38.dp).clip(CircleShape)
                                .background(
                                    MaterialTheme.colorScheme.surfaceVariant,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                fmt(rank), fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        FramedAvatar(
                            displayName.ifBlank { "؟" },
                            u.strOf("avatar_url").ifBlank { null },
                            rank, 32,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                leaderboardName(displayName, isMe),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (rewardsEnabled &&
                                rank <= config.winnerCount
                            ) {
                                Spacer(Modifier.height(3.dp))
                                AppleRewardPill(
                                    expectedRewards.getOrElse(
                                        (rank - 1).toInt(),
                                    ) { 0L },
                                )
                            }
                            if (rank == 1L) {
                                MemorizationChampionTitle()
                            }
                            if (u.latestBadge() != null) {
                                Spacer(Modifier.height(3.dp))
                                LatestBadgePill(u)
                            }
                            if (u.firstStreak() >= 2) {
                                Spacer(Modifier.height(3.dp))
                                FirstStreakPill(u.firstStreak())
                            }
                            // متابعة تحت الاسم مش جنبه، فالاسم
                            // ياخد عرض الصف والتفاح بس على الطرف.
                            if (username != state.me?.username) {
                                Spacer(Modifier.height(4.dp))
                                Box(Modifier.width(92.dp)) {
                                    LeaderboardFollowPill(state, u)
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                fmt(u.apples()),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("🍎", fontSize = 18.sp)
                        }
                    }
                }
            }
            // صف «أنت» دايمًا لو مش في أعلى 50، حتى لو لسه صفر
            if (myListedIndex < 0) {
                item {
                    GlassCard(
                        Modifier.fillMaxWidth().border(
                            1.5.dp, Color(0xFFC9A227),
                            RoundedCornerShape(22.dp),
                        ),
                    ) {
                        Row(
                            Modifier.padding(
                                horizontal = 12.dp, vertical = 8.dp,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(38.dp).clip(CircleShape)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color(0xFF12A58C),
                                                Color(0xFF065F56),
                                            ),
                                        ),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (myRank > 0) fmt(myRank) else "—",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            FramedAvatar(
                                state.me?.displayName?.ifBlank { "؟" } ?: "؟",
                                myInfo?.strOf("avatar_url")?.ifBlank { null }
                                    ?: state.me?.avatarUrl,
                                myRank.coerceAtLeast(1), 32,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    leaderboardName(
                                        state.me?.displayName?.ifBlank {
                                            state.me?.username
                                                ?.substringBefore("@") ?: ""
                                        } ?: "",
                                        isMe = true,
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "ترتيبك الحالي",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                                if (rewardsEnabled &&
                                    myRank in 1..config.winnerCount.toLong()
                                ) {
                                    Spacer(Modifier.height(3.dp))
                                    AppleRewardPill(
                                        expectedRewards.getOrElse(
                                            (myRank - 1).toInt(),
                                        ) { 0L },
                                    )
                                }
                                if (myRank == 1L) {
                                    MemorizationChampionTitle()
                                }
                                if (myInfo?.latestBadge() != null) {
                                    Spacer(Modifier.height(3.dp))
                                    myInfo?.let { LatestBadgePill(it) }
                                }
                                if ((myInfo?.firstStreak() ?: 0L) >= 2) {
                                    Spacer(Modifier.height(3.dp))
                                    FirstStreakPill(
                                        myInfo?.firstStreak() ?: 0L,
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    fmt(myApples),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("🍎", fontSize = 18.sp)
                            }
                        }
                    }
                }
            }
        }
    }
    publicProfileRow?.let { row ->
        PublicProfileDialog(
            state = state,
            row = row,
            onClose = { publicProfileRow = null },
        )
    }
}
