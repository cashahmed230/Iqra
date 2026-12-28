package com.iqra.app.ui

import android.Manifest
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.iqra.app.AppState
import com.iqra.app.audio.ExpectedWord
import com.iqra.app.audio.GateAyah
import com.iqra.app.audio.GateCandidate
import com.iqra.app.audio.GateChecker
import com.iqra.app.audio.GateDecision
import com.iqra.app.audio.GatePosition
import com.iqra.app.audio.GateWord
import com.iqra.app.audio.StrictReadingGate
import com.iqra.app.data.Api
import com.iqra.app.data.EncouragementTask
import com.iqra.app.data.MemorizationCheckpoint
import com.iqra.app.data.MemorizationConfig
import com.iqra.app.data.MemorizationMode
import com.iqra.app.data.MemorizationPreferences
import com.iqra.app.data.MemorizationSelection
import com.iqra.app.data.MemorizationSessionLog
import com.iqra.app.data.Quran
import com.iqra.app.data.exactClock
import com.iqra.app.data.fmt
import com.iqra.app.data.humanDuration
import com.iqra.app.data.memorizationProgressPercent
import com.iqra.app.data.relativeTime
import dev.tilawa.TilawaEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

private enum class MemorizationStage { SETUP, SESSION, DONE }

private fun ayahKey(surah: Int, ayah: Int): String = "$surah:$ayah"

internal fun surahDisplayName(number: Int): String =
    Quran.surah(number).name.ifBlank { "رقم ${fmt(number)}" }

@Composable
internal fun MemorizationPicker(
    label: String,
    valueText: String,
    options: List<Pair<Int, String>>,
    selected: Int,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    Column(modifier) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(5.dp))
        OutlinedButton(
            onClick = {
                query = ""
                expanded = true
            },
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(15.dp),
        ) {
            Text(
                valueText,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (expanded) {
        val normalizedQuery = query.trim()
            .replace('٠', '0').replace('١', '1').replace('٢', '2')
            .replace('٣', '3').replace('٤', '4').replace('٥', '5')
            .replace('٦', '6').replace('٧', '7').replace('٨', '8')
            .replace('٩', '9')
        val filtered = if (normalizedQuery.isBlank()) options else {
            options.filter { (value, text) ->
                value.toString().contains(normalizedQuery) ||
                    text.contains(normalizedQuery, ignoreCase = true)
            }
        }
        val selectedIndex = filtered.indexOfFirst { it.first == selected }
            .coerceAtLeast(0)
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = selectedIndex,
        )
        AlertDialog(
            onDismissRequest = { expanded = false },
            title = { Text(label, fontWeight = FontWeight.ExtraBold) },
            text = {
                Column {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null)
                        },
                        placeholder = { Text("اكتب اسم السورة أو رقمها") },
                        shape = RoundedCornerShape(15.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    if (filtered.isEmpty()) {
                        Text(
                            "مفيش سورة بالاسم أو الرقم ده",
                            Modifier.fillMaxWidth().padding(18.dp),
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.Bold,
                        )
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(filtered, key = { it.first }) { (value, text) ->
                                val isSelected = value == selected
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (isSelected) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else Color.Transparent
                                        )
                                        .clickable {
                                            expanded = false
                                            onSelect(value)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text,
                                        Modifier.weight(1f),
                                        fontSize = 16.sp,
                                        fontWeight = if (isSelected) {
                                            FontWeight.ExtraBold
                                        } else FontWeight.Normal,
                                    )
                                    if (isSelected) {
                                        Icon(
                                            Icons.Rounded.CheckCircle,
                                            contentDescription = "المختارة",
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { expanded = false }) {
                    Text("رجوع", fontWeight = FontWeight.Bold)
                }
            },
        )
    }
}

@Composable
internal fun MemorizationStepper(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    modifier: Modifier = Modifier,
    onChange: (Int) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var textValue by remember {
        mutableStateOf(
            TextFieldValue(fmt(value), TextRange(fmt(value).length))
        )
    }
    // الزيادة والنقص أو تغيير السورة يحدّثوا الرقم المكتوب، لكن
    // أثناء الكتابة ما نمسحش اللي المستخدم بيكتبه أو فاضي مؤقتًا.
    LaunchedEffect(value, focused) {
        if (!focused && textValue.text != fmt(value)) {
            textValue = TextFieldValue(
                fmt(value), TextRange(fmt(value).length),
            )
        }
    }
    fun commit(raw: String = textValue.text) {
        val parsed = raw
            .replace('٠', '0').replace('١', '1').replace('٢', '2')
            .replace('٣', '3').replace('٤', '4').replace('٥', '5')
            .replace('٦', '6').replace('٧', '7').replace('٨', '8')
            .replace('٩', '9').filter { it.isDigit() }.toIntOrNull()
        val committed = (parsed ?: value).coerceIn(min, max)
        textValue = TextFieldValue(
            fmt(committed), TextRange(fmt(committed).length),
        )
        if (committed != value) onChange(committed)
    }
    Column(modifier) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(5.dp))
        Row(
            Modifier.fillMaxWidth().height(54.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(
                    if (focused) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else Color.Transparent
                )
                .border(
                    if (focused) 2.dp else 1.dp,
                    if (focused) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant,
                    RoundedCornerShape(15.dp),
                )
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = {
                    focusManager.clearFocus()
                    onChange((value - 1).coerceAtLeast(min))
                },
                enabled = value > min,
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "قلل")
            }
            BasicTextField(
                value = textValue,
                onValueChange = { incoming ->
                    val digits = incoming.text
                        .replace('٠', '0').replace('١', '1')
                        .replace('٢', '2').replace('٣', '3')
                        .replace('٤', '4').replace('٥', '5')
                        .replace('٦', '6').replace('٧', '7')
                        .replace('٨', '8').replace('٩', '9')
                        .filter { it.isDigit() }
                        .take(max.toString().length.coerceAtLeast(3))
                    textValue = incoming.copy(
                        text = digits,
                        selection = TextRange(
                            incoming.selection.start.coerceIn(0, digits.length),
                            incoming.selection.end.coerceIn(0, digits.length),
                        ),
                    )
                    // رقم كامل داخل الحد يتثبت فورًا. الفاضي أو
                    // الرقم بره الحد يستنى لحد ما يخلص كتابة.
                    digits.toIntOrNull()
                        ?.takeIf { it in min..max }
                        ?.let { if (it != value) onChange(it) }
                },
                modifier = Modifier.weight(1f).height(54.dp)
                    .onFocusChanged { focus ->
                        val wasFocused = focused
                        focused = focus.isFocused
                        if (focus.isFocused && !wasFocused) {
                            // الضغطة تظلل الرقم كله: امسح واكتب على طول.
                            textValue = textValue.copy(
                                selection = TextRange(0, textValue.text.length),
                            )
                        } else if (!focus.isFocused && wasFocused) {
                            commit()
                        }
                    },
                textStyle = androidx.compose.ui.text.TextStyle(
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        commit()
                        focusManager.clearFocus()
                    },
                ),
                singleLine = true,
                decorationBox = { inner ->
                    Box(
                        Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (textValue.text.isEmpty()) {
                            Text(
                                "اكتب الرقم",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        inner()
                    }
                },
            )
            IconButton(
                onClick = {
                    focusManager.clearFocus()
                    onChange((value + 1).coerceAtMost(max))
                },
                enabled = value < max,
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "زود")
            }
        }
        Text(
            "اضغط الرقم وامسح واكتب، أو زود وقلل",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

private fun MemorizationMode.logColor(): Color =
    if (this == MemorizationMode.MEMORIZE) {
        Color(0xFFF97316)
    } else {
        Color(0xFF16A34A)
    }

private fun MemorizationMode.logDarkColor(): Color =
    if (this == MemorizationMode.MEMORIZE) {
        Color(0xFFC2410C)
    } else {
        Color(0xFF15803D)
    }

@Composable
internal fun MemorizationLogTabs(
    selected: MemorizationMode,
    memorizeCount: Int,
    reviewCount: Int,
    onSelect: (MemorizationMode) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        listOf(
            MemorizationMode.MEMORIZE to memorizeCount,
            MemorizationMode.REVIEW to reviewCount,
        ).forEach { (candidate, count) ->
            val isSelected = selected == candidate
            val color = candidate.logColor()
            Box(
                Modifier.weight(1f).heightIn(min = 58.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (isSelected) color
                        else color.copy(alpha = 0.12f)
                    )
                    .border(
                        2.dp,
                        color.copy(alpha = if (isSelected) 1f else 0.65f),
                        RoundedCornerShape(18.dp),
                    )
                    .clickable { onSelect(candidate) }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        if (candidate == MemorizationMode.MEMORIZE) {
                            Icons.Rounded.AutoStories
                        } else Icons.Rounded.Repeat,
                        contentDescription = null,
                        tint = if (isSelected) Color.White else color,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (candidate == MemorizationMode.MEMORIZE) {
                                "سجل الحفظ"
                            } else "سجل المراجعة",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (isSelected) Color.White
                            else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                        Text(
                            "${fmt(count)} جلسة • أحدث حاجة فوق",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isSelected) {
                                Color.White.copy(alpha = 0.92f)
                            } else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MemorizationLogSectionHeader(
    mode: MemorizationMode,
    count: Int,
) {
    val color = mode.logColor()
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(color.copy(alpha = 0.13f))
            .border(1.5.dp, color.copy(alpha = 0.75f), RoundedCornerShape(16.dp))
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(color),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (mode == MemorizationMode.MEMORIZE) {
                    Icons.Rounded.AutoStories
                } else Icons.Rounded.Repeat,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (mode == MemorizationMode.MEMORIZE) {
                    "سجل الحفظ"
                } else "سجل المراجعة",
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
                color = mode.logDarkColor(),
            )
            Text(
                "أحدث جلسة فوق والقديم تحت • اضغط أي بطاقة للتفاصيل",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            fmt(count),
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            color = mode.logDarkColor(),
        )
    }
}

@Composable
private fun MemorizationLogDetailRow(
    label: String,
    value: String,
    accent: Color,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            Modifier.width(118.dp),
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            color = accent,
        )
        Text(
            value,
            Modifier.weight(1f),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 19.sp,
        )
    }
}

@Composable
internal fun MemorizationLogCard(
    log: MemorizationSessionLog,
    showUser: Boolean = false,
    onDelete: (() -> Unit)? = null,
) {
    val selection = log.selection.normalized()
    val range = selection.rangeText { surahDisplayName(it) }
    val started = relativeTime(log.startedAtMs.toString())
    val ended = relativeTime(log.endedAtMs.toString())
    val duration = humanDuration((log.durationMs / 1000).coerceAtLeast(0))
    val accent = selection.mode.logColor()
    val darkAccent = selection.mode.logDarkColor()
    var expanded by remember(log.id) { mutableStateOf(false) }
    val ayahCount = remember(log.id) {
        (selection.fromSurah..selection.toSurah).sumOf { surah ->
            val first = if (surah == selection.fromSurah) {
                selection.fromAyah
            } else 1
            val last = if (surah == selection.toSurah) {
                selection.toAyah
            } else Quran.ayahCount(surah)
            (last - first + 1).coerceAtLeast(0)
        }
    }
    val hintEntries = remember(log.id, log.hintCounts) {
        log.hintCounts.entries
            .filter { it.value > 0 }
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> { it.value }
                    .thenBy { it.key }
            )
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth()
                .background(accent.copy(alpha = 0.07f))
                .border(
                    2.dp,
                    accent.copy(alpha = 0.72f),
                    RoundedCornerShape(22.dp),
                )
                .clickable { expanded = !expanded }
                .animateContentSize()
                .padding(15.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(46.dp).clip(CircleShape)
                        .background(accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (selection.mode == MemorizationMode.MEMORIZE) {
                            Icons.Rounded.AutoStories
                        } else Icons.Rounded.Repeat,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "${selection.mode.title} • $range",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.5.sp,
                        lineHeight = 21.sp,
                    )
                    Text(
                        if (log.completed) {
                            "خلصت كل المرات ✓"
                        } else "جلسة ما كملتش",
                        fontSize = 12.5.sp,
                        color = if (log.completed) darkAccent
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        "بدأ $started • الساعة " +
                            exactClock(log.startedAtMs.toString()),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                    )
                    if (log.hasExactPosition) {
                        Text(
                            "قرأ من سورة " +
                                "${surahDisplayName(log.actualStartSurah)} " +
                                "آية ${fmt(log.actualStartAyah)}، ووقف عند " +
                                "سورة ${surahDisplayName(log.stoppedSurah)} " +
                                "آية ${fmt(log.stoppedAyah)}",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = darkAccent,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Rounded.Delete,
                            contentDescription = "احذف الجلسة",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess
                    else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) {
                        "اقفل التفاصيل"
                    } else "افتح التفاصيل",
                    tint = darkAccent,
                    modifier = Modifier.size(30.dp),
                )
            }

            Spacer(Modifier.height(9.dp))
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.12f))
                    .padding(horizontal = 11.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "التكرار ${fmt(log.repetitionsCompleted)} من " +
                        "${fmt(selection.repetitions)} مرة",
                    Modifier.weight(1f),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    "المدة $duration",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                if (selection.mode == MemorizationMode.MEMORIZE) {
                    Spacer(Modifier.width(9.dp))
                    Text(
                        "صوت الشيخ ${fmt(log.hintTotal)} مرة",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = darkAccent,
                    )
                }
            }

            Text(
                if (expanded) "اضغط البطاقة عشان تقفل التفاصيل"
                else "اضغط البطاقة عشان تشوف التفاصيل كاملة",
                Modifier.fillMaxWidth().padding(top = 7.dp),
                textAlign = TextAlign.Center,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = darkAccent,
            )

            if (expanded) {
                Spacer(Modifier.height(10.dp))
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                        )
                        .border(
                            1.dp,
                            accent.copy(alpha = 0.45f),
                            RoundedCornerShape(16.dp),
                        )
                        .padding(horizontal = 13.dp, vertical = 10.dp),
                ) {
                    if (showUser) {
                        MemorizationLogDetailRow(
                            "المستخدم",
                            listOf(
                                log.displayName,
                                log.email.ifBlank { log.username },
                            ).filter { it.isNotBlank() }
                                .joinToString(" • "),
                            darkAccent,
                        )
                    }
                    MemorizationLogDetailRow(
                        "النوع",
                        if (selection.mode == MemorizationMode.MEMORIZE) {
                            "حفظ"
                        } else "مراجعة",
                        darkAccent,
                    )
                    MemorizationLogDetailRow("قرأ إيه؟", range, darkAccent)
                    if (log.hasExactPosition) {
                        MemorizationLogDetailRow(
                            "بدأ القراءة من",
                            "سورة ${surahDisplayName(log.actualStartSurah)}" +
                                " • آية ${fmt(log.actualStartAyah)}",
                            darkAccent,
                        )
                        MemorizationLogDetailRow(
                            "وقف عند",
                            "سورة ${surahDisplayName(log.stoppedSurah)}" +
                                " • آية ${fmt(log.stoppedAyah)}" +
                                if (log.completed) {
                                    " • خلصها وخلص كل المرات ✓"
                                } else if (log.stoppedWord > 0) {
                                    " • قال ${fmt(log.stoppedWord)} كلمة" +
                                        " منها ولسه هيكمل من الكلمة اللي بعدها"
                                } else {
                                    " • لسه هيبدأ الآية دي"
                                },
                            darkAccent,
                        )
                    } else {
                        MemorizationLogDetailRow(
                            "موضع الوقوف",
                            "مش متسجل في الجلسة القديمة دي",
                            darkAccent,
                        )
                    }
                    MemorizationLogDetailRow(
                        "عدد الآيات",
                        "${fmt(ayahCount)} آية",
                        darkAccent,
                    )
                    MemorizationLogDetailRow(
                        "بدأ إمتى؟",
                        "$started • الساعة " +
                            exactClock(log.startedAtMs.toString()),
                        darkAccent,
                    )
                    MemorizationLogDetailRow(
                        "خلص إمتى؟",
                        "$ended • الساعة " +
                            exactClock(log.endedAtMs.toString()),
                        darkAccent,
                    )
                    MemorizationLogDetailRow("قعد قد إيه؟", duration, darkAccent)
                    MemorizationLogDetailRow(
                        "التكرار",
                        "خلص ${fmt(log.repetitionsCompleted)} من " +
                            "${fmt(selection.repetitions)} مرة" +
                            if (log.completed) {
                                " • خلص كل المرات ✓"
                            } else {
                                " • فاضل " +
                                    fmt(
                                        selection.repetitions -
                                            log.repetitionsCompleted
                                    ) + " مرة"
                            },
                        darkAccent,
                    )

                    if (selection.mode == MemorizationMode.MEMORIZE) {
                        MemorizationLogDetailRow(
                            "صوت الشيخ",
                            if (log.hintTotal == 0) {
                                "ما شغّلش صوت الشيخ خالص"
                            } else {
                                "شغّله ${fmt(log.hintTotal)} مرة في الجلسة كلها"
                            },
                            darkAccent,
                        )
                        if (hintEntries.isNotEmpty()) {
                            Spacer(Modifier.height(5.dp))
                            Text(
                                "شغّل صوت الشيخ عند الآيات دي:",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = darkAccent,
                            )
                            Spacer(Modifier.height(5.dp))
                            hintEntries.forEach { (key, count) ->
                                val parts = key.split(":")
                                val surah = parts.getOrNull(0)
                                    ?.toIntOrNull() ?: 0
                                val ayah = parts.getOrNull(1)
                                    ?.toIntOrNull() ?: 0
                                val isMost = log.mostHintAyah?.first == key
                                Row(
                                    Modifier.fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (isMost) {
                                                accent.copy(alpha = 0.18f)
                                            } else accent.copy(alpha = 0.07f)
                                        )
                                        .padding(
                                            horizontal = 10.dp,
                                            vertical = 7.dp,
                                        ),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "سورة ${surahDisplayName(surah)}" +
                                            " • آية ${fmt(ayah)}",
                                        Modifier.weight(1f),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        "${fmt(count)} مرة",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = darkAccent,
                                    )
                                }
                            }
                            log.mostHintAyah?.let { (key, count) ->
                                val parts = key.split(":")
                                val surah = parts.getOrNull(0)
                                    ?.toIntOrNull() ?: 0
                                val ayah = parts.getOrNull(1)
                                    ?.toIntOrNull() ?: 0
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "أكتر آية محتاجة تركيز: سورة " +
                                        "${surahDisplayName(surah)} آية " +
                                        "${fmt(ayah)}، احتاجت التلميح " +
                                        "${fmt(count)} مرة",
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = darkAccent,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}


/** رحلة فاكهة واحدة من موضع الآية لهدفها فوق. */
private data class MemorizationFruitFlight(
    val id: Long,
    val watermelon: Boolean,
    val startX: Float,
    val startY: Float,
    val delayMs: Int,
)

/**
 * تفاحة كل آية تطير لفوق يمين وتنتهي فوق أيقونة التفاحة نفسها
 * في الشريط العلوي، وبطيخة آخر آية في المرة تطير لفوق شمال
 * وتنتهي فوق أيقونة البطيخة نفسها بدل التفاحة.
 *
 * إحداثيات فيزيائية من الشمال لليمين دائمًا: Modifier.offset
 * بنسخة اللامدا يستخدم placeRelative فينعكس X في RTL (العربي)
 * والفاكهة تروح عكس هدفها، زي ما أحمد شاف. الحل هنا:
 * align(Alignment.TopLeft) الفيزيائي + absoluteOffset، والهدف
 * مركز الأيقونة المقاس فعليًا على الشاشة (targetCenterPx)
 * مش نسبة تخمينية، فالوصول فوق الأيقونة بالضبط على أي مقاس.
 * حركة واحدة خفيفة بـAnimatable، بلا صور أو مكتبات، وما
 * بتوقفش القراءة ولا تستنى الوصول.
 */
@Composable
private fun BoxScope.FlyingMemorizationFruit(
    flight: MemorizationFruitFlight,
    pageSize: IntSize,
    targetCenterPx: androidx.compose.ui.geometry.Offset?,
    onArrived: () -> Unit,
) {
    if (pageSize.width <= 0 || pageSize.height <= 0) return
    val density = LocalDensity.current
    val progress = remember(flight.id) { Animatable(0f) }
    var fruitSize by remember(flight.id) { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(flight.id) {
        if (flight.delayMs > 0) delay(flight.delayMs.toLong())
        progress.animateTo(
            1f,
            tween(
                durationMillis = if (flight.watermelon) 780 else 680,
                easing = FastOutSlowInEasing,
            ),
        )
        onArrived()
    }
    val t = progress.value.coerceIn(0f, 1f)
    // البداية والنهاية بالبكسل الفيزيائي من شمال الصفحة ليمينها:
    // التفاحة هدفها اليمين والبطيخة هدفها الشمال.
    val startCenterX = flight.startX * pageSize.width
    val startCenterY = flight.startY * pageSize.height
    val endCenterX = targetCenterPx?.x ?: (
        pageSize.width *
            if (flight.watermelon) 0.075f else 0.925f
        )
    val endCenterY = targetCenterPx?.y
        ?: with(density) { (-82.dp).toPx() }
    val arcPx = kotlin.math.sin(t * Math.PI.toFloat()) *
        pageSize.height *
        if (flight.watermelon) 0.055f else 0.045f
    val centerX = startCenterX + (endCenterX - startCenterX) * t
    val centerY = startCenterY + (endCenterY - startCenterY) * t - arcPx
    // آخر الحركة الفاكهة تصغر لمقاس أيقونتها تقريبًا وهي نازلة
    // فوقها، فتبان إنها دخلت مكانها مش اختفت جنبها.
    val endScale = if (flight.watermelon) 0.52f else 0.70f
    val scale = when {
        t < 0.18f -> 0.68f + (t / 0.18f) * 0.52f
        else -> 1.20f - ((t - 0.18f) / 0.82f) * (1.20f - endScale)
    }
    val alpha = when {
        t < 0.08f -> t / 0.08f
        t > 0.88f -> (1f - t) / 0.12f
        else -> 1f
    }.coerceIn(0f, 1f)
    Text(
        if (flight.watermelon) "🍉" else "🍎",
        fontSize = if (flight.watermelon) 58.sp else 48.sp,
        modifier = Modifier
            .align(androidx.compose.ui.AbsoluteAlignment.TopLeft)
            .zIndex(20f)
            .onSizeChanged { fruitSize = it }
            .absoluteOffset {
                IntOffset(
                    (centerX - fruitSize.width / 2f).toInt(),
                    (centerY - fruitSize.height / 2f).toInt(),
                )
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
                rotationZ = if (flight.watermelon) {
                    -7f + t * 14f
                } else {
                    7f - t * 14f
                }
            },
    )
}

@Composable
fun MemorizationScreen(state: AppState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val eventDispatcher = remember {
        kotlinx.coroutines.Dispatchers.Default.limitedParallelism(1)
    }

    var stage by remember { mutableStateOf(MemorizationStage.SETUP) }
    var mode by remember { mutableStateOf(MemorizationMode.MEMORIZE) }
    var singleSurah by remember { mutableStateOf(true) }
    var fromSurah by remember { mutableIntStateOf(112) }
    var toSurah by remember { mutableIntStateOf(112) }
    var fromAyah by remember { mutableIntStateOf(1) }
    var toAyah by remember { mutableIntStateOf(4) }
    var repetitions by remember { mutableIntStateOf(3) }
    var statusText by remember { mutableStateOf("") }
    var deleteLogId by remember { mutableStateOf<String?>(null) }
    var deleteAllLogs by remember { mutableStateOf(false) }
    var logMode by remember { mutableStateOf(MemorizationMode.MEMORIZE) }
    var preferences by remember { mutableStateOf(MemorizationPreferences()) }
    var preferencesLoadedFor by remember { mutableStateOf<String?>(null) }
    var actualStartSurah by remember { mutableIntStateOf(112) }
    var actualStartAyah by remember { mutableIntStateOf(1) }
    var activeEncouragementTask by remember {
        mutableStateOf<EncouragementTask?>(null)
    }
    var pendingEncouragementTask by remember {
        mutableStateOf<EncouragementTask?>(null)
    }
    // «شجّع ابنك وبنتك» خانة واحدة تفتح صفحة لوحدها، وجنبها
    // خانة «الترتيب» تفتح ترتيب الحفظ والمراجعة بالتفاح.
    var encouragementPageOpen by remember { mutableStateOf(false) }
    var memorizationLeaderboardOpen by remember { mutableStateOf(false) }
    var encouragementHistoryOpen by remember { mutableStateOf(false) }
    // أحداث تفاح الجلسة الحالية عشان الإبطال يشيل تفاحته.
    var sessionAppleEventIds by remember {
        mutableStateOf<Map<String, String>>(emptyMap())
    }

    var selection by remember { mutableStateOf(MemorizationSelection()) }
    var refs by remember { mutableStateOf<List<Pair<Int, Int>>>(emptyList()) }
    var wordCounts by remember { mutableStateOf<List<Int>>(emptyList()) }
    var prefixWords by remember { mutableStateOf<List<Int>>(emptyList()) }
    var totalWords by remember { mutableIntStateOf(0) }
    var curSurah by remember { mutableIntStateOf(112) }
    var curAyah by remember { mutableIntStateOf(1) }
    var curWord by remember { mutableIntStateOf(0) }
    var doneKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var completedRounds by remember { mutableIntStateOf(0) }
    var phase by remember { mutableStateOf(ReadPhase.IDLE) }
    var gate by remember { mutableStateOf<StrictReadingGate?>(null) }
    var playingReciter by remember { mutableStateOf(false) }
    var listenJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var sessionJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var listenGen by remember { mutableIntStateOf(0) }
    var segmentEnd by remember { mutableStateOf(112 to 4) }
    var segmentRestartNeeded by remember { mutableStateOf(false) }
    var segmentGen by remember { mutableIntStateOf(0) }
    var fontFailed by remember { mutableStateOf(false) }
    var startedAtMs by remember { mutableLongStateOf(0L) }
    var sessionId by remember { mutableStateOf("") }
    var hintCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var logRecorded by remember { mutableStateOf(false) }
    var lowAudio by remember { mutableStateOf(false) }
    var fruitFlights by remember {
        mutableStateOf<List<MemorizationFruitFlight>>(emptyList())
    }
    var nextFruitFlightId by remember { mutableLongStateOf(1L) }
    var fruitStartX by remember { mutableFloatStateOf(0.5f) }
    var fruitStartY by remember { mutableFloatStateOf(0.55f) }

    fun launchFruit(watermelon: Boolean, delayMs: Int = 0) {
        val flight = MemorizationFruitFlight(
            id = nextFruitFlightId++,
            watermelon = watermelon,
            startX = fruitStartX.coerceIn(0.10f, 0.90f),
            startY = fruitStartY.coerceIn(0.14f, 0.86f),
            delayMs = delayMs,
        )
        // سقف صغير للرحلات المتزامنة عشان القراءة السريعة تفضل خفيفة.
        fruitFlights = (fruitFlights + flight).takeLast(5)
    }

    fun draftSelection(): MemorizationSelection = MemorizationSelection(
        mode = mode,
        fromSurah = fromSurah,
        toSurah = if (singleSurah) fromSurah else toSurah,
        fromAyah = fromAyah,
        toAyah = toAyah,
        repetitions = repetitions,
    ).normalized()

    fun wordCount(ref: Pair<Int, Int>): Int =
        (Quran.words(ref.first, ref.second).size -
            Quran.basmalaOffset(ref.first, ref.second)).coerceAtLeast(1)

    fun currentIndex(): Int =
        refs.indexOf(curSurah to curAyah).coerceAtLeast(0)

    fun updateProgress() {
        if (refs.isEmpty() || totalWords <= 0) {
            state.memorizationProgressPercent = 0
            state.memorizationRemainingRepetitions =
                (repetitions - completedRounds).coerceAtLeast(0)
            return
        }
        val before = prefixWords.getOrElse(currentIndex()) { 0 }
        state.memorizationProgressPercent = memorizationProgressPercent(
            completedRounds = completedRounds,
            wordsBeforeCurrent = before,
            currentWord = curWord,
            wordsPerRound = totalWords,
            repetitions = selection.repetitions,
        )
        state.memorizationRemainingRepetitions =
            (selection.repetitions - completedRounds).coerceAtLeast(0)
    }


    fun checkpointFromCurrent(): MemorizationCheckpoint {
        val chosen = if (stage == MemorizationStage.SETUP) {
            draftSelection()
        } else selection.normalized()
        return MemorizationCheckpoint(
            selection = chosen,
            singleSurah = singleSurah,
            completedRounds = completedRounds,
            currentSurah = curSurah,
            currentAyah = curAyah,
            currentWord = curWord,
            doneKeys = doneKeys,
            completed = stage == MemorizationStage.DONE ||
                completedRounds >= chosen.repetitions,
        ).normalized()
    }

    fun persistCheckpoint() {
        val username = state.me?.username ?: state.store.username ?: ""
        if (username.isBlank() || preferencesLoadedFor != username) return
        val task = activeEncouragementTask
        if (task != null && stage != MemorizationStage.SETUP) {
            // مهمة ولي الأمر لها موضعها لوحدها؛ ما تدوسش على
            // اختيارات وعداد وموضع الحفظ/المراجعة الشخصية.
            state.saveEncouragementCheckpoint(
                task.id, checkpointFromCurrent(),
            )
            return
        }
        preferences = preferences.withCheckpoint(checkpointFromCurrent())
        state.saveMemorizationPreferences(preferences)
    }

    fun syncActiveEncouragement(
        completed: Boolean = false,
        log: MemorizationSessionLog? = null,
    ) {
        val task = activeEncouragementTask ?: return
        state.syncEncouragementProgress(
            task = task,
            checkpoint = checkpointFromCurrent(),
            sessionLog = log,
            completed = completed,
        ) { ok, message ->
            if (message.isNotBlank() &&
                (completed || !ok)) {
                statusText = message
            }
        }
    }

    fun prepareRefs(chosen: MemorizationSelection) {
        selection = chosen
        refs = chosen.refs()
        wordCounts = refs.map { wordCount(it) }
        prefixWords = wordCounts.runningFold(0) { acc, count -> acc + count }
            .dropLast(1)
        totalWords = wordCounts.sum().coerceAtLeast(1)
    }

    fun normalizeCurrentPosition() {
        if (refs.isEmpty()) return
        var index = refs.indexOf(curSurah to curAyah)
        if (index < 0) {
            index = 0
            curSurah = refs.first().first
            curAyah = refs.first().second
            curWord = 0
        }
        val count = wordCounts.getOrElse(index) { 1 }.coerceAtLeast(1)
        if (curWord >= count && index < refs.lastIndex) {
            doneKeys = doneKeys + ayahKey(curSurah, curAyah)
            val next = refs[index + 1]
            curSurah = next.first
            curAyah = next.second
            curWord = 0
            index++
        } else {
            curWord = curWord.coerceIn(0, count)
        }
        if (doneKeys.isEmpty() && index > 0) {
            doneKeys = refs.take(index)
                .map { ayahKey(it.first, it.second) }.toSet()
        }
    }

    fun applyCheckpoint(checkpoint: MemorizationCheckpoint) {
        val cp = checkpoint.normalized()
        val chosen = cp.selection
        mode = chosen.mode
        logMode = chosen.mode
        singleSurah = cp.singleSurah
        fromSurah = chosen.fromSurah
        toSurah = chosen.toSurah
        fromAyah = chosen.fromAyah
        toAyah = chosen.toAyah
        repetitions = chosen.repetitions
        prepareRefs(chosen)
        completedRounds = cp.completedRounds
        curSurah = cp.currentSurah
        curAyah = cp.currentAyah
        curWord = cp.currentWord
        doneKeys = cp.doneKeys
        hintCounts = emptyMap()
        normalizeCurrentPosition()
        actualStartSurah = curSurah
        actualStartAyah = curAyah
        updateProgress()
    }

    fun resetProgressForCurrentChoice() {
        val chosen = draftSelection()
        prepareRefs(chosen)
        val first = refs.first()
        completedRounds = 0
        curSurah = first.first
        curAyah = first.second
        curWord = 0
        doneKeys = emptySet()
        hintCounts = emptyMap()
        actualStartSurah = first.first
        actualStartAyah = first.second
        updateProgress()
    }

    /** أي تغيير اختيار يحفظه فورًا ويبدأ عداده وموضعه من الأول. */
    fun choicesChanged() {
        val chosen = draftSelection()
        val saved = preferences.checkpoint(mode)
        if (chosen != saved.selection || singleSurah != saved.singleSurah) {
            resetProgressForCurrentChoice()
        } else {
            prepareRefs(chosen)
            updateProgress()
        }
        persistCheckpoint()
    }

    fun switchMode(candidate: MemorizationMode) {
        if (candidate == mode) {
            logMode = candidate
            return
        }
        persistCheckpoint()
        val checkpoint = preferences.checkpoint(candidate)
        preferences = preferences.copy(lastMode = candidate)
        applyCheckpoint(checkpoint)
        persistCheckpoint()
    }

    fun currentLog(
        endedAtMs: Long,
        completed: Boolean,
    ): MemorizationSessionLog = MemorizationSessionLog(
        id = sessionId.ifBlank { UUID.randomUUID().toString() },
        username = state.me?.username ?: state.store.username ?: "",
        email = state.me?.email ?: state.me?.username ?: "",
        displayName = state.me?.displayName ?: "",
        selection = selection,
        repetitionsCompleted = completedRounds,
        startedAtMs = startedAtMs,
        endedAtMs = endedAtMs,
        durationMs = (endedAtMs - startedAtMs).coerceAtLeast(0),
        completed = completed,
        actualStartSurah = actualStartSurah,
        actualStartAyah = actualStartAyah,
        stoppedSurah = if (completed) {
            refs.lastOrNull()?.first ?: curSurah
        } else curSurah,
        stoppedAyah = if (completed) {
            refs.lastOrNull()?.second ?: curAyah
        } else curAyah,
        stoppedWord = if (completed) {
            wordCounts.lastOrNull() ?: curWord
        } else curWord,
        hintCounts = if (selection.mode == MemorizationMode.MEMORIZE) {
            hintCounts
        } else emptyMap(),
        encouragementTaskId = activeEncouragementTask?.id.orEmpty(),
        pendingSync = true,
    ).normalized()

    fun saveDraft() {
        persistCheckpoint()
        if (stage != MemorizationStage.SESSION || startedAtMs <= 0L) return
        state.saveMemorizationDraft(
            currentLog(System.currentTimeMillis(), completed = false)
        )
    }

    fun recordLog(completed: Boolean) {
        if (logRecorded || startedAtMs <= 0L) return
        logRecorded = true
        val log = currentLog(System.currentTimeMillis(), completed)
        state.recordMemorizationLog(log)
        if (activeEncouragementTask != null) {
            syncActiveEncouragement(completed = completed, log = log)
        }
    }

    fun stopAudioOnly() {
        listenGen++
        segmentGen++
        sessionJob?.cancel(); sessionJob = null
        listenJob?.cancel(); listenJob = null
        if (playingReciter) {
            state.reciterPlayer.stop()
            playingReciter = false
        }
        runCatching { state.tilawa.stopSession() }
        phase = ReadPhase.IDLE
        state.readingActive = false
        lowAudio = false
    }

    fun finishToSetup(completed: Boolean) {
        val wasTask = activeEncouragementTask != null
        if (stage == MemorizationStage.SESSION) recordLog(completed)
        stopAudioOnly()
        gate = null
        state.memorizationActive = false
        stage = MemorizationStage.SETUP
        if (!wasTask) statusText = ""
        // الاختيار والعداد وموضع الوقوف يفضلوا زي ما هما.
        updateProgress()
        persistCheckpoint()
        activeEncouragementTask = null
        pendingEncouragementTask = null
        state.loadMemorizationLogs()
    }

    fun finishCompleted() {
        recordLog(completed = true)
        stopAudioOnly()
        gate = null
        completedRounds = selection.repetitions
        state.memorizationProgressPercent = 100
        state.memorizationRemainingRepetitions = 0
        state.memorizationActive = true
        stage = MemorizationStage.DONE
        statusText = if (activeEncouragementTask != null) {
            "خلصت المهمة كلها، بنأكدها عند الخادم عشان الجواهر تنزل مرة واحدة"
        } else ""
        persistCheckpoint()
    }

    fun newGate(): StrictReadingGate {
        val specs = refs.map { ref ->
            GateAyah(ref.first, ref.second, wordCount(ref))
        }
        val start = if ((curSurah to curAyah) in refs) {
            curSurah to curAyah
        } else refs.first()
        return StrictReadingGate(
            specs,
            GateAyah(start.first, start.second, wordCount(start)),
            curWord.coerceAtLeast(0),
        )
    }

    fun syncFromGate() {
        val g = gate ?: return
        curSurah = g.currentAyah.surah
        curAyah = g.currentAyah.ayah
        curWord = g.acceptedWords
        updateProgress()
    }

    var startSegmentRef: suspend (Pair<Int, Int>) -> Boolean = { false }

    fun restartSegmentIfListening() {
        // أثناء تلميح الشيخ التعرف مكتوم؛ إعادة فتح المقطع تستنى
        // لحد ما الصوت يقف حتى لا يفتح المايك على صوت الشيخ.
        if (phase != ReadPhase.LISTENING) return
        if (playingReciter) {
            segmentRestartNeeded = true
            return
        }
        val from = curSurah to curAyah
        val gen = ++segmentGen
        scope.launch {
            // إعادة المرة تبدأ من أول الاختيار من غير قفز في البوابة.
            if (!startSegmentRef(from) && gen == segmentGen &&
                phase == ReadPhase.LISTENING && !playingReciter) {
                phase = ReadPhase.IDLE
                state.readingActive = false
                statusText = "المايك وقف، دوس عليه عشان تكمل من نفس الكلمة"
            }
        }
    }

    fun completeRound() {
        completedRounds++
        launchFruit(watermelon = true)
        if (completedRounds >= selection.repetitions) {
            finishCompleted()
            return
        }
        if (activeEncouragementTask != null) {
            syncActiveEncouragement(completed = false)
        }
        val first = refs.first()
        doneKeys = emptySet()
        curSurah = first.first
        curAyah = first.second
        curWord = 0
        gate = newGate()
        updateProgress()
        persistCheckpoint()
        saveDraft()
        statusText = "خلصت مرة ✓ فاضل ${fmt(selection.repetitions - completedRounds)}"
        // لو أول الاختيار بره مقطع المحرك الحالي، أثر عبور
        // المقطع هيعيد الفتح. إعادة الفتح هنا بس لو لسه جوه
        // نفس المقطع، عشان ما نفتحش المحرك مرتين ورا بعض.
        if (first.first == segmentEnd.first &&
            first.second <= segmentEnd.second) {
            restartSegmentIfListening()
        }
    }

    fun applyGateDecision(decision: GateDecision) {
        if (decision.invalidated.isNotEmpty()) {
            doneKeys = doneKeys - decision.invalidated
                .map { ayahKey(it.surah, it.ayah) }.toSet()
            // آية اتبطلت في نفس الجلسة: تفاحتها تتشال، فالترتيب
            // ما يحسبش آية ما كملتش فعلًا.
            decision.invalidated.forEach { ref ->
                val key = "${completedRounds}:${ref.surah}:${ref.ayah}"
                sessionAppleEventIds[key]?.let { eventId ->
                    state.removeMemorizationApple(eventId)
                    sessionAppleEventIds = sessionAppleEventIds - key
                }
            }
        }
        var completedLast = false
        if (decision.completed.isNotEmpty()) {
            doneKeys = doneKeys + decision.completed
                .map { ayahKey(it.surah, it.ayah) }.toSet()
            // كل آية حفظ أو مراجعة مكتملة بالبوابة = تفاحة واحدة
            // بمعرّف فريد، فالتكرار أو إعادة الفتح ما يزودش.
            decision.completed.forEach { ref ->
                val key = "${completedRounds}:${ref.surah}:${ref.ayah}"
                if (key !in sessionAppleEventIds) {
                    val eventId = java.util.UUID.randomUUID().toString()
                    sessionAppleEventIds =
                        sessionAppleEventIds + (key to eventId)
                    state.recordMemorizationApple(
                        eventId = eventId,
                        surah = ref.surah,
                        ayah = ref.ayah,
                        modeId = selection.mode.id,
                        sessionId = sessionId,
                        roundIndex = completedRounds,
                    )
                }
            }
            val last = refs.lastOrNull()
            completedLast = last != null && decision.completed.any {
                it.surah == last.first && it.ayah == last.second
            }
            val appleCount = decision.completed.size -
                if (completedLast) 1 else 0
            repeat(appleCount.coerceAtLeast(0)) { index ->
                launchFruit(watermelon = false, delayMs = index * 90)
            }
        }
        syncFromGate()
        if (completedLast) {
            completeRound()
        } else if (decision.changed || decision.completed.isNotEmpty() ||
            decision.invalidated.isNotEmpty()) {
            persistCheckpoint()
            saveDraft()
            if (decision.completed.isNotEmpty() &&
                activeEncouragementTask != null) {
                // كل آية مكتملة تتأكد عند الخادم فورًا، فإتمام آخر
                // آية قبل الانتهاء ما يستناش خروج الجلسة.
                syncActiveEncouragement(completed = false)
            }
        }
    }

    fun expectedWordsForAsr(): List<ExpectedWord> {
        val out = mutableListOf<ExpectedWord>()
        var index = currentIndex()
        var start = curWord.coerceAtLeast(0)
        while (index < refs.size && out.size < 80) {
            val ref = refs[index]
            val words = Quran.words(ref.first, ref.second)
                .drop(Quran.basmalaOffset(ref.first, ref.second))
                .filter { w -> w.any { it in '\u0621'..'\u064A' || it == '\u0671' } }
            for (i in start until words.size) {
                out += ExpectedWord(ref.first, ref.second, i + 1, words[i])
                if (out.size >= 80) break
            }
            index++
            start = 0
        }
        return out
    }

    fun onPosition(
        event: TilawaEvent.Position,
        expectedGate: StrictReadingGate? = gate,
    ) {
        // صوت الشيخ للتلميح بس: لا يكتب كلمة ولا يحرك البوابة.
        // حدث قديم من مقطع/مرة سابقة لا يلمس بوابة المرة الجديدة.
        if (playingReciter || phase != ReadPhase.LISTENING) return
        val g = gate ?: return
        if (expectedGate != null && g !== expectedGate) return
        val cand = event.observed.maxByOrNull { it.confidence }
        fun dev.tilawa.WordRef.toGateWord() = GateWord(surah, ayah, word)
        val decision = g.onPosition(
            GatePosition(
                timeMs = event.timeMs,
                state = event.state,
                expected = event.expected?.toGateWord(),
                candidate = cand?.let {
                    GateCandidate(
                        word = it.word.toGateWord(),
                        spanStart = it.spanStart.toGateWord(),
                        spanEnd = it.spanEnd.toGateWord(),
                        confidence = it.confidence,
                        per = it.per,
                    )
                },
                candidates = event.observed.map {
                    GateCandidate(
                        word = it.word.toGateWord(),
                        spanStart = it.spanStart.toGateWord(),
                        spanEnd = it.spanEnd.toGateWord(),
                        confidence = it.confidence,
                        per = it.per,
                    )
                },
                hypotheses = event.hypotheses.map {
                    GateCandidate(
                        word = it.word.toGateWord(),
                        spanStart = it.spanStart.toGateWord(),
                        spanEnd = it.spanEnd.toGateWord(),
                        confidence = it.confidence,
                        per = it.per,
                    )
                },
                hold = event.hold,
                spanHold = event.spanHold,
                relocatedTo = event.relocated?.second?.toGateWord(),
                withdrawn = event.withdrawn.map { it.toGateWord() },
            )
        )
        cand?.let { lowAudio = it.confidence in 0.0..0.45 || it.per > 0.45 }
        applyGateDecision(decision)
    }

    fun onChecker(
        event: TilawaEvent.Checker,
        expectedGate: StrictReadingGate? = gate,
    ) {
        if (playingReciter || phase != ReadPhase.LISTENING) return
        val g = gate ?: return
        if (expectedGate != null && g !== expectedGate) return
        applyGateDecision(
            g.onChecker(
                GateChecker(
                    id = event.id,
                    state = event.state,
                    errorClass = event.errorClass,
                    location = GateWord(
                        event.location.surah,
                        event.location.ayah,
                        event.location.word,
                    ),
                    due = event.due,
                    timeMs = System.currentTimeMillis(),
                    confidence = event.confidence,
                )
            )
        )
    }

    suspend fun startSegmentNow(from: Pair<Int, Int>): Boolean {
        val gen = segmentGen
        val selectionEndAyah = if (from.first == selection.toSurah) {
            selection.toAyah
        } else Quran.ayahCount(from.first)
        val endAyah = minOf(selectionEndAyah, from.second + 39)
        segmentEnd = from.first to endAyah
        val segmentGate = gate
        val started = runCatching {
            state.tilawa.startPassage(
                scope = scope,
                surah = from.first,
                fromAyah = from.second,
                toAyah = endAyah,
                onPosition = { event ->
                    scope.launch(eventDispatcher) {
                        onPosition(event, segmentGate)
                    }
                },
                onChecker = { event ->
                    scope.launch(eventDispatcher) {
                        onChecker(event, segmentGate)
                    }
                },
                onError = { message ->
                    scope.launch {
                        if (gen == segmentGen && phase != ReadPhase.IDLE) {
                            stopAudioOnly()
                            statusText =
                                "المايك وقف، دوس عليه عشان تكمل من نفس الكلمة"
                        }
                    }
                },
                expectedWords = { expectedWordsForAsr() },
            )
        }.getOrElse { error ->
            if (error is kotlinx.coroutines.CancellationException) throw error
            false
        }
        if (started && gen == segmentGen) segmentRestartNeeded = false
        return started && gen == segmentGen
    }

    startSegmentRef = { from -> startSegmentNow(from) }

    fun startMic() {
        if (stage != MemorizationStage.SESSION) return
        if (!state.isOnline) {
            statusText = "لازم نت عشان المايك يشتغل في الحفظ والمراجعة"
            return
        }
        if (fontFailed) {
            statusText = "خط المصحف ما اتحملش على الجهاز، اقفل البرنامج وافتحه تاني"
            return
        }
        listenGen++
        segmentGen++
        listenJob?.cancel(); listenJob = null
        if (playingReciter) {
            state.reciterPlayer.stop()
            playingReciter = false
        }
        phase = ReadPhase.PREPARING
        state.readingActive = true
        statusText = ""
        val gen = listenGen
        sessionJob?.cancel()
        sessionJob = scope.launch {
            try {
                while (!state.quranReady) delay(50)
                if (gen != listenGen) return@launch
                // لو الجلسة بدأت قبل اكتمال بيانات القرآن، أعد حساب
                // كلمات التقدم من البيانات الكاملة قبل إنشاء البوابة.
                wordCounts = refs.map { wordCount(it) }
                prefixWords = wordCounts
                    .runningFold(0) { acc, count -> acc + count }
                    .dropLast(1)
                totalWords = wordCounts.sum().coerceAtLeast(1)
                updateProgress()
                if (!state.tilawa.isReady) {
                    state.tilawa.ensureReadyPercent { }
                    if (gen != listenGen) return@launch
                    if (!state.tilawa.isReady) {
                        throw IllegalStateException("tilawa unavailable")
                    }
                }
                if (gate == null) {
                    gate = kotlinx.coroutines.withContext(
                        kotlinx.coroutines.Dispatchers.Default
                    ) { newGate() }
                }
                if (!startSegmentNow(curSurah to curAyah)) {
                    throw IllegalStateException("recorder unavailable")
                }
                if (gen != listenGen) {
                    runCatching { state.tilawa.stopSession() }
                    return@launch
                }
                phase = ReadPhase.LISTENING
                state.readingActive = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (gen == listenGen) {
                    phase = ReadPhase.IDLE
                    state.readingActive = false
                    statusText =
                        "المايك ما اشتغلش، اتأكد من النت ودوس عليه تاني"
                }
            }
        }
    }

    fun stopMic() {
        val wasPreparing = phase == ReadPhase.PREPARING
        listenGen++
        segmentGen++
        sessionJob?.cancel(); sessionJob = null
        listenJob?.cancel(); listenJob = null
        if (playingReciter) {
            state.reciterPlayer.stop()
            playingReciter = false
        }
        runCatching { state.tilawa.stopSession() }
        phase = ReadPhase.IDLE
        state.readingActive = false
        lowAudio = false
        if (!wasPreparing) {
            gate?.let { applyGateDecision(it.finish()) }
        }
        saveDraft()
    }

    fun beginSession(
        startMicNow: Boolean,
        task: EncouragementTask? = null,
    ) {
        if (task != null && !task.isPending) {
            statusText = "المهمة دي خلصت أو مدتها انتهت"
            return
        }
        if (task != null && task.expiresAtMs > 0L &&
            System.currentTimeMillis() >= task.expiresAtMs) {
            statusText = "مدة المهمة خلصت، والخادم بيحسم الرجوع مرة واحدة"
            scope.launch { runCatching { state.pollOnce() } }
            return
        }
        activeEncouragementTask = task
        pendingEncouragementTask = null
        sessionAppleEventIds = emptyMap()
        val chosen: MemorizationSelection
        val saved: MemorizationCheckpoint
        if (task != null) {
            chosen = task.selection.normalized()
            mode = chosen.mode
            logMode = chosen.mode
            singleSurah = chosen.fromSurah == chosen.toSurah
            fromSurah = chosen.fromSurah
            toSurah = chosen.toSurah
            fromAyah = chosen.fromAyah
            toAyah = chosen.toAyah
            repetitions = chosen.repetitions
            // مهمة الابن لازم تخلص كلها في مرة واحدة: كل دخول
            // يبدأ من الأول، والخروج قبل الإتمام الكامل يصفّرها.
            saved = MemorizationCheckpoint(selection = chosen)
        } else {
            chosen = draftSelection()
            saved = preferences.checkpoint(mode).normalized()
        }
        val resume = task == null && saved.selection == chosen &&
            saved.singleSurah == singleSurah &&
            !saved.completed && saved.hasProgress
        prepareRefs(chosen)
        if (resume) {
            completedRounds = saved.completedRounds
            curSurah = saved.currentSurah
            curAyah = saved.currentAyah
            curWord = saved.currentWord
            doneKeys = saved.doneKeys
            normalizeCurrentPosition()
        } else {
            val first = refs.first()
            completedRounds = 0
            curSurah = first.first
            curAyah = first.second
            curWord = 0
            doneKeys = emptySet()
        }
        hintCounts = emptyMap()
        actualStartSurah = curSurah
        actualStartAyah = curAyah
        startedAtMs = System.currentTimeMillis()
        sessionId = UUID.randomUUID().toString()
        logRecorded = false
        gate = null
        phase = ReadPhase.IDLE
        stage = MemorizationStage.SESSION
        state.memorizationActive = true
        updateProgress()
        statusText = when {
            task != null ->
                "مهمة من ${task.senderName} • ${fmt(task.amountGems)} جوهرة"
            resume ->
                "كمّل من سورة ${surahDisplayName(curSurah)} آية ${fmt(curAyah)}"
            else -> ""
        }
        persistCheckpoint()
        saveDraft()
        if (startMicNow) startMic()
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (stage == MemorizationStage.SETUP) {
            beginSession(
                startMicNow = granted,
                task = pendingEncouragementTask,
            )
            if (!granted) {
                statusText = "لازم تسمح بالميكروفون عشان نسمع قراءتك"
            }
        } else if (granted) {
            startMic()
        } else {
            statusText = "لازم تسمح بالميكروفون عشان نسمع قراءتك"
        }
    }

    fun requestMicOrBegin(task: EncouragementTask? = null) {
        pendingEncouragementTask = task
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (stage == MemorizationStage.SETUP) {
            if (granted) beginSession(startMicNow = true, task = task)
            else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else if (granted) {
            startMic()
        } else {
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun resumeAfterHint() {
        if (phase != ReadPhase.LISTENING) return
        // لو المقطع محتاج إعادة فتح، أثر عبور المقطع هيفتحه من
        // الكلمة الحالية؛ ما نفتحش المايك لحظة على مقطع قديم.
        if (segmentRestartNeeded || curSurah != segmentEnd.first ||
            curAyah > segmentEnd.second) return
        runCatching { state.tilawa.resumeListening() }
    }

    fun toggleHint() {
        // صوت الشيخ للحفظ بس، حتى لو الزرار اتداس بالغلط.
        if (selection.mode != MemorizationMode.MEMORIZE ||
            stage != MemorizationStage.SESSION ||
            phase == ReadPhase.PREPARING) return
        if (playingReciter) {
            listenGen++
            listenJob?.cancel(); listenJob = null
            state.reciterPlayer.stop()
            playingReciter = false
            resumeAfterHint()
            return
        }
        val hintSurah = curSurah
        val hintAyah = curAyah
        val key = ayahKey(hintSurah, hintAyah)
        hintCounts = hintCounts + (key to ((hintCounts[key] ?: 0) + 1))
        saveDraft()
        val gen = ++listenGen
        playingReciter = true
        if (phase == ReadPhase.LISTENING) {
            runCatching { state.tilawa.pauseListening() }
        }
        listenJob = scope.launch {
            val finish = {
                if (gen == listenGen) {
                    playingReciter = false
                    listenJob = null
                    resumeAfterHint()
                }
            }
            // التلميح يقول الآية الحالية المطلوبة فقط ويقف عند آخرها.
            // لا يكمل آية بعدها، ولا يكتب كلمة، ولا يحرك مؤشر البوابة.
            // الآية الحالية كاملة من أولها لآخرها فقط، وتقف.
            val ok = state.reciterPlayer.play(
                state.reciter, hintSurah, hintAyah,
            ) {
                scope.launch { finish() }
            }
            if (!ok && gen == listenGen) {
                val count = (hintCounts[key] ?: 1) - 1
                hintCounts = if (count > 0) {
                    hintCounts + (key to count)
                } else hintCounts - key
                saveDraft()
                playingReciter = false
                listenJob = null
                statusText = "معرفناش نشغّل الصوت، اتأكد من النت أول مرة"
                resumeAfterHint()
            }
        }
    }

    LaunchedEffect(state.me?.username) {
        val username = state.me?.username ?: state.store.username ?: ""
        if (username.isNotBlank() && preferencesLoadedFor != username) {
            preferences = state.loadMemorizationPreferences()
            applyCheckpoint(preferences.checkpoint(preferences.lastMode))
            preferencesLoadedFor = username
        }
        state.loadMemorizationLogs()
        if (stage == MemorizationStage.SETUP) {
            state.takeMemorizationDraft()?.let { draft ->
                if (!draft.completed && draft.startedAtMs > 0L) {
                    state.recordMemorizationLog(
                        draft.copy(
                            endedAtMs = maxOf(draft.endedAtMs, draft.startedAtMs),
                            completed = false,
                        )
                    )
                }
            }
        }
    }
    LaunchedEffect(repetitions, completedRounds, curSurah, curAyah, curWord) {
        updateProgress()
    }
    LaunchedEffect(phase, playingReciter) {
        while (phase == ReadPhase.LISTENING && !playingReciter) {
            delay(100)
            val g = gate ?: continue
            scope.launch(eventDispatcher) {
                // tick نفسه لا يكتب ولا يكمل أثناء صوت التلميح.
                if (gate === g && !playingReciter &&
                    phase == ReadPhase.LISTENING) {
                    applyGateDecision(g.tick(System.currentTimeMillis()))
                }
            }
        }
    }
    LaunchedEffect(curSurah, curAyah, phase, playingReciter,
        segmentRestartNeeded) {
        if (phase == ReadPhase.LISTENING && !playingReciter &&
            (segmentRestartNeeded || curSurah != segmentEnd.first ||
                curAyah > segmentEnd.second)) {
            if (!startSegmentNow(curSurah to curAyah) &&
                phase == ReadPhase.LISTENING) {
                phase = ReadPhase.IDLE
                state.readingActive = false
            }
        }
    }
    LaunchedEffect(state.isOnline) {
        if (!state.isOnline && phase != ReadPhase.IDLE) stopMic()
    }
    LaunchedEffect(state.readingStopSignal) {
        if (state.readingStopSignal > 0) {
            if (phase != ReadPhase.IDLE) {
                stopMic()
            } else if (playingReciter) {
                listenGen++
                listenJob?.cancel(); listenJob = null
                state.reciterPlayer.stop()
                playingReciter = false
            }
        }
    }

    LaunchedEffect(
        state.me?.incomingEncouragements,
        activeEncouragementTask?.id,
        stage,
    ) {
        val task = activeEncouragementTask ?: return@LaunchedEffect
        if (stage != MemorizationStage.SESSION) return@LaunchedEffect
        // خلّص كل المرات محليًا ولسه بيأكد عند الخادم: استطلاع
        // رجّع المهمة محسوومة أو عدّى الانتهاء بساعة الجهاز ما
        // يحوّلش الإتمام ده لخروج غير مكتمل؛ الحسم عند الخادم.
        if (completedRounds >= selection.repetitions) {
            return@LaunchedEffect
        }
        val stillPending = state.me?.incomingEncouragements
            ?.any { it.id == task.id && it.isPending } == true
        val expired = task.expiresAtMs > 0L &&
            System.currentTimeMillis() >= task.expiresAtMs
        if (!stillPending || expired) {
            // الخادم حسم المهمة أو المدة خلصت: نقف فورًا، واللوج
            // يتسجل، ومفيش تقدم بعد الانتهاء يتحسب أو يتصرف.
            statusText = if (expired) {
                "مدة المهمة خلصت، والجواهر هترجع للي بعتها مرة واحدة"
            } else {
                "المهمة اتحسمت عند الخادم، شوف رصيدك وإشعاراتك"
            }
            finishToSetup(completed = false)
        }
    }

    val finishOnDispose by rememberUpdatedState {
        persistCheckpoint()
        if (stage == MemorizationStage.SESSION) {
            recordLog(completed = false)
        }
        stopAudioOnly()
        state.memorizationActive = false
    }
    DisposableEffect(Unit) {
        val activity = context as? Activity
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
        onDispose {
            activity?.requestedOrientation =
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            finishOnDispose()
        }
    }
    BackHandler {
        when {
            encouragementHistoryOpen &&
                stage == MemorizationStage.SETUP ->
                encouragementHistoryOpen = false
            encouragementPageOpen &&
                stage == MemorizationStage.SETUP ->
                encouragementPageOpen = false
            memorizationLeaderboardOpen &&
                stage == MemorizationStage.SETUP ->
                memorizationLeaderboardOpen = false
            stage == MemorizationStage.SESSION ->
                finishToSetup(completed = false)
            stage == MemorizationStage.DONE ->
                finishToSetup(completed = true)
            else -> state.screen = com.iqra.app.Screen.READING
        }
    }

    LaunchedEffect(state.me?.username) {
        state.loadFatherEncouragementHistory()
    }
    val incomingEncouragements =
        state.me?.incomingEncouragements.orEmpty()
    val outgoingEncouragements =
        state.me?.outgoingEncouragements.orEmpty()
    val hasEncouragementTasks = incomingEncouragements.isNotEmpty() ||
        outgoingEncouragements.isNotEmpty()
    if (!state.memorizationConfig.enabled && !hasEncouragementTasks &&
        stage == MemorizationStage.SETUP) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("🍎", fontSize = 54.sp)
            Spacer(Modifier.height(10.dp))
            Text(
                "حفظ ومراجعة متوقفة دلوقتي",
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = { state.screen = com.iqra.app.Screen.READING }) {
                Text("رجوع لإقرأ", fontWeight = FontWeight.Bold)
            }
        }
        return
    }

    if (stage == MemorizationStage.SETUP) {
        val chosen = draftSelection()
        val memorizeLogs = state.memorizationLogs
            .filter { it.selection.mode == MemorizationMode.MEMORIZE }
            .sortedByDescending { maxOf(it.endedAtMs, it.startedAtMs) }
        val reviewLogs = state.memorizationLogs
            .filter { it.selection.mode == MemorizationMode.REVIEW }
            .sortedByDescending { maxOf(it.endedAtMs, it.startedAtMs) }
        val visibleLogs = if (logMode == MemorizationMode.MEMORIZE) {
            memorizeLogs
        } else reviewLogs
        // صفحة ترتيب الحفظ والمراجعة بالتفاح لوحدها.
        if (memorizationLeaderboardOpen) {
            MemorizationLeaderboardPage(state) {
                memorizationLeaderboardOpen = false
            }
            return
        }
        // صفحة «شجّع ابنك وبنتك» لوحدها: الإرسال والمهام
        // الجارية (تظهر بس لو موجودة فعلًا).
        if (encouragementPageOpen) {
            LazyColumn(
                Modifier.fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(bottom = 28.dp),
            ) {
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { encouragementPageOpen = false },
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
                            Text(
                                "رجوع",
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "شجّع ابنك وبنتك",
                            fontSize = 21.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
                if (statusText.isNotBlank()) {
                    item {
                        Text(
                            statusText,
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    MaterialTheme.colorScheme.primaryContainer,
                                )
                                .padding(12.dp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme
                                .onPrimaryContainer,
                        )
                    }
                }
                if (encouragementHistoryOpen) {
                    item {
                        EncouragementHistoryPage(state) {
                            encouragementHistoryOpen = false
                        }
                    }
                } else {
                    if (outgoingEncouragements.isNotEmpty()) {
                        item {
                            EncouragementOutgoingCard(
                                state, outgoingEncouragements,
                            )
                        }
                    }
                    // خانة واحدة «السجل» عند الأب بعد أول مهمة،
                    // وتفضل حتى بعد ما الجارية تختفي.
                    if (state.fatherEncouragementHistory.isNotEmpty()) {
                        item {
                            EncouragementHistoryEntryRow(
                                count = state
                                    .fatherEncouragementHistory.size,
                            ) {
                                encouragementHistoryOpen = true
                            }
                        }
                    }
                }
                item {
                    EncouragementSendCard(
                        state = state,
                        initialSelection = chosen,
                        onStatus = { statusText = it },
                    )
                }
            }
            return
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            if (statusText.isNotBlank()) {
                item {
                    Text(
                        statusText,
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(12.dp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            // مهمة الابن أول حاجة قبل أي خانة تانية.
            items(
                incomingEncouragements,
                key = { "incoming-${it.id}" },
            ) { task ->
                EncouragementIncomingCard(task) { chosenTask ->
                    requestMicOrBegin(chosenTask)
                }
            }
            // خانتين جنب بعض: «شجّع ابنك وبنتك» زي «تبرع» في
            // حسابي تفتح صفحة الإرسال والمهام الجارية، وجنبها
            // «الترتيب» تفتح ترتيب الحفظ والمراجعة بالتفاح.
            // الرقم الأخضر يظهر بس لو فيه مهام جارية فعلًا.
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EncouragementEntryRow(
                        activeCount = incomingEncouragements.size +
                            outgoingEncouragements.size,
                        modifier = Modifier.weight(1.55f),
                    ) {
                        encouragementPageOpen = true
                    }
                    MemorizationLeaderboardEntryRow(
                        modifier = Modifier.weight(1f),
                    ) {
                        memorizationLeaderboardOpen = true
                    }
                }
            }
            if (!state.memorizationConfig.enabled) {
                item {
                    Text(
                        "حفظ ومراجعة الشخصية متوقفة دلوقتي، لكن مهام " +
                            "«شجّع ابنك وبنتك» الجارية تفضل شغالة لحد " +
                            "ما تخلص أو مدتها تنتهي.",
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
                            )
                            .padding(14.dp),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = 21.sp,
                    )
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    listOf(
                        MemorizationMode.MEMORIZE to "الآيات مخفية وتظهر كلمة كلمة، وصوت الشيخ للتلميح",
                        MemorizationMode.REVIEW to "سور كاملة من غير اختيار آيات",
                    ).forEach { (candidate, subtitle) ->
                        val selected = mode == candidate
                        Box(
                            Modifier.weight(1f).heightIn(min = 132.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(
                                    if (selected) {
                                        if (candidate == MemorizationMode.MEMORIZE) {
                                            Color(0xFFF97316)
                                        } else Color(0xFF16A34A)
                                    } else MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                                )
                                .border(
                                    2.dp,
                                    if (selected) Color(0xFFC9A227)
                                    else MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(22.dp),
                                )
                                .clickable { switchMode(candidate) }
                                .padding(15.dp),
                        ) {
                            Column {
                                Icon(
                                    if (candidate == MemorizationMode.MEMORIZE) {
                                        Icons.Rounded.AutoStories
                                    } else Icons.Rounded.Repeat,
                                    contentDescription = candidate.title,
                                    tint = if (selected) Color.White
                                    else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(34.dp),
                                )
                                Spacer(Modifier.height(7.dp))
                                Text(
                                    candidate.title,
                                    fontSize = 23.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (selected) Color.White
                                    else MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    subtitle,
                                    fontSize = 12.5.sp,
                                    lineHeight = 17.sp,
                                    color = if (selected) Color.White.copy(alpha = 0.92f)
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "هتختار إزاي؟",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilterChip(
                                selected = singleSurah,
                                onClick = { singleSurah = true; choicesChanged() },
                                label = { Text("سورة واحدة", fontWeight = FontWeight.Bold) },
                            )
                            FilterChip(
                                selected = !singleSurah,
                                onClick = {
                                    singleSurah = false
                                    if (toSurah < fromSurah) toSurah = fromSurah
                                    choicesChanged()
                                },
                                label = { Text("من سورة لسورة", fontWeight = FontWeight.Bold) },
                            )
                        }
                        Spacer(Modifier.height(14.dp))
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
                                choicesChanged()
                            }
                            if (mode == MemorizationMode.MEMORIZE) {
                                Spacer(Modifier.height(12.dp))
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
                                        choicesChanged()
                                    }
                                    MemorizationStepper(
                                        label = "لآية",
                                        value = toAyah,
                                        min = fromAyah,
                                        max = Quran.ayahCount(fromSurah),
                                        modifier = Modifier.weight(1f),
                                    ) { picked -> toAyah = picked; choicesChanged() }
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
                                    choicesChanged()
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
                                    choicesChanged()
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                if (mode == MemorizationMode.MEMORIZE) {
                                    "السور المختارة كاملة من أولها لآخرها"
                                } else {
                                    "مراجعة السور كاملة، من غير اختيار آيات"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("🍉", fontSize = 34.sp)
                            Spacer(Modifier.width(9.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "عدد مرات التكرار",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                                Text(
                                    "البطيخة فوق هتنقص كل مرة كاملة",
                                    fontSize = 12.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            listOf(1, 3, 5, 10).forEach { count ->
                                FilterChip(
                                    selected = repetitions == count,
                                    onClick = { repetitions = count; choicesChanged() },
                                    label = {
                                        Text(
                                            "${fmt(count)} ${if (count == 1) "مرة" else "مرات"}",
                                            fontWeight = FontWeight.Bold,
                                        )
                                    },
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        MemorizationStepper(
                            label = "أو اختار العدد بنفسك",
                            value = repetitions,
                            min = 1,
                            max = MemorizationSelection.MAX_REPETITIONS,
                            modifier = Modifier.fillMaxWidth(),
                        ) { repetitions = it; choicesChanged() }
                    }
                }
            }
            item {
                val savedCheckpoint = preferences.checkpoint(mode).normalized()
                if (savedCheckpoint.selection == chosen &&
                    savedCheckpoint.hasProgress) {
                    Text(
                        "واقف عند سورة ${surahDisplayName(curSurah)} " +
                            "آية ${fmt(curAyah)} • خلصت " +
                            "${fmt(completedRounds)} من ${fmt(repetitions)} مرة" +
                            " • دوس كمّل وهتكمل من نفس الموضع",
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                MaterialTheme.colorScheme.primaryContainer
                            )
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))
                }
                Button(
                    onClick = { requestMicOrBegin() },
                    enabled = state.memorizationConfig.enabled,
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (mode == MemorizationMode.MEMORIZE) {
                            Color(0xFFF97316)
                        } else Color(0xFF16A34A),
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        (if (preferences.checkpoint(mode).normalized()
                                .let { it.selection == chosen && it.hasProgress }) {
                            "كمّل ${mode.title} من سورة " +
                                "${surahDisplayName(curSurah)} آية ${fmt(curAyah)}"
                        } else {
                            "ابدأ ${mode.title} • " +
                                chosen.rangeText { surahDisplayName(it) }
                        }),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "مفيش جواهر ولا ليفل هنا، ده حفظ ومراجعة بس",
                    Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold,
                )
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "سجل جلساتي",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            "الحفظ برتقالي والمراجعة أخضر، وأحدث حاجة فوق، وبيتحذف لوحده بعد شهر",
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (state.memorizationLogs.isNotEmpty()) {
                        TextButton(onClick = { deleteAllLogs = true }) {
                            Icon(Icons.Rounded.Delete, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("احذف الكل", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            item {
                MemorizationLogTabs(
                    selected = logMode,
                    memorizeCount = memorizeLogs.size,
                    reviewCount = reviewLogs.size,
                    onSelect = { logMode = it },
                )
            }
            item {
                MemorizationLogSectionHeader(logMode, visibleLogs.size)
            }
            if (visibleLogs.isEmpty()) {
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(
                            if (logMode == MemorizationMode.MEMORIZE) {
                                "لسه مفيش جلسات حفظ. ابدأ أول جلسة حفظ وهتظهر هنا 🍎"
                            } else {
                                "لسه مفيش جلسات مراجعة. ابدأ أول جلسة مراجعة وهتظهر هنا 🍉"
                            },
                            Modifier.fillMaxWidth().padding(20.dp),
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            } else {
                items(visibleLogs, key = { it.id }) { log ->
                    Column {
                        MemorizationLogCard(
                            log = log,
                            onDelete = if (
                                log.protectedFromRecipientDelete
                            ) null else {
                                { deleteLogId = log.id }
                            },
                        )
                        if (log.protectedFromRecipientDelete) {
                            Text(
                                "دي جلسة مهمة من ولي أمرك، ولوجها ما " +
                                    "يتمسحش من عندك عشان يقدر يتابعه.",
                                Modifier.fillMaxWidth()
                                    .padding(
                                        horizontal = 10.dp,
                                        vertical = 6.dp,
                                    ),
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                    }
                }
            }
        }

        if (deleteLogId != null) {
            AlertDialog(
                onDismissRequest = { deleteLogId = null },
                title = { Text("أنت متأكد؟", fontWeight = FontWeight.ExtraBold) },
                text = { Text("الجلسة دي هتتمسح من سجلك.") },
                confirmButton = {
                    TextButton(onClick = {
                        deleteLogId?.let { state.deleteMyMemorizationLog(it) }
                        deleteLogId = null
                    }) { Text("نعم، احذف", fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(onClick = { deleteLogId = null }) { Text("لا") }
                },
            )
        }
        if (deleteAllLogs) {
            AlertDialog(
                onDismissRequest = { deleteAllLogs = false },
                title = { Text("أنت متأكد؟", fontWeight = FontWeight.ExtraBold) },
                text = {
                    Text(
                        "كل سجل الحفظ والمراجعة الشخصي هيتمسح. " +
                            "جلسات مهام ولي أمرك هتفضل موجودة ومش هتتمسح من عندك.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        state.deleteMyMemorizationLogs()
                        deleteAllLogs = false
                    }) { Text("نعم، احذف الكل", fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(onClick = { deleteAllLogs = false }) { Text("لا") }
                },
            )
        }
        return
    }

    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val pageExtras = Quran.pageAyahs(curSurah, curAyah)
    val window = if (pageExtras.size > 1) {
        pageExtras
    } else {
        val center = currentIndex()
        val start = (center - 5).coerceAtLeast(0)
        val end = (center + 7).coerceAtMost(refs.size)
        refs.subList(start, end)
    }
    val selectedRefs = remember(selection, refs) {
        refs.map { ayahKey(it.first, it.second) }.toSet()
    }
    val landscape = LocalConfiguration.current.orientation ==
        Configuration.ORIENTATION_LANDSCAPE
    var pageSize by remember { mutableStateOf(IntSize.Zero) }
    var pageRootOffset by remember {
        mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
    }
    var wordCenter by remember {
        mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
    }
    val density = LocalDensity.current
    var quranOffsetX by remember { mutableFloatStateOf(0f) }
    var quranOffsetY by remember { mutableFloatStateOf(0f) }
    val pageInfo = remember(curSurah, curAyah, state.extrasReady) {
        Quran.pageInfoOf(curSurah, curAyah)
    }
    val zoomScale = (state.mushafZoom / 100f).coerceIn(1f, 2.5f)
    val zoomActive = true

    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().height(46.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = {
                    finishToSetup(completed = stage == MemorizationStage.DONE)
                },
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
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
            Column(Modifier.weight(1f)) {
                Text(
                    "${selection.mode.title} • " +
                        selection.rangeText { surahDisplayName(it) },
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "خلصت ${fmt(completedRounds)} من ${fmt(selection.repetitions)} مرة",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(if (selection.mode == MemorizationMode.MEMORIZE) "🍎" else "🍉",
                fontSize = 28.sp)
        }
        if (statusText.isNotBlank()) {
            Text(
                statusText,
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(5.dp))
        }

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val controlsReserve = 76.dp
            val frameHeight = (maxHeight - controlsReserve).coerceAtLeast(120.dp)
            val contentHeight = if (landscape) frameHeight * 1.6f else frameHeight
            val contentHeightPx = with(density) { contentHeight.toPx() }

            Box(
                Modifier.align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(frameHeight)
                    // بلا clip هنا عشان الفاكهة تكمل طيرانها فوق
                    // الصفحة لهدفها في الشريط العلوي؛ المصحف نفسه
                    // مقصوص من جوه بطبقته الخاصة.
                    .onSizeChanged { pageSize = it }
                    .onGloballyPositioned { coords ->
                        val pos = coords.positionInRoot()
                        val old = pageRootOffset
                        if (old == null ||
                            kotlin.math.abs(old.x - pos.x) > 0.5f ||
                            kotlin.math.abs(old.y - pos.y) > 0.5f
                        ) {
                            pageRootOffset = pos
                        }
                    },
            ) {
                val pan = remember(
                    pageSize, wordCenter, quranOffsetX, quranOffsetY,
                    zoomScale, zoomActive, contentHeightPx,
                ) {
                    if (!zoomActive || zoomScale <= 1.01f || wordCenter == null ||
                        pageSize.width == 0 || pageSize.height == 0) {
                        androidx.compose.ui.geometry.Offset.Zero
                    } else {
                        val center = androidx.compose.ui.geometry.Offset(
                            wordCenter!!.x + quranOffsetX,
                            wordCenter!!.y + quranOffsetY,
                        )
                        val minX = pageSize.width * (1f - zoomScale)
                        val minY = (pageSize.height - contentHeightPx * zoomScale)
                            .coerceAtMost(0f)
                        androidx.compose.ui.geometry.Offset(
                            (pageSize.width * 0.5f - center.x * zoomScale)
                                .coerceIn(minX, 0f),
                            (pageSize.height * 0.42f - center.y * zoomScale)
                                .coerceIn(minY, 0f),
                        )
                    }
                }
                Box(
                    Modifier.fillMaxWidth()
                        .requiredHeight(contentHeight)
                        .graphicsLayer {
                            scaleX = zoomScale
                            scaleY = zoomScale
                            translationX = pan.x
                            translationY = pan.y
                            transformOrigin = TransformOrigin(0f, 0f)
                            clip = true
                            shape = RoundedCornerShape(18.dp)
                        }
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.verticalGradient(
                                if (state.mushafDark) {
                                    listOf(
                                        Color(0xFF111111), Color.Black,
                                        Color(0xFF0A0A0A),
                                    )
                                } else {
                                    listOf(
                                        Color(0xFFFFFCF2), Color(0xFFFFF8E7),
                                        Color(0xFFFFF0CC),
                                    )
                                }
                            )
                        )
                        .border(3.dp, Color(0xFF064E2B), RoundedCornerShape(18.dp))
                        .padding(4.dp)
                        .border(1.dp, Gold.copy(alpha = 0.9f), RoundedCornerShape(15.dp))
                        .padding(3.dp)
                        .border(
                            1.dp, Color(0xFF0A7A44).copy(alpha = 0.7f),
                            RoundedCornerShape(13.dp),
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            Color(0xFF064E2B), Color(0xFF0A7A44),
                                            Color(0xFF064E2B),
                                        )
                                    )
                                )
                                .border(
                                    1.dp, Gold.copy(alpha = 0.9f),
                                    RoundedCornerShape(12.dp),
                                )
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "ترتيبها ${fmt(window.first().first)}",
                                Modifier.weight(1f),
                                fontFamily = quranFontById(state.font),
                                fontSize = 11.5.sp,
                                color = Color(0xFFFFF6DC),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1, softWrap = false,
                            )
                            Box(
                                Modifier.weight(1.35f)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0xFFFFFCF2))
                                    .border(1.dp, Gold, RoundedCornerShape(50))
                                    .padding(horizontal = 8.dp, vertical = 1.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "سورة ${surahDisplayName(window.first().first)}",
                                    fontFamily = quranFontById(state.font),
                                    fontSize = 14.sp,
                                    color = Color(0xFF064E2B),
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1, softWrap = false,
                                )
                            }
                            Text(
                                "عدد الآيات ${fmt(Quran.ayahCount(window.first().first))}",
                                Modifier.weight(1f),
                                fontFamily = quranFontById(state.font),
                                fontSize = 11.5.sp,
                                color = Color(0xFFFFF6DC),
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.End,
                                maxLines = 1, softWrap = false,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        QuranPageView(
                            window = window,
                            curSurah = curSurah,
                            curAyah = curAyah,
                            curWord = curWord,
                            doneKeys = doneKeys,
                            listening = phase == ReadPhase.LISTENING,
                            highlightWord = -1,
                            playingReciter = playingReciter,
                            mushafDark = state.mushafDark,
                            shape = state.shape,
                            font = state.font,
                            extrasReady = state.extrasReady,
                            hiddenMode = true,
                            selectedRefs = selectedRefs,
                            modifier = Modifier.weight(1f).fillMaxWidth()
                                .onPlaced {
                                    quranOffsetX = it.positionInParent().x
                                    quranOffsetY = it.positionInParent().y
                                },
                            onFontFailed = {
                                fontFailed = true
                                statusText =
                                    "خط المصحف ما اتحملش على الجهاز، اقفل البرنامج وافتحه تاني"
                                if (phase != ReadPhase.IDLE) stopMic()
                            },
                            onCurrentWordGeometry = { cx, cy, _, _, _ ->
                                if (pageSize.width > 0 && pageSize.height > 0) {
                                    fruitStartX = (cx / pageSize.width)
                                        .coerceIn(0.10f, 0.90f)
                                    fruitStartY = ((cy + 64f) / pageSize.height)
                                        .coerceIn(0.14f, 0.86f)
                                }
                                val center = androidx.compose.ui.geometry.Offset(cx, cy)
                                if (wordCenter == null ||
                                    kotlin.math.abs(center.x - wordCenter!!.x) > 1f ||
                                    kotlin.math.abs(center.y - wordCenter!!.y) > 1f) {
                                    wordCenter = center
                                }
                            },
                        )
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            Color(0xFF064E2B), Color(0xFF0A7A44),
                                            Color(0xFF064E2B),
                                        )
                                    )
                                )
                                .border(
                                    1.dp, Gold.copy(alpha = 0.85f),
                                    RoundedCornerShape(10.dp),
                                )
                                .padding(horizontal = 10.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                pageInfo?.let { "الجزء ${fmt(it.second)}" } ?: "",
                                Modifier.weight(1f),
                                fontSize = 11.5.sp, color = Color(0xFFFFF6DC),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1, softWrap = false,
                            )
                            Text(
                                pageInfo?.let { "صفحة ${fmt(it.first)}" } ?: "",
                                Modifier.weight(1f),
                                fontSize = 12.sp, color = Color(0xFFFFF6DC),
                                fontWeight = FontWeight.ExtraBold,
                                textAlign = TextAlign.Center,
                                maxLines = 1, softWrap = false,
                            )
                            Text(
                                pageInfo?.let {
                                    "الحزب ${fmt((it.third + 3) / 4)}"
                                } ?: "",
                                Modifier.weight(1f),
                                fontSize = 11.5.sp, color = Color(0xFFFFF6DC),
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.End,
                                maxLines = 1, softWrap = false,
                            )
                        }
                    }
                }

                fruitFlights.forEach { flight ->
                    key(flight.id) {
                        FlyingMemorizationFruit(
                            flight = flight,
                            pageSize = pageSize,
                            // مركز أيقونة الفاكهة نفسها في الشريط
                            // العلوي، محوّل لإحداثيات صفحة المصحف
                            // الفيزيائية: تفاحة يمين وبطيخة شمال.
                            targetCenterPx = pageRootOffset?.let { root ->
                                val iconCenter = if (flight.watermelon) {
                                    state.memorizationWatermelonIconCenterInRoot
                                } else {
                                    state.memorizationAppleIconCenterInRoot
                                }
                                iconCenter?.minus(root)
                            },
                            onArrived = {
                                if (flight.watermelon) {
                                    state.memorizationWatermelonPulse++
                                } else {
                                    state.memorizationApplePulse++
                                }
                                fruitFlights = fruitFlights.filterNot {
                                    it.id == flight.id
                                }
                            },
                        )
                    }
                }

                if (stage == MemorizationStage.DONE) {
                    Column(
                        Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 18.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF0B7A67), Color(0xFF16A34A))
                                )
                            )
                            .padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(48.dp),
                        )
                        Spacer(Modifier.height(7.dp))
                        Text(
                            "برافو! خلصت كل المرات 🍎🍉",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    finishToSetup(completed = true)
                                    beginSession(startMicNow = false)
                                    requestMicOrBegin()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White,
                                    contentColor = Color(0xFF0B7A67),
                                ),
                            ) {
                                Text("مرة كمان", fontWeight = FontWeight.ExtraBold)
                            }
                            OutlinedButton(
                                onClick = { finishToSetup(completed = true) },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color.White,
                                ),
                            ) {
                                Text("خلاص، رجوع", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }
            }

            if (stage == MemorizationStage.SESSION) {
                // الزوم يمين الشاشة، والمايك والسماعة شمال.
                Row(
                    Modifier.align(Alignment.BottomStart)
                        .padding(start = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Circle3DButton(
                        modifier = Modifier.alpha(
                            if (state.mushafZoom <= 100) 0.45f else 1f
                        ),
                        size = 52.dp,
                        topColor = Color(0xFFE53935),
                        bottomColor = Color(0xFF8E1414),
                        borderColor = Gold.copy(alpha = 0.85f),
                        onClick = {
                            state.updateMushafZoom(state.mushafZoom - 25)
                        },
                    ) {
                        Icon(
                            Icons.Rounded.ZoomOut,
                            contentDescription = "صغّر",
                            tint = Color.White,
                            modifier = Modifier.size(27.dp),
                        )
                    }
                    Circle3DButton(
                        modifier = Modifier.alpha(
                            if (state.mushafZoom >= 250) 0.45f else 1f
                        ),
                        size = 52.dp,
                        topColor = Color(0xFF1E9E4B),
                        bottomColor = Color(0xFF0B5C2A),
                        borderColor = Gold.copy(alpha = 0.85f),
                        onClick = {
                            state.updateMushafZoom(state.mushafZoom + 25)
                        },
                    ) {
                        Icon(
                            Icons.Rounded.ZoomIn,
                            contentDescription = "كبّر",
                            tint = Color.White,
                            modifier = Modifier.size(27.dp),
                        )
                    }
                }

                if (phase == ReadPhase.LISTENING && lowAudio) {
                    Box(
                        Modifier.align(Alignment.BottomEnd)
                            .padding(end = 58.dp, bottom = 56.dp)
                            .size(6.dp).clip(CircleShape)
                            .background(Color(0xFFF59E0B).copy(alpha = 0.55f))
                    )
                }
                Row(
                    Modifier.align(Alignment.BottomEnd)
                        .padding(end = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (selection.mode == MemorizationMode.MEMORIZE) {
                        Circle3DButton(
                            size = 54.dp,
                            topColor = Color(0xFF1E9E4B),
                            bottomColor = Color(0xFF0B5C2A),
                            borderColor = Gold.copy(alpha = 0.85f),
                            onClick = { toggleHint() },
                        ) {
                            Icon(
                                if (playingReciter) Icons.Rounded.Stop
                                else Icons.Rounded.VolumeUp,
                                contentDescription = if (playingReciter) {
                                    "وقف التلميح"
                                } else "اسمع الآية الحالية بس",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                    MicFab(
                        phase = phase,
                        onStop = { stopMic() },
                        onStart = { requestMicOrBegin() },
                    )
                }
            }
        }
    }
}

@Composable
internal fun AdminMemorizationPanel(state: AppState) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var confirmEnabled by remember { mutableStateOf<Boolean?>(null) }
    var deleteUser by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deleteAll by remember { mutableStateOf(false) }
    var adminMessage by remember { mutableStateOf("") }
    var encourageEnabled by remember(state.memorizationConfig) {
        mutableStateOf(state.memorizationConfig.encourageEnabled)
    }
    var encourageMinText by remember(state.memorizationConfig) {
        mutableStateOf(state.memorizationConfig.encourageMinGems.toString())
    }
    var maxDaysText by remember(state.memorizationConfig) {
        mutableStateOf(state.memorizationConfig.maxDurationDays.toString())
    }
    var encourageDirty by remember { mutableStateOf(false) }
    var confirmEncourage by remember { mutableStateOf(false) }
    var encourageBusy by remember { mutableStateOf(false) }
    // تحكم ترتيب الحفظ والمراجعة ومكافآته، مستقل عن ترتيب القراءة.
    var memLbEnabled by remember(state.memorizationLeaderboardConfig) {
        mutableStateOf(state.memorizationLeaderboardConfig.enabled)
    }
    var memLbPercentText by remember(state.memorizationLeaderboardConfig) {
        mutableStateOf(
            state.memorizationLeaderboardConfig.totalPercent.toString(),
        )
    }
    var memLbWinnerText by remember(state.memorizationLeaderboardConfig) {
        mutableStateOf(
            state.memorizationLeaderboardConfig.winnerCount.toString(),
        )
    }
    var memLbSharesText by remember(state.memorizationLeaderboardConfig) {
        mutableStateOf(
            state.memorizationLeaderboardConfig.shares
                .joinToString(", ") { share ->
                    if (share == share.toLong().toDouble()) {
                        share.toLong().toString()
                    } else share.toString()
                },
        )
    }
    var memLbDirty by remember { mutableStateOf(false) }
    var memLbBusy by remember { mutableStateOf(false) }
    val memLbPercent = memLbPercentText.toDoubleOrNull()
    val memLbWinners = memLbWinnerText.toIntOrNull() ?: 0
    val memLbShares = memLbSharesText.split(",", "،", " ")
        .mapNotNull { it.trim().toDoubleOrNull() }
    val memLbValid = memLbPercent != null &&
        memLbPercent in 0.0..100.0 &&
        memLbWinners in 1..LeaderboardRewardConfig.MAX_WINNER_COUNT &&
        memLbShares.size == memLbWinners &&
        memLbShares.all { it >= 0.0 } &&
        kotlin.math.abs(memLbShares.sum() - 100.0) < 0.000001
    val encourageMin = encourageMinText.toLongOrNull() ?: 0L
    val encourageMaxDays = maxDaysText.toIntOrNull() ?: 0
    val encourageValid = encourageMin in
        1..MemorizationConfig.MAX_ENCOURAGE_MIN_GEMS &&
        encourageMaxDays in 1..MemorizationConfig.HARD_MAX_DURATION_DAYS

    fun saveEncouragementConfig() {
        val cfg = state.memorizationConfig.copy(
            encourageEnabled = encourageEnabled,
            encourageMinGems = encourageMin,
            maxDurationDays = encourageMaxDays,
        ).normalized()
        state.saveMemorizationConfig(cfg)
        encourageBusy = true
        scope.launch {
            val saved = runCatching {
                state.applyAdminSettings(
                    Api.adminSaveSettings(cfg.toJson()),
                )
                state.saveMemorizationConfig(cfg)
                state.refreshConfig()
            }.isSuccess
            encourageBusy = false
            encourageDirty = false
            adminMessage = if (saved) {
                "اتحفظ تحكم «شجّع ابنك وبنتك» ووصل للخادم"
            } else {
                "اتحفظ على الجهاز ده بس، ولسه هيوصل للناس مع تحديث الخادم"
            }
        }
    }

    fun saveMemorizationLeaderboardConfig() {
        if (!memLbValid) return
        val cfg = MemorizationLeaderboardConfig(
            enabled = memLbEnabled,
            totalPercent = memLbPercent ?: 0.10,
            winnerCount = memLbWinners,
            shares = memLbShares,
        ).normalized()
        state.saveMemorizationLeaderboardConfig(cfg)
        memLbBusy = true
        scope.launch {
            val saved = runCatching {
                state.applyAdminSettings(
                    Api.adminSaveSettings(cfg.toJson()),
                )
                state.saveMemorizationLeaderboardConfig(cfg)
                state.refreshConfig()
            }.isSuccess
            memLbBusy = false
            memLbDirty = false
            adminMessage = if (saved) {
                "اتحفظ تحكم ترتيب الحفظ والمراجعة ووصل للخادم"
            } else {
                "اتحفظ على الجهاز ده بس، ولسه هيوصل للناس " +
                    "مع تحديث الخادم"
            }
        }
    }

    val logs = state.adminMemorizationLogs
    val groups = remember(logs) {
        logs.groupBy { it.email.ifBlank { it.username }.lowercase() }
            .mapValues { (_, userLogs) ->
                userLogs.sortedByDescending {
                    maxOf(it.endedAtMs, it.startedAtMs)
                }
            }
            .entries.sortedByDescending { entry ->
                entry.value.maxOfOrNull { it.startedAtMs } ?: 0L
            }
    }

    LaunchedEffect(Unit) { state.refreshAdminMemorizationLogs("") }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        GlassCard(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🍎", fontSize = 36.sp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "حفظ ومراجعة",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        if (state.memorizationConfig.enabled) {
                            "الخانة شغالة عند المستخدمين"
                        } else "الخانة متوقفة ومش ظاهرة للمستخدمين",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.memorizationConfig.enabled,
                    onCheckedChange = { confirmEnabled = it },
                )
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🧡", fontSize = 34.sp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "شجّع ابنك وبنتك",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            if (encourageEnabled) {
                                "إرسال مهام جديدة شغال"
                            } else {
                                "إرسال مهام جديدة متوقف، والجارية تفضل شغالة"
                            },
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = encourageEnabled,
                        onCheckedChange = {
                            encourageEnabled = it
                            encourageDirty = true
                        },
                    )
                }
                Spacer(Modifier.height(13.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = encourageMinText,
                        onValueChange = {
                            encourageMinText = it.map { char ->
                                when (char) {
                                    in '٠'..'٩' -> ('0'.code +
                                        char.code - '٠'.code).toChar()
                                    in '۰'..'۹' -> ('0'.code +
                                        char.code - '۰'.code).toChar()
                                    else -> char
                                }
                            }.joinToString("")
                                .filter { char -> char.isDigit() }
                                .take(12)
                            encourageDirty = true
                        },
                        label = { Text("الحد الأدنى للجواهر") },
                        supportingText = {
                            Text("الافتراضي 5,000 جوهرة")
                        },
                        isError = encourageMinText.isNotEmpty() &&
                            encourageMin !in
                            1..MemorizationConfig.MAX_ENCOURAGE_MIN_GEMS,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                        ),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    )
                    OutlinedTextField(
                        value = maxDaysText,
                        onValueChange = {
                            maxDaysText = it.map { char ->
                                when (char) {
                                    in '٠'..'٩' -> ('0'.code +
                                        char.code - '٠'.code).toChar()
                                    in '۰'..'۹' -> ('0'.code +
                                        char.code - '۰'.code).toChar()
                                    else -> char
                                }
                            }.joinToString("")
                                .filter { char -> char.isDigit() }
                                .take(2)
                            encourageDirty = true
                        },
                        label = { Text("الحد الأقصى للمدة بالأيام") },
                        supportingText = {
                            Text(
                                "الافتراضي 30 يوم، وينطبق كمان على " +
                                    "تبرع شخص",
                            )
                        },
                        isError = maxDaysText.isNotEmpty() &&
                            encourageMaxDays !in
                            1..MemorizationConfig.HARD_MAX_DURATION_DAYS,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                        ),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "الحد الأقصى ده مشترك: مهمة «شجّع ابنك وبنتك» " +
                        "وتبرع شخص ما يزيدوش عنه. تغييره ما يغيرش " +
                        "مدة مهام أو تبرعات جارية اتبعتت قبل كده.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (encourageDirty) {
                    Spacer(Modifier.height(7.dp))
                    Text(
                        "فيه تعديلات لسه ما اتحفظتش",
                        color = Color(0xFFC2410C),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { confirmEncourage = true },
                    enabled = !encourageBusy && encourageDirty &&
                        encourageValid,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFF97316),
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        if (encourageBusy) "بيحفظ…" else "احفظ التحكم",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                    )
                }
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🍎", fontSize = 34.sp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "ترتيب الحفظ والمراجعة ومكافآته",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            if (memLbEnabled) {
                                "المكافآت شغالة: يومي وأسبوعي وشهري"
                            } else {
                                "المكافآت متوقفة والترتيب ظاهر من غيرها"
                            },
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = memLbEnabled,
                        onCheckedChange = {
                            memLbEnabled = it
                            memLbDirty = true
                        },
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "كل آية حفظ أو مراجعة = تفاحة. الصندوق نسبة " +
                        "من جواهر قراءة الفترة زي ترتيب القراءة " +
                        "بالضبط، والمكافأة جواهر رصيد بس. " +
                        "الافتراضي 0.10% وأول 3 بنسب 50 و30 و20. " +
                        "النسبة والإجماليات عندك بس، الناس تشوف " +
                        "«مكافأة = الرقم» وجوهرة.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = memLbPercentText,
                        onValueChange = {
                            memLbPercentText = it.filter { char ->
                                char.isDigit() || char == '.'
                            }.take(8)
                            memLbDirty = true
                        },
                        label = { Text("نسبة الصندوق ٪") },
                        supportingText = { Text("الافتراضي 0.10") },
                        isError = memLbPercentText.isNotEmpty() &&
                            (memLbPercent == null ||
                                memLbPercent !in 0.0..100.0),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                        ),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    )
                    OutlinedTextField(
                        value = memLbWinnerText,
                        onValueChange = {
                            memLbWinnerText = it.filter { char ->
                                char.isDigit()
                            }.take(6)
                            memLbDirty = true
                        },
                        label = { Text("عدد الفائزين") },
                        supportingText = { Text("الافتراضي 3") },
                        isError = memLbWinnerText.isNotEmpty() &&
                            memLbWinners !in
                            1..LeaderboardRewardConfig.MAX_WINNER_COUNT,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                        ),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = memLbSharesText,
                    onValueChange = {
                        memLbSharesText = it.take(2000)
                        memLbDirty = true
                    },
                    label = { Text("نسبة كل مركز ٪") },
                    supportingText = {
                        Text(
                            "اكتب نسبة لكل فائز مفصولة بفاصلة، " +
                                "والمجموع لازم يبقى 100. مثال: 50, 30, 20",
                        )
                    },
                    isError = memLbSharesText.isNotEmpty() && !memLbValid,
                    singleLine = false,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                )
                if (memLbDirty && !memLbValid) {
                    Spacer(Modifier.height(7.dp))
                    Text(
                        "راجع الأرقام: نسبة من 0 ل100، وعدد فائزين، " +
                            "ونسبة لكل فائز مجموعها 100 بالضبط",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { saveMemorizationLeaderboardConfig() },
                    enabled = !memLbBusy && memLbDirty && memLbValid,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF16A34A),
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        if (memLbBusy) "بيحفظ…"
                        else "احفظ تحكم ترتيب الحفظ",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                    )
                }
            }
        }

        if (adminMessage.isNotBlank()) {
            Text(
                adminMessage,
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 13.dp, vertical = 10.dp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "لوج الحفظ والمراجعة",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    "ابحث بالبريد أو الاسم. الحفظ برتقالي والمراجعة أخضر، وأحدث حاجة فوق، واللوج بيتحذف لوحده بعد شهر",
                    fontSize = 12.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("البريد أو الاسم") },
                        singleLine = true,
                        shape = RoundedCornerShape(15.dp),
                    )
                    Spacer(Modifier.width(9.dp))
                    Button(
                        onClick = { state.refreshAdminMemorizationLogs(query) },
                        modifier = Modifier.height(56.dp),
                        shape = RoundedCornerShape(15.dp),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                        Spacer(Modifier.width(5.dp))
                        Text("ابحث", fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "اللي ظاهر: ${fmt(logs.size)} جلسة",
                        Modifier.weight(1f),
                        fontWeight = FontWeight.Bold,
                    )
                    if (logs.isNotEmpty()) {
                        TextButton(onClick = { deleteAll = true }) {
                            Icon(Icons.Rounded.Delete, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("احذف الكل", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (groups.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text(
                    "مفيش جلسات حفظ أو مراجعة ظاهرة دلوقتي",
                    Modifier.fillMaxWidth().padding(20.dp),
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Bold,
                )
            }
        } else {
            groups.forEach { (_, userLogs) ->
                val first = userLogs.first()
                val identity = first.email.ifBlank { first.username }
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                first.displayName.ifBlank { identity },
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Text(
                                "$identity • ${fmt(userLogs.size)} جلسة",
                                fontSize = 12.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = {
                                deleteUser = identity to
                                    first.displayName.ifBlank { identity }
                            }
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("احذف سجله", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                val memorizeLogs = userLogs
                    .filter {
                        it.selection.mode == MemorizationMode.MEMORIZE
                    }
                    .sortedByDescending {
                        maxOf(it.endedAtMs, it.startedAtMs)
                    }
                val reviewLogs = userLogs
                    .filter {
                        it.selection.mode == MemorizationMode.REVIEW
                    }
                    .sortedByDescending {
                        maxOf(it.endedAtMs, it.startedAtMs)
                    }
                MemorizationLogSectionHeader(
                    MemorizationMode.MEMORIZE,
                    memorizeLogs.size,
                )
                if (memorizeLogs.size > 100) {
                    Text(
                        "ظاهر أحدث ١٠٠ جلسة حفظ، ابحث بالبريد عشان تضيق النتيجة",
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (memorizeLogs.isEmpty()) {
                    Text(
                        "مفيش جلسات حفظ للمستخدم ده",
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    memorizeLogs.take(100).forEach { log ->
                        MemorizationLogCard(log = log, showUser = false)
                    }
                }
                MemorizationLogSectionHeader(
                    MemorizationMode.REVIEW,
                    reviewLogs.size,
                )
                if (reviewLogs.size > 100) {
                    Text(
                        "ظاهر أحدث ١٠٠ جلسة مراجعة، ابحث بالبريد عشان تضيق النتيجة",
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (reviewLogs.isEmpty()) {
                    Text(
                        "مفيش جلسات مراجعة للمستخدم ده",
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    reviewLogs.take(100).forEach { log ->
                        MemorizationLogCard(log = log, showUser = false)
                    }
                }
            }
        }
    }

    if (confirmEnabled != null) {
        val target = confirmEnabled!!
        AlertDialog(
            onDismissRequest = { confirmEnabled = null },
            title = { Text("أنت متأكد؟", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    if (target) {
                        "خانة حفظ ومراجعة هتظهر للمستخدمين."
                    } else {
                        "حفظ ومراجعة الشخصية هتتوقف عند المستخدمين، " +
                            "لكن مهام «شجّع ابنك وبنتك» الجارية هتفضل " +
                            "شغالة لحد ما تخلص أو مدتها تنتهي."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val cfg = state.memorizationConfig.copy(
                        enabled = target,
                    ).normalized()
                    state.saveMemorizationConfig(cfg)
                    scope.launch {
                        val saved = runCatching {
                            state.applyAdminSettings(
                                Api.adminSaveSettings(cfg.toJson())
                            )
                            state.saveMemorizationConfig(cfg)
                            state.refreshConfig()
                        }.isSuccess
                        adminMessage = if (saved) {
                            "اتحفظ الإعداد ووصل للخادم"
                        } else {
                            "اتحفظ على الجهاز ده بس، ولسه هيوصل للناس مع تحديث الخادم"
                        }
                    }
                    confirmEnabled = null
                }) { Text("نعم", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmEnabled = null }) { Text("لا") }
            },
        )
    }
    if (confirmEncourage) {
        AlertDialog(
            onDismissRequest = { confirmEncourage = false },
            title = { Text("أنت متأكد؟", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    "«شجّع ابنك وبنتك»: " +
                        "${if (encourageEnabled) "شغالة" else "متوقفة"}\n" +
                        "الحد الأدنى: ${fmt(encourageMin)} جوهرة\n" +
                        "الحد الأقصى للمدة: ${fmt(encourageMaxDays)} يوم، " +
                        "وينطبق كمان على تبرع شخص.\n\n" +
                        "المهام والتبرعات الجارية مدتها ما تتغيرش.",
                    lineHeight = 22.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmEncourage = false
                    saveEncouragementConfig()
                }) { Text("نعم، احفظ", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmEncourage = false }) {
                    Text("لا")
                }
            },
        )
    }
    if (deleteUser != null) {
        val (identity, name) = deleteUser!!
        AlertDialog(
            onDismissRequest = { deleteUser = null },
            title = { Text("أنت متأكد؟", fontWeight = FontWeight.ExtraBold) },
            text = { Text("كل سجل الحفظ والمراجعة بتاع $name هيتمسح.") },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteAdminMemorizationLogsForUser(identity)
                    deleteUser = null
                }) { Text("نعم، احذف", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { deleteUser = null }) { Text("لا") }
            },
        )
    }
    if (deleteAll) {
        AlertDialog(
            onDismissRequest = { deleteAll = false },
            title = { Text("أنت متأكد؟", fontWeight = FontWeight.ExtraBold) },
            text = { Text("كل سجلات الحفظ والمراجعة عند كل الناس هتتمسح.") },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteAllAdminMemorizationLogs()
                    deleteAll = false
                }) { Text("نعم، احذف الكل", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { deleteAll = false }) { Text("لا") }
            },
        )
    }
}
