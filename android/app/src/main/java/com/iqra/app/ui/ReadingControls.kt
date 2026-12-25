package com.iqra.app.ui

import android.Manifest
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.iqra.app.AppState
import com.iqra.app.data.Api
import com.iqra.app.data.ApiException
import com.iqra.app.data.Quran
import com.iqra.app.data.RECITERS
import com.iqra.app.data.fmt
import com.iqra.app.data.reciterName
import com.iqra.app.data.strOf
import com.iqra.app.audio.GateAyah
import com.iqra.app.audio.GateCandidate
import com.iqra.app.audio.GateChecker
import com.iqra.app.audio.GateDecision
import com.iqra.app.audio.GatePosition
import com.iqra.app.audio.GateWord
import com.iqra.app.audio.StrictReadingGate
import com.iqra.app.audio.ExpectedWord
import com.iqra.app.audio.TajweedCollector
import dev.tilawa.TilawaEvent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID

// أزرار ومفتاح تجويد شاشة القراءة (فصل آمن 1.0.72، نفس الشكل)
/** مفتاح ألوان التجويد تحت صفحة المصحف، بألوان المحرك نفسها */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun TajweedLegend() {
    val items = listOf(
        Color(0xFFC2189B) to "مد ٦ لزومًا",
        Color(0xFFEC1C7C) to "مد واجب ٤/٥",
        Color(0xFFF57C00) to "مد ٢/٤/٦",
        Color(0xFFDD9A00) to "مد حركتين",
        Color(0xFF1A9E4B) to "إخفاء وغنة",
        Color(0xFFA8A8A8) to "إدغام/لا يُلفظ",
        Color(0xFF1E9BE0) to "قلقلة",
        AllahRed to "لفظ الجلالة",
    )
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.Center,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        items.forEach { (color, label) ->
            Row(
                Modifier.padding(horizontal = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(4.dp))
                Text(label, fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** زرار دائري ثلاثي الأبعاد فعليًا: قاعدة سفلية ووش يتحرك عند الضغط */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Circle3DButton(
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp,
    topColor: Color,
    bottomColor: Color,
    borderColor: Color,
    scale: Float = 1f,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interaction = remember {
        androidx.compose.foundation.interaction.MutableInteractionSource()
    }
    // 1.0.70: أزرار القراءة ثابتة، بلا حركة ضغط.
    val offsetY = 0.dp
    Box(modifier.size(size + 5.dp).scale(scale)) {
        Box(
            Modifier.size(size).align(Alignment.BottomCenter)
                .clip(CircleShape).background(bottomColor)
        )
        Box(
            Modifier.size(size).align(Alignment.TopCenter)
                .offset(y = offsetY)
                .clip(CircleShape)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(
                            androidx.compose.ui.graphics.lerp(topColor, Color.White, 0.25f),
                            topColor,
                        )
                    )
                )
                .border(1.5.dp, borderColor, CircleShape)
                .then(
                    if (onLongClick != null)
                        Modifier.combinedClickable(
                            interactionSource = interaction, indication = null,
                            onLongClick = onLongClick,
                        ) { onClick() }
                    else Modifier.clickable(
                        interactionSource = interaction, indication = null,
                    ) { onClick() }
                ),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

/** زرار الميكروفون معزول: نبض الاستماع يعيد تركيبه وحده فقط */
@Composable
internal fun MicFab(
    phase: ReadPhase,
    modifier: Modifier = Modifier,
    onStop: () -> Unit,
    onStart: () -> Unit,
) {
    // 1.0.70: زرار المايك ثابت بلا نبض؛ لونه وحالته واضحين.
    val micPulse = 1f
    Circle3DButton(
        modifier = modifier,
        size = 54.dp,
        // زرار الميكروفون أحمر دائمًا في التشغيل والإيقاف (أحمد 1.0.24)
        topColor = Color(0xFFD32F2F),
        bottomColor = Color(0xFF7F1010),
        borderColor = Gold.copy(alpha = 0.9f),
        scale = if (phase == ReadPhase.IDLE) 1f else micPulse,
        onClick = {
            when (phase) {
                ReadPhase.LISTENING -> onStop()
                ReadPhase.IDLE -> onStart()
                // أثناء التجهيز الضغطة توقف (أحمد 1.0.56): كان بلا
                // فعل فالمايك يبان معلّق ومش شغال لو التجهيز طوّل
                ReadPhase.PREPARING -> onStop()
            }
        },
    ) {
        when (phase) {
            ReadPhase.PREPARING -> Icon(
                Icons.Rounded.Mic, contentDescription = "ابدأ القراءة",
                tint = Color.White,
            )
            ReadPhase.LISTENING -> Icon(
                Icons.Rounded.Stop, contentDescription = "إيقاف", tint = Color.White,
            )
            ReadPhase.IDLE -> Icon(
                Icons.Rounded.Mic, contentDescription = "ابدأ القراءة", tint = Color.White,
            )
        }
    }
}
