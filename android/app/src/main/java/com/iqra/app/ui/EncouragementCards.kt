package com.iqra.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.app.AppState
import com.iqra.app.data.Api
import com.iqra.app.data.ApiException
import com.iqra.app.data.DonationValidation
import com.iqra.app.data.EncouragementTask
import com.iqra.app.data.EncouragementValidation
import com.iqra.app.data.MemorizationMode
import com.iqra.app.data.MemorizationSelection
import com.iqra.app.data.MemorizationSessionLog
import com.iqra.app.data.Quran
import com.iqra.app.data.egpText
import com.iqra.app.data.fmt
import com.iqra.app.data.humanDuration
import com.iqra.app.data.relativeTime
import com.iqra.app.data.strOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private val EncourageRed = Color(0xFFDC2626)
private val EncourageDeepRed = Color(0xFF991B1B)
private val EncourageGreen = Color(0xFF16A34A)
private val EncourageDeepGreen = Color(0xFF166534)
private val EncourageOrange = Color(0xFFF97316)
private val EncourageDeepOrange = Color(0xFFC2410C)

private fun normalizeDigits(raw: String): String = raw.map { char ->
    when (char) {
        in '٠'..'٩' -> ('0'.code + (char.code - '٠'.code)).toChar()
        in '۰'..'۹' -> ('0'.code + (char.code - '۰'.code)).toChar()
        else -> char
    }
}.joinToString("")

@Composable
private fun encouragementRemainingText(task: EncouragementTask): String {
    var nowMs by remember(task.id, task.expiresAtMs) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(task.id, task.expiresAtMs) {
        while (task.expiresAtMs > System.currentTimeMillis()) {
            val remaining = task.expiresAtMs - System.currentTimeMillis()
            delay(if (remaining < 60 * 60 * 1000L) 1_000L else 30_000L)
            nowMs = System.currentTimeMillis()
        }
        nowMs = System.currentTimeMillis()
    }
    if (task.expiresAtMs <= 0L) {
        return "المدة ${fmt(task.durationDays)} يوم من لحظة الإرسال"
    }
    val remainingMs = task.expiresAtMs - nowMs
    return if (remainingMs <= 0L) {
        "المدة خلصت، والخادم بيحسم الصرف أو الرجوع مرة واحدة"
    } else {
        "فاضل على انتهاء المدة: " +
            humanDuration((remainingMs + 999) / 1000)
    }
}

private fun encouragementProgressPercent(task: EncouragementTask): Int {
    val selection = task.selection.normalized()
    if (task.completedRounds >= selection.repetitions) return 100
    val refs = selection.refs()
    val index = refs.indexOf(task.currentSurah to task.currentAyah)
        .coerceAtLeast(0)
    val roundFraction = if (refs.isEmpty()) 0.0 else {
        index.toDouble() / refs.size.toDouble()
    }
    val percent = ((task.completedRounds + roundFraction) /
        selection.repetitions.toDouble() * 100.0).toInt()
    return percent.coerceIn(0, 99)
}

@Composable
private fun EncouragementProgress(task: EncouragementTask, light: Boolean) {
    val percent = encouragementProgressPercent(task)
    Column {
        Box(
            Modifier.fillMaxWidth().height(13.dp)
                .clip(RoundedCornerShape(50))
                .background(
                    if (light) Color.White.copy(alpha = 0.28f)
                    else MaterialTheme.colorScheme.surfaceVariant,
                ),
        ) {
            Box(
                Modifier.fillMaxWidth(percent / 100f).height(13.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (light) Color.White else EncourageGreen,
                    ),
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            "خلص ${fmt(task.completedRounds)} من " +
                "${fmt(task.selection.repetitions)} مرة • " +
                "واقف عند سورة ${surahDisplayName(task.currentSurah)} " +
                "آية ${fmt(task.currentAyah)} • ${fmt(percent)}٪",
            color = if (light) Color.White
            else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

/**
 * خانة واحدة بس في شاشة الحفظ والمراجعة، زي خانة «تبرع» في
 * حسابي: الضغط عليها يفتح صفحة «شجّع ابنك وبنتك» لوحدها.
 * الرقم الأخضر بعدد المهام الجارية يظهر بس لو فيه مهام جارية
 * فعلًا؛ لو مفيش ما يظهرش رقم ولا كلمة مهام جارية أصلًا.
 */
@Composable
internal fun EncouragementEntryRow(
    activeCount: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier.height(58.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(EncourageOrange)
            .clickable { onClick() }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "شجّع ابنك وبنتك",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp,
                maxLines = 1,
                softWrap = false,
            )
            Spacer(Modifier.width(6.dp))
            Icon(
                Icons.Rounded.Favorite,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(23.dp),
            )
            if (activeCount > 0) {
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(32.dp).clip(CircleShape)
                        .background(EncourageGreen)
                        .border(2.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        fmt(activeCount),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * تحليل كفاءة الابن في الحفظ والمراجعة عند الأب: نسبة مئوية
 * ومقارنة بالناس وتقدير ممتاز/جيد/مقبول. الحساب المحلي من
 * لوج الجلسات: إتمام الجلسات وقلة التلميح وتقدم المهمة،
 * والخادم عند النشر يبعت النسبة والمقارنة بالناس جاهزين.
 * للأب بس، والابن ما يقدرش يحذف لوج أبوه.
 */
@Composable
private fun EncouragementEfficiency(task: EncouragementTask) {
    val logs = task.logs
    val serverPercent = task.rawEfficiencyPercent
    val percent = serverPercent ?: run {
        if (logs.isEmpty()) {
            encouragementProgressPercent(task)
        } else {
            val completedRatio = logs.count { it.completed }
                .toDouble() / logs.size
            val ayahs = logs.sumOf {
                it.selection.refs().size *
                    maxOf(it.repetitionsCompleted, 1)
            }.coerceAtLeast(1)
            val hintsPerAyah = logs.sumOf { it.hintTotal }
                .toDouble() / ayahs
            val hintScore = (1.0 - hintsPerAyah.coerceIn(0.0, 1.0))
            val progress = encouragementProgressPercent(task) / 100.0
            ((completedRatio * 0.5 + hintScore * 0.3 +
                progress * 0.2) * 100).toInt()
        }
    }.coerceIn(0, 100)
    val rating = when {
        percent >= 85 -> "ممتاز 🌟"
        percent >= 65 -> "جيد 👍"
        else -> "مقبول، ولسه بيتحسن 💪"
    }
    val percentile = task.rawEfficiencyPercentile
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(EncourageGreen.copy(alpha = 0.10f))
            .border(
                1.dp, EncourageGreen.copy(alpha = 0.45f),
                RoundedCornerShape(16.dp),
            )
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "كفاءة ${task.recipientName} في الحفظ والمراجعة",
                Modifier.weight(1f),
                color = EncourageDeepGreen,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                "${fmt(percent)}٪",
                color = EncourageDeepGreen,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.fillMaxWidth().height(11.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.75f)),
        ) {
            Box(
                Modifier.fillMaxWidth(percent / 100f).height(11.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.horizontalGradient(
                            listOf(EncourageGreen, Color(0xFF22C55E)),
                        ),
                    ),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "التقدير: $rating" +
                if (percentile != null) {
                    " • أحسن من ${fmt(percentile)}٪ من الناس"
                } else {
                    " • المقارنة بالناس هتظهر مع تحديث الخادم"
                },
            color = EncourageDeepGreen,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

/** بطاقة حمراء فوق عند الابن أو البنت: تنفيذ المهمة، بلا إلغاء. */
@Composable
internal fun EncouragementIncomingCard(
    task: EncouragementTask,
    onExecute: (EncouragementTask) -> Unit,
) {
    val selection = task.selection.normalized()
    Box(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(
                    listOf(EncourageRed, EncourageDeepRed),
                ),
            )
            .border(2.dp, Color(0xFFFCA5A5), RoundedCornerShape(26.dp))
            .padding(18.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(54.dp).clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.20f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.MenuBook,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(31.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "مهمة جديدة",
                        color = Color.White,
                        fontSize = 25.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        "من ${task.senderName} ليك",
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            fmt(task.amountGems),
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                        )
                        Spacer(Modifier.width(4.dp))
                        GemIcon(Modifier.size(24.dp))
                    }
                    Text(
                        "هتاخدها لما تخلص",
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(Modifier.height(13.dp))
            Text(
                "المطلوب: ${selection.mode.title} • " +
                    selection.rangeText { surahDisplayName(it) } +
                    " • ${fmt(selection.repetitions)} " +
                    if (selection.repetitions == 1) "مرة" else "مرات",
                color = Color.White,
                fontSize = 16.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(7.dp))
            Text(
                encouragementRemainingText(task),
                color = Color.White,
                fontSize = 14.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(10.dp))
            EncouragementProgress(task, light = true)
            Spacer(Modifier.height(9.dp))
            Text(
                "مفيش إلغاء للمهمة من عندك. لازم تخلصها كلها " +
                    "في مرة واحدة: لو خرجت قبل ما تخلصها كاملة " +
                    "هتبدأ من جديد. لو خلصتها قبل المدة الجواهر " +
                    "تنزل في رصيدك، ولو المدة خلصت قبلها ترجع " +
                    "للي بعتها.",
                color = Color.White.copy(alpha = 0.94f),
                fontSize = 13.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = { onExecute(task) },
                modifier = Modifier.fillMaxWidth().height(60.dp),
                shape = RoundedCornerShape(19.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EncourageGreen,
                    contentColor = Color.White,
                ),
            ) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "تنفيذ المهمة",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
    }
}

/** بطاقة خضراء عند الأب بعدد المهام الجارية ولوج كل ابن كاملًا. */
@Composable
internal fun EncouragementOutgoingCard(
    state: AppState,
    tasks: List<EncouragementTask>,
) {
    // المهام الجارية تظهر بس لو موجودة فعلًا.
    if (tasks.isEmpty()) return
    val scope = rememberCoroutineScope()
    var expandedTaskId by remember { mutableStateOf<String?>(null) }
    var logsByTask by remember {
        mutableStateOf<Map<String, List<MemorizationSessionLog>>>(emptyMap())
    }
    var loadingTaskId by remember { mutableStateOf<String?>(null) }
    var logError by remember { mutableStateOf("") }

    fun toggleLogs(task: EncouragementTask) {
        if (expandedTaskId == task.id) {
            expandedTaskId = null
            return
        }
        expandedTaskId = task.id
        logError = ""
        if (task.logs.isNotEmpty()) {
            logsByTask = logsByTask + (task.id to task.logs)
        }
        loadingTaskId = task.id
        scope.launch {
            try {
                val response = Api.encouragementTaskLogs(task.id)
                val logs = MemorizationSessionLog.listFromJson(
                    response.optJSONArray("logs")
                        ?: response.optJSONArray("items")
                        ?: response.optJSONArray("sessions"),
                ).map {
                    it.copy(
                        selection = task.selection,
                        encouragementTaskId = task.id,
                        pendingSync = false,
                    ).normalized()
                }
                logsByTask = logsByTask + (task.id to logs)
            } catch (e: ApiException) {
                if (task.logs.isEmpty()) {
                    logError = if (e.code == 404 || e.code == 405) {
                        "اللوج هيظهر هنا أول ما ابنك أو بنتك يبدأ، " +
                            "ومع تحديث الخادم هيوصل كاملًا."
                    } else {
                        e.message ?: "معرفناش نجيب اللوج دلوقتي"
                    }
                }
            } catch (_: Exception) {
                if (task.logs.isEmpty()) {
                    logError = "معرفناش نجيب اللوج دلوقتي"
                }
            } finally {
                if (loadingTaskId == task.id) loadingTaskId = null
            }
        }
    }

    Box(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(
                    listOf(EncourageGreen, EncourageDeepGreen),
                ),
            )
            .border(2.dp, Color(0xFF86EFAC), RoundedCornerShape(26.dp))
            .padding(18.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(54.dp).clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.20f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Person,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(31.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "مهام جارية",
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        "تابع ابنك وبنتك ولوجهم كامل",
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Box(
                    Modifier.size(48.dp).clip(CircleShape)
                        .background(Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        fmt(tasks.size),
                        color = EncourageDeepGreen,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }

            run {
                tasks.forEach { task ->
                    Spacer(Modifier.height(13.dp))
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.White.copy(alpha = 0.96f))
                            .padding(15.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    task.recipientName,
                                    color = EncourageDeepGreen,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                                Text(
                                    "${task.selection.mode.title} • " +
                                        task.selection.rangeText {
                                            surahDisplayName(it)
                                        } +
                                        " • ${fmt(task.selection.repetitions)} مرة",
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    fmt(task.amountGems),
                                    color = EncourageDeepGreen,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                                Spacer(Modifier.width(4.dp))
                                GemIcon(Modifier.size(21.dp))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            encouragementRemainingText(task),
                            color = EncourageDeepRed,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        if (task.lastActivityAtMs > 0L) {
                            Text(
                                "آخر نشاط " +
                                    relativeTime(task.lastActivityAtMs.toString()),
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.height(9.dp))
                        EncouragementProgress(task, light = false)
                        Spacer(Modifier.height(10.dp))
                        EncouragementEfficiency(task)
                        Spacer(Modifier.height(11.dp))
                        OutlinedButton(
                            onClick = { toggleLogs(task) },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Visibility,
                                contentDescription = null,
                                tint = EncourageDeepGreen,
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                if (expandedTaskId == task.id) {
                                    "اقفل لوج ${task.recipientName}"
                                } else {
                                    "شوف لوج ${task.recipientName} كامل"
                                },
                                color = EncourageDeepGreen,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Spacer(Modifier.width(5.dp))
                            Icon(
                                if (expandedTaskId == task.id) {
                                    Icons.Rounded.ExpandLess
                                } else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = EncourageDeepGreen,
                            )
                        }

                        if (expandedTaskId == task.id) {
                            Spacer(Modifier.height(12.dp))
                            val logs = logsByTask[task.id]
                                ?: task.logs
                            when {
                                loadingTaskId == task.id && logs.isEmpty() -> Text(
                                    "بنفتح اللوج…",
                                    color = EncourageDeepGreen,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                                logs.isEmpty() -> Text(
                                    logError.ifBlank {
                                        "لسه مفيش جلسات. أول ما يبدأ " +
                                            "هيظهر هنا قرأ إمتى ووقف فين" +
                                            if (task.selection.mode ==
                                                MemorizationMode.MEMORIZE
                                            ) {
                                                " واستخدم صوت الشيخ كام مرة."
                                            } else "."
                                    },
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                else -> {
                                    Text(
                                        "لوج ${task.recipientName} • " +
                                            "${fmt(logs.size)} جلسة • " +
                                            "أحدث حاجة فوق",
                                        color = EncourageDeepGreen,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    logs.sortedByDescending {
                                        maxOf(it.endedAtMs, it.startedAtMs)
                                    }.forEach { log ->
                                        // قراءة فقط للأب: مفيش حذف هنا.
                                        MemorizationLogCard(log = log)
                                        Spacer(Modifier.height(9.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** إرسال مهمة حفظ أو مراجعة بالجواهر لبريد الابن أو البنت. */
@Composable
internal fun EncouragementSendCard(
    state: AppState,
    initialSelection: MemorizationSelection,
    onStatus: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val config = state.memorizationConfig.normalized()
    val me = state.me
    val balance = me?.gems ?: 0L
    val ownEmail = me?.email?.ifBlank {
        me.username.takeIf { it.contains("@") } ?: ""
    } ?: ""

    var recipientEmail by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(initialSelection.mode) }
    var singleSurah by remember {
        mutableStateOf(initialSelection.fromSurah == initialSelection.toSurah)
    }
    var fromSurah by remember { mutableStateOf(initialSelection.fromSurah) }
    var toSurah by remember { mutableStateOf(initialSelection.toSurah) }
    var fromAyah by remember { mutableStateOf(initialSelection.fromAyah) }
    var toAyah by remember { mutableStateOf(initialSelection.toAyah) }
    var repetitions by remember { mutableStateOf(initialSelection.repetitions) }
    var amountText by remember { mutableStateOf("") }
    var durationText by remember { mutableStateOf("1") }
    var confirm by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var success by remember { mutableStateOf("") }

    val selection = MemorizationSelection(
        mode = mode,
        fromSurah = fromSurah,
        toSurah = if (singleSurah) fromSurah else toSurah,
        fromAyah = fromAyah,
        toAyah = toAyah,
        repetitions = repetitions,
    ).normalized()
    val amount = amountText.toLongOrNull() ?: 0L
    val durationDays = durationText.toIntOrNull() ?: 0
    val validationError = EncouragementValidation.error(
        recipientEmail = recipientEmail,
        ownEmail = ownEmail,
        amountGems = amount,
        balanceGems = balance,
        durationDays = durationDays,
        config = config,
    )

    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(52.dp).clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(EncourageOrange, EncourageDeepOrange),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(29.dp),
                    )
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "شجّع ابنك وبنتك",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        "كل واحد بتليفونه وحسابه. ابعت مهمة حفظ أو " +
                            "مراجعة بالجواهر، وتابع لوجهم كامل.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            if (!config.encourageAllowed) {
                Spacer(Modifier.height(13.dp))
                Text(
                    "إرسال مهام جديدة متوقف دلوقتي من الإدارة. " +
                        "المهام الجارية اللي وصلت قبل كده تفضل شغالة.",
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(15.dp))
                        .background(
                            MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
                        )
                        .padding(13.dp),
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 21.sp,
                )
                return@Column
            }

            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = recipientEmail,
                onValueChange = {
                    recipientEmail = it.trim().take(254)
                    error = ""
                    success = ""
                },
                label = { Text("بريد ابنك أو بنتك") },
                placeholder = { Text("name@example.com") },
                supportingText = {
                    Text("بالبريد فقط، وكل واحد بحسابه وتليفونه")
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                ),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )

            Spacer(Modifier.height(13.dp))
            Text(
                "نوع المهمة",
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(
                    MemorizationMode.MEMORIZE,
                    MemorizationMode.REVIEW,
                ).forEach { candidate ->
                    FilterChip(
                        selected = mode == candidate,
                        onClick = {
                            mode = candidate
                            error = ""
                            success = ""
                        },
                        label = {
                            Text(
                                candidate.title,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(
                    selected = singleSurah,
                    onClick = { singleSurah = true },
                    label = { Text("سورة واحدة", fontWeight = FontWeight.Bold) },
                )
                FilterChip(
                    selected = !singleSurah,
                    onClick = {
                        singleSurah = false
                        if (toSurah < fromSurah) toSurah = fromSurah
                    },
                    label = {
                        Text("من سورة لسورة", fontWeight = FontWeight.Bold)
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
            val surahOptions = (1..114).map { number ->
                number to "${fmt(number)} • سورة ${surahDisplayName(number)}"
            }
            if (singleSurah) {
                MemorizationPicker(
                    label = "السورة",
                    valueText = "سورة ${surahDisplayName(fromSurah)}",
                    options = surahOptions,
                    selected = fromSurah,
                    modifier = Modifier.fillMaxWidth(),
                ) { picked ->
                    fromSurah = picked
                    toSurah = picked
                    fromAyah = 1
                    toAyah = Quran.ayahCount(picked).coerceAtLeast(1)
                }
                if (mode == MemorizationMode.MEMORIZE) {
                    Spacer(Modifier.height(11.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MemorizationStepper(
                            label = "من آية",
                            value = fromAyah,
                            min = 1,
                            max = Quran.ayahCount(fromSurah),
                            modifier = Modifier.weight(1f),
                        ) { picked ->
                            fromAyah = picked
                            if (toAyah < picked) toAyah = picked
                        }
                        MemorizationStepper(
                            label = "لآية",
                            value = toAyah,
                            min = fromAyah,
                            max = Quran.ayahCount(fromSurah),
                            modifier = Modifier.weight(1f),
                        ) { toAyah = it }
                    }
                } else {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "المراجعة للسورة كلها، من غير اختيار آيات",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                    )
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MemorizationPicker(
                        label = "من سورة",
                        valueText = surahDisplayName(fromSurah),
                        options = surahOptions,
                        selected = fromSurah,
                        modifier = Modifier.weight(1f),
                    ) { picked ->
                        fromSurah = picked
                        if (toSurah < picked) toSurah = picked
                    }
                    MemorizationPicker(
                        label = "لسورة",
                        valueText = surahDisplayName(toSurah),
                        options = surahOptions,
                        selected = toSurah,
                        modifier = Modifier.weight(1f),
                    ) { picked ->
                        toSurah = picked
                        if (fromSurah > picked) fromSurah = picked
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            MemorizationStepper(
                label = "عدد مرات التكرار",
                value = repetitions,
                min = 1,
                max = MemorizationSelection.MAX_REPETITIONS,
                modifier = Modifier.fillMaxWidth(),
            ) { repetitions = it }

            Spacer(Modifier.height(15.dp))
            Text(
                "الجواهر",
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                "أقل مهمة ${fmt(config.encourageMinGems)} جوهرة • " +
                    "رصيدك ${fmt(balance)} جوهرة",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            DonationValidation.AMOUNT_PRESETS
                .filter { it >= config.encourageMinGems }
                .chunked(4)
                .forEach { row ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row.forEach { preset ->
                            val selected = amount == preset
                            Box(
                                Modifier.weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (selected) EncourageOrange
                                        else EncourageOrange.copy(alpha = 0.10f),
                                    )
                                    .border(
                                        1.dp,
                                        EncourageOrange.copy(alpha = 0.65f),
                                        RoundedCornerShape(14.dp),
                                    )
                                    .clickable {
                                        amountText = preset.toString()
                                        error = ""
                                        success = ""
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                ) {
                                    Text(
                                        fmt(preset),
                                        color = if (selected) Color.White
                                        else EncourageDeepOrange,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    GemIcon(Modifier.size(15.dp))
                                }
                            }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            OutlinedTextField(
                value = amountText,
                onValueChange = {
                    amountText = normalizeDigits(it)
                        .filter { char -> char.isDigit() }
                        .take(15)
                    error = ""
                    success = ""
                },
                label = { Text("أو اكتب عدد الجواهر براحتك") },
                placeholder = { Text(fmt(config.encourageMinGems)) },
                supportingText = {
                    Text(
                        if (amount > 0) {
                            "= ${egpText(amount, state.gemsPerEgp)}"
                        } else {
                            "أقل مهمة ${fmt(config.encourageMinGems)} جوهرة"
                        },
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                ),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )

            Spacer(Modifier.height(14.dp))
            Text(
                "مدة المهمة بالأيام",
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                "اكتبها براحتك من يوم واحد لحد " +
                    "${fmt(config.maxDurationDays)} يوم. اليوم = 24 ساعة " +
                    "من لحظة الإرسال.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                listOf(1, 2, 3, 5, 10, 30)
                    .filter { it <= config.maxDurationDays }
                    .forEach { preset ->
                        val selected = durationDays == preset
                        Box(
                            Modifier.weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (selected) EncourageOrange
                                    else EncourageOrange.copy(alpha = 0.10f),
                                )
                                .border(
                                    1.dp,
                                    EncourageOrange.copy(alpha = 0.65f),
                                    RoundedCornerShape(14.dp),
                                )
                                .clickable {
                                    durationText = preset.toString()
                                    error = ""
                                    success = ""
                                }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                when (preset) {
                                    1 -> "يوم"
                                    2 -> "يومين"
                                    else -> "${fmt(preset)} أيام"
                                },
                                color = if (selected) Color.White
                                else EncourageDeepOrange,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                            )
                        }
                    }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = durationText,
                onValueChange = {
                    durationText = normalizeDigits(it)
                        .filter { char -> char.isDigit() }
                        .take(2)
                    error = ""
                    success = ""
                },
                label = { Text("أو اكتب عدد الأيام براحتك") },
                supportingText = {
                    Text(
                        when {
                            durationDays > config.maxDurationDays ->
                                "أقصى مدة ${fmt(config.maxDurationDays)} يوم"
                            durationDays >= 1 ->
                                "المدة ${fmt(durationDays)} يوم من الإرسال"
                            else -> "أقل مدة يوم واحد = 24 ساعة"
                        },
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                ),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )

            if ((recipientEmail.isNotBlank() || amountText.isNotBlank()) &&
                validationError != null) {
                Spacer(Modifier.height(7.dp))
                Text(
                    validationError,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            if (error.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    error,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            if (success.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    success,
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(15.dp))
                        .background(EncourageGreen.copy(alpha = 0.13f))
                        .padding(13.dp),
                    color = EncourageDeepGreen,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }

            Spacer(Modifier.height(14.dp))
            Button(
                onClick = { confirm = true },
                enabled = !sending && validationError == null,
                modifier = Modifier.fillMaxWidth().height(60.dp),
                shape = RoundedCornerShape(19.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EncourageOrange,
                    contentColor = Color.White,
                ),
            ) {
                Icon(
                    Icons.Rounded.Favorite,
                    contentDescription = null,
                    modifier = Modifier.size(23.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (sending) "بيبعت المهمة…" else "ابعت المهمة",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { if (!sending) confirm = false },
            title = {
                Text(
                    "تأكيد إرسال المهمة",
                    fontWeight = FontWeight.ExtraBold,
                )
            },
            text = {
                Text(
                    "هتبعت مهمة ${selection.mode.title} لصاحب البريد:\n" +
                        "${recipientEmail.trim().lowercase()}\n\n" +
                        "المطلوب: " +
                        selection.rangeText { surahDisplayName(it) } +
                        " • ${fmt(selection.repetitions)} مرة\n" +
                        "الجواهر: ${fmt(amount)} = " +
                        "${egpText(amount, state.gemsPerEgp)}\n" +
                        "المدة: ${fmt(durationDays)} يوم من لحظة التأكيد\n\n" +
                        "الجواهر هتتخصم منك فورًا وتفضل محجوزة. " +
                        "لو خلص قبل المدة تنزل في رصيده، ولو المدة " +
                        "خلصت قبلها ترجع لك. مفيش إلغاء للمهمة من " +
                        "عنده، وتقدر تشوف لوج قراءته كامل من " +
                        "«مهام جارية».\n\nاتأكد من البريد كويس.",
                    lineHeight = 23.sp,
                )
            },
            confirmButton = {
                Button(
                    enabled = !sending && validationError == null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EncourageOrange,
                        contentColor = Color.White,
                    ),
                    onClick = {
                        val email = recipientEmail.trim().lowercase()
                        val nextSignature = listOf(
                            email, selection.mode.id, selection.fromSurah,
                            selection.toSurah, selection.fromAyah,
                            selection.toAyah, selection.repetitions,
                            amount, durationDays,
                        ).joinToString("|")
                        val key = state.store.pendingIdempotencyKey(
                            state.me?.username.orEmpty(),
                            "encouragement_create", nextSignature,
                        )
                        val before = state.me
                        confirm = false
                        sending = true
                        error = ""
                        success = ""
                        before?.let {
                            state.me = it.copy(
                                gems = (it.gems - amount).coerceAtLeast(0),
                            )
                        }
                        scope.launch {
                            try {
                                val response = Api.createEncouragementTask(
                                    recipientEmail = email,
                                    selection = selection,
                                    amountGems = amount,
                                    durationDays = durationDays,
                                    idempotencyKey = key,
                                )
                                if (response.has("user") ||
                                    response.has("me") ||
                                    response.has("gems") ||
                                    response.has("outgoing_encouragements")) {
                                    state.applyMe(response)
                                }
                                val taskObj = response
                                    .optJSONObject("encouragement_task")
                                    ?: response.optJSONObject("task")
                                    ?: response.optJSONObject("encouragement")
                                    ?: response
                                val created = EncouragementTask.fromJson(
                                    JSONObject(taskObj.toString())
                                        .put(
                                            "id",
                                            taskObj.strOf(
                                                "id", "_id", "task_id",
                                            ).ifBlank { key },
                                        )
                                        .put("selection", selection.toJson())
                                        .put("amount_gems", amount)
                                        .put("duration_days", durationDays),
                                )
                                if (created != null) {
                                    state.rememberFatherEncouragement(created)
                                    state.me?.let { current ->
                                        if (current.outgoingEncouragements
                                                .none { it.id == created.id }) {
                                            state.me = current.copy(
                                                outgoingEncouragements =
                                                    listOf(created) +
                                                        current
                                                            .outgoingEncouragements,
                                            )
                                        }
                                    }
                                }
                                recipientEmail = ""
                                amountText = ""
                                durationText = "1"
                                state.store.clearPendingIdempotencyKey(
                                    state.me?.username.orEmpty(),
                                    "encouragement_create", nextSignature,
                                )
                                success = "المهمة اتبعتت ✓ هتلاقيها في " +
                                    "«مهام جارية» فوق وتقدر تتابع اللوج."
                                onStatus(success)
                                state.pollOnce()
                            } catch (e: ApiException) {
                                state.me = before
                                error = if (e.code == 404 || e.code == 405) {
                                    "«شجّع ابنك وبنتك» لسه هتشتغل مع " +
                                        "تحديث الخادم، وما اتخصمش منك حاجة."
                                } else {
                                    e.message
                                        ?: "معرفناش نبعت المهمة، حاول تاني"
                                }
                            } catch (_: Exception) {
                                state.me = before
                                error = "معرفناش نبعت المهمة، حاول تاني"
                            } finally {
                                sending = false
                            }
                        }
                    },
                ) { Text("أيوه، اخصم وابعت") }
            },
            dismissButton = {
                TextButton(
                    enabled = !sending,
                    onClick = { confirm = false },
                ) { Text("راجع البيانات") }
            },
        )
    }
}

/**
 * خانة واحدة «السجل» عند الأب، تظهر على طول بعد أول مهمة
 * عملها وتفضل حتى بعد ما المهمة الجارية تختفي. مكانها واحد
 * محدد جوه صفحة «شجّع ابنك وبنتك»، والابن ما يشوفهاش.
 */
@Composable
internal fun EncouragementHistoryEntryRow(
    count: Int,
    onClick: () -> Unit,
) {
    Box(
        Modifier.fillMaxWidth().height(58.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(
                    listOf(EncourageGreen, EncourageDeepGreen),
                ),
            )
            .border(1.5.dp, Color(0xFFC9A227), RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "السجل",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                maxLines = 1,
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Rounded.MenuBook,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(23.dp),
            )
            Spacer(Modifier.weight(1f))
            Text(
                "${fmt(count)} مهمة",
                color = Color.White.copy(alpha = 0.92f),
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                maxLines = 1,
            )
        }
    }
}

private fun encouragementStatusText(task: EncouragementTask): String =
    when (task.status.name) {
        "COMPLETED" -> "خلصها وكسب الجواهر 🎉"
        "REFUNDED" -> "المدة خلصت والجواهر رجعت لك"
        "CANCELLED" -> "اتلغت والجواهر رجعت لك"
        else -> "جارية دلوقتي"
    }

/**
 * صفحة سجل الأب: تفاصيل مهام ابنه اللي فاتت وتحليلها في أي
 * وقت، أحدث حاجة فوق و«منذ كذا»، وحذف القديم بتأكيد.
 * الجارية ما تتمسحش من السجل.
 */
@Composable
internal fun EncouragementHistoryPage(
    state: AppState,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var expandedTaskId by remember { mutableStateOf<String?>(null) }
    var logsByTask by remember {
        mutableStateOf<Map<String, List<MemorizationSessionLog>>>(emptyMap())
    }
    var deleteTask by remember { mutableStateOf<EncouragementTask?>(null) }
    var deleteAllFinished by remember { mutableStateOf(false) }
    LaunchedEffect(state.me?.username) {
        state.loadFatherEncouragementHistory()
    }
    val history = state.fatherEncouragementHistory
    val finishedCount = history.count { !it.isPending }

    fun toggleLogs(task: EncouragementTask) {
        if (expandedTaskId == task.id) {
            expandedTaskId = null
            return
        }
        expandedTaskId = task.id
        if (task.logs.isNotEmpty()) {
            logsByTask = logsByTask + (task.id to task.logs)
            return
        }
        scope.launch {
            runCatching { Api.encouragementTaskLogs(task.id) }
                .onSuccess { response ->
                    val logs = MemorizationSessionLog.listFromJson(
                        response.optJSONArray("logs")
                            ?: response.optJSONArray("items")
                            ?: response.optJSONArray("sessions"),
                    ).map {
                        it.copy(
                            selection = task.selection,
                            encouragementTaskId = task.id,
                            pendingSync = false,
                        ).normalized()
                    }
                    logsByTask = logsByTask + (task.id to logs)
                }
        }
    }

    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onBack,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("رجوع", fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "السجل",
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        "مهام ابنك وبنتك اللي فاتت وتحليلها، " +
                            "أحدث حاجة فوق",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (finishedCount > 0) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { deleteAllFinished = true },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(15.dp),
                ) {
                    Text(
                        "احذف القديم كله (${fmt(finishedCount)})",
                        color = EncourageRed,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
        }
        if (history.isEmpty()) {
            item {
                Text(
                    "لسه مفيش مهام في السجل.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        items(history, key = { "history-${it.id}" }) { task ->
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(15.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                task.recipientName,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Text(
                                "${task.selection.mode.title} • " +
                                    task.selection.rangeText {
                                        surahDisplayName(it)
                                    } +
                                    " • ${fmt(task.selection.repetitions)} مرة",
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                fmt(task.amountGems),
                                color = EncourageDeepGreen,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Spacer(Modifier.width(4.dp))
                            GemIcon(Modifier.size(21.dp))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        encouragementStatusText(task) +
                            if (task.createdAtMs > 0) {
                                " • اتبعتت " +
                                    relativeTime(task.createdAtMs.toString())
                            } else "",
                        color = EncourageDeepGreen,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Spacer(Modifier.height(9.dp))
                    EncouragementProgress(task, light = false)
                    Spacer(Modifier.height(10.dp))
                    EncouragementEfficiency(task)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        OutlinedButton(
                            onClick = { toggleLogs(task) },
                            modifier = Modifier.weight(1f).height(50.dp),
                            shape = RoundedCornerShape(15.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Visibility,
                                contentDescription = null,
                                tint = EncourageDeepGreen,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (expandedTaskId == task.id) {
                                    "اقفل اللوج"
                                } else "شوف اللوج كامل",
                                color = EncourageDeepGreen,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        if (!task.isPending) {
                            OutlinedButton(
                                onClick = { deleteTask = task },
                                modifier = Modifier.height(50.dp),
                                shape = RoundedCornerShape(15.dp),
                            ) {
                                Text(
                                    "حذف",
                                    color = EncourageRed,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                        }
                    }
                    if (expandedTaskId == task.id) {
                        Spacer(Modifier.height(11.dp))
                        val logs = (logsByTask[task.id] ?: task.logs)
                            .sortedByDescending {
                                maxOf(it.endedAtMs, it.startedAtMs)
                            }
                        if (logs.isEmpty()) {
                            Text(
                                "لسه مفيش جلسات متسجلة للمهمة دي.",
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        } else {
                            logs.forEach { log ->
                                MemorizationLogCard(log = log)
                                Spacer(Modifier.height(9.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    deleteTask?.let { task ->
        AlertDialog(
            onDismissRequest = { deleteTask = null },
            title = {
                Text("حذف من السجل؟", fontWeight = FontWeight.ExtraBold)
            },
            text = {
                Text(
                    "هتحذف مهمة ${task.recipientName} من سجلك " +
                        "بس، ومش هتقدر ترجع لها بعد كده.",
                    lineHeight = 22.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        state.deleteFatherHistoryTask(task.id)
                        deleteTask = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EncourageRed,
                        contentColor = Color.White,
                    ),
                ) { Text("أيوه، احذف", fontWeight = FontWeight.ExtraBold) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTask = null }) {
                    Text("لا، خليها")
                }
            },
        )
    }
    if (deleteAllFinished) {
        AlertDialog(
            onDismissRequest = { deleteAllFinished = false },
            title = {
                Text(
                    "حذف القديم كله؟",
                    fontWeight = FontWeight.ExtraBold,
                )
            },
            text = {
                Text(
                    "هتحذف ${fmt(finishedCount)} مهمة خلصت من " +
                        "سجلك، والجارية هتفضل زي ما هي.",
                    lineHeight = 22.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        state.deleteFinishedFatherHistory()
                        deleteAllFinished = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EncourageRed,
                        contentColor = Color.White,
                    ),
                ) { Text("أيوه، احذف", fontWeight = FontWeight.ExtraBold) }
            },
            dismissButton = {
                TextButton(onClick = { deleteAllFinished = false }) {
                    Text("لا، خليه")
                }
            },
        )
    }
}
