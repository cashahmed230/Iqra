package com.iqra.app.ui

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.hardware.fingerprint.FingerprintManager
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.app.data.Api
import java.lang.ref.WeakReference
import java.security.MessageDigest
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * وضع قفل الأطفال (أحمد 2026-12-28): كلمة سر التطبيق نفسه
 * 6 أرقام، مش كلمة سر/بصمة الجهاز، عشان القفل يبقى على «إقرأ»
 * بس وما يفتحش التليفون كله. معمول للأطفال عشان ما يخرجوش من
 * التطبيق. التفعيل بيستخدم تثبيت شاشة أندرويد الرسمي
 * (startLockTask) فالخروج للخلفية أو برامج تانية يقف لحد ما
 * كلمة السر تتكتب ويتلغي التثبيت من جوه التطبيق.
 * القفل بيمنع الخروج بس: أزرار التنقل تحت تفضل موجودة والتحكم
 * في البرنامج كله عادي وقت القفل.
 * كلمة السر بتتحفظ كمان في حساب المستخدم عند الخادم عشان لو
 * نسيها يتواصل مع أحمد واتساب من تليفون تاني ببريده والID
 * بتاعه، وأحمد يقولهاله من تفاصيله في الأدمن.
 * فك القفل بالبصمة أو الوجه اختياري للمستخدم (أحمد 2026-12-28)
 * وبيتفعّل بس بعد تعيين كلمة السر، وكلمة السر 6 أرقام هي
 * الأساس وتفضل موجودة دايمًا: البصمة/الوجه طريق إضافي للفك
 * مش بديل عنها، ولو مش متاحة أو نسي كلمة السر يظهر تواصل مع
 * الدعم واتساب وبريده والID وأحمد يحلها من الأدمن. بنستخدم
 * BiometricPrompt الرسمي من أندرويد نفسه (من أندرويد 9 وطالع)
 * من غير مكتبة خارجية، والقفل والتنقل وstartLockTask زي ما هم.
 */
object ChildLock {
  /** رقم واتساب أحمد المباشر لاسترجاع كلمة سر القفل */
  const val SUPPORT_WHATSAPP = "01xxxxxxxxx"

  var iconEnabled by mutableStateOf(true)
    private set
  var locked by mutableStateOf(false)
    private set
  var hasPin by mutableStateOf(false)
    private set
  /** المستخدم اختار يفك القفل بالبصمة أو الوجه كمان (اختياري) */
  var biometricEnabled by mutableStateOf(false)
    private set
  /** الأدمن عطّل القفل للشخص ده: الأيقونة تختفي والقفل يتفك */
  var remoteDisabled by mutableStateOf(false)
    private set
  private var loaded = false
  private var activityRef: WeakReference<Activity>? = null

  fun registerActivity(activity: Activity) {
    activityRef = WeakReference(activity)
  }

  private fun activity(ctx: Context): Activity? =
    (ctx as? Activity) ?: activityRef?.get()

  private fun prefs(ctx: Context) =
    ctx.getSharedPreferences("child_lock", Context.MODE_PRIVATE)

  fun load(ctx: Context) {
    if (loaded) return
    loaded = true
    val p = prefs(ctx)
    iconEnabled = p.getBoolean("icon_enabled", true)
    hasPin = !p.getString("pin_hash", null).isNullOrBlank()
    // البصمة/الوجه اختيار إضافي بس، ومش بيشتغل من غير كلمة سر
    biometricEnabled = hasPin && p.getBoolean("biometric_enabled", false)
    locked = p.getBoolean("locked", false)
    remoteDisabled = p.getBoolean("remote_disabled", false)
    syncPending(ctx)
  }

  private fun hash(pin: String): String =
    MessageDigest.getInstance("SHA-256")
      .digest("iqra-child-lock:$pin".toByteArray(Charsets.UTF_8))
      .joinToString("") { "%02x".format(it) }

  fun setPin(ctx: Context, pin: String) {
    prefs(ctx).edit()
      .putString("pin_hash", hash(pin))
      // نسخة مستنية المزامنة مع الحساب عشان الأدمن يقدر يقولها
      // لصاحبها لو نسيها؛ بتتمسح أول ما الخادم يستلمها.
      .putString("pin_pending_sync", pin)
      .apply()
    hasPin = true
    syncPending(ctx)
  }

  /** كلمة سر صحيحة اتكتبت: زامنها مع الحساب لو لسه ما وصلتش */
  fun queuePinSync(ctx: Context, pin: String) {
    if (prefs(ctx).getString("pin_pending_sync", null) != pin) {
      prefs(ctx).edit().putString("pin_pending_sync", pin).apply()
    }
    syncPending(ctx)
  }

  fun syncPending(ctx: Context) {
    val pin = prefs(ctx).getString("pin_pending_sync", null)
      ?.takeIf { it.length == 6 && it.all { c -> c.isDigit() } }
      ?: return
    val appCtx = ctx.applicationContext
    CoroutineScope(Dispatchers.IO).launch {
      runCatching {
        Api.saveChildLockPin(pin,
          prefs(appCtx).getInt("applied_pin_version", 0))
      }.onSuccess {
        val p = prefs(appCtx)
        if (p.getString("pin_pending_sync", null) == pin) {
          p.edit().remove("pin_pending_sync").apply()
        }
      }
    }
  }

  fun verify(ctx: Context, pin: String): Boolean =
    prefs(ctx).getString("pin_hash", null) == hash(pin)

  fun setIconEnabled(ctx: Context, enabled: Boolean) {
    prefs(ctx).edit().putBoolean("icon_enabled", enabled).apply()
    iconEnabled = enabled
  }

  /** حالة البصمة/الوجه على الجهاز ده */
  enum class BiometricStatus {
    /** فيه بصمة أو وجه متسجلة وجاهزة للفك */
    AVAILABLE,
    /** الجهاز ما فيهوش بصمة ولا وجه أصلًا */
    NO_HARDWARE,
    /** فيه الإمكانية بس لسه ما تسجلتش بصمة ولا وجه على التليفون */
    NONE_ENROLLED,
    /** مش متاحة دلوقتي: أندرويد قديم أو عطل مؤقت */
    UNAVAILABLE,
  }

  fun biometricStatus(ctx: Context): BiometricStatus {
    // BiometricPrompt الرسمي من أندرويد 9 (API 28) وطالع بس؛
    // الأقدم من كده فك القفل بكلمة السر والدعم زي ما هو
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P)
      return BiometricStatus.UNAVAILABLE
    return runCatching {
      when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
          // BIOMETRIC_WEAK عشان يشمل البصمة والوجه مع بعض؛
          // القوي بس كان ممكن يستبعد فتح الوجه في تليفونات كتير
          val manager = ctx.getSystemService(BiometricManager::class.java)
            ?: return BiometricStatus.UNAVAILABLE
          when (manager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_WEAK)) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricStatus.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE ->
              BiometricStatus.NO_HARDWARE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ->
              BiometricStatus.NONE_ENROLLED
            else -> BiometricStatus.UNAVAILABLE
          }
        }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
          val manager = ctx.getSystemService(BiometricManager::class.java)
            ?: return BiometricStatus.UNAVAILABLE
          when (manager.canAuthenticate()) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricStatus.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE ->
              BiometricStatus.NO_HARDWARE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ->
              BiometricStatus.NONE_ENROLLED
            else -> BiometricStatus.UNAVAILABLE
          }
        }
        else -> {
          // أندرويد 9: مفيش BiometricManager، فبنفحص الإمكانية
          // والبصمة المتسجلة بنفسنا، والوجه من خاصية الجهاز
          val pm = ctx.packageManager
          val hasFingerprint = pm.hasSystemFeature(
            PackageManager.FEATURE_FINGERPRINT)
          val hasFace = pm.hasSystemFeature("android.hardware.biometrics.face")
          if (!hasFingerprint && !hasFace) return BiometricStatus.NO_HARDWARE
          val enrolled = if (hasFingerprint)
            ctx.getSystemService(FingerprintManager::class.java)
              ?.hasEnrolledFingerprints() == true
          else false
          // الوجه ما نقدرش نعرف تسجيله في أندرويد 9، فلو الجهاز
          // فيه وجه بنسيب المحاولة تحسم: النافذة الرسمية هتقول
          // لو مفيش وجه متسجل، وكلمة السر موجودة على طول
          if (enrolled || hasFace) BiometricStatus.AVAILABLE
          else BiometricStatus.NONE_ENROLLED
        }
      }
    }.getOrDefault(BiometricStatus.UNAVAILABLE)
  }

  /**
   * تفعيل/إلغاء فك القفل بالبصمة أو الوجه باختيار المستخدم.
   * التفعيل ما بيحصلش إلا وكلمة السر متعيّنة، وبعد نجاح بصمة/
   * وجه فعلية مرة (من شاشة الاختيارات) عشان نتأكد إنها شغالة
   * وبتاعة صاحب التليفون. الإلغاء حر في أي وقت لأن كلمة السر
   * هي الأساس وبتفضل موجودة.
   */
  fun setBiometricEnabled(ctx: Context, enabled: Boolean) {
    if (enabled && !hasPin) return
    prefs(ctx).edit().putBoolean("biometric_enabled", enabled).apply()
    biometricEnabled = enabled
  }

  /**
   * عرض نافذة البصمة/الوجه الرسمية. النجاح بس هو اللي يفك أو
   * يفعّل؛ الإلغاء أو زرار «كلمة السر» يرجع لكتابة كلمة السر
   * من غير ما القفل يتفك، وأي خطأ تاني يرجع برسالة عربي واضحة
   * وكلمة السر وتواصل الدعم ظاهرين تحتها على طول.
   * بيرجع false لو النافذة ما اتعرضتش أصلًا.
   */
  fun authenticateBiometric(
    ctx: Context,
    title: String,
    subtitle: String,
    onSuccess: () -> Unit,
    onCancel: () -> Unit,
    onError: (String) -> Unit,
  ): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
    val act = activity(ctx) ?: return false
    if (act.isFinishing || act.isDestroyed) return false
    if (biometricStatus(ctx) != BiometricStatus.AVAILABLE) return false
    return runCatching {
      showBiometricPrompt(act, title, subtitle, onSuccess, onCancel, onError)
      true
    }.getOrDefault(false)
  }

  // بتتنادى بس من authenticateBiometric بعد التأكد إن
  // أندرويد 9 أو أحدث، فكلاسات BiometricPrompt موجودة
  private fun showBiometricPrompt(
    act: Activity,
    title: String,
    subtitle: String,
    onSuccess: () -> Unit,
    onCancel: () -> Unit,
    onError: (String) -> Unit,
  ) {
    val executor = ContextCompat.getMainExecutor(act)
    val prompt = BiometricPrompt.Builder(act)
      .setTitle(title)
      .setSubtitle(subtitle)
      // زرار الرجوع لكلمة السر 6 أرقام، وهي الأساس دايمًا؛
      // ما بنسمحش بكلمة سر التليفون نفسه عشان القفل يفضل
      // على «إقرأ» بس زي ما هو
      .setNegativeButton("كلمة السر", executor) { _, _ -> onCancel() }
      .apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
          setConfirmationRequired(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
          setAllowedAuthenticators(
            BiometricManager.Authenticators.BIOMETRIC_WEAK)
      }
      .build()
    prompt.authenticate(CancellationSignal(), executor,
      object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(
          result: BiometricPrompt.AuthenticationResult?,
        ) = onSuccess()

        override fun onAuthenticationError(errorCode: Int,
          errString: CharSequence?) {
          when (errorCode) {
            BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
            BiometricPrompt.BIOMETRIC_ERROR_CANCELED -> onCancel()
            BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT,
            BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT ->
              onError("البصمة/الوجه اتقفلت مؤقتًا من كتر المحاولات، " +
                "اكتب كلمة السر 6 أرقام")
            BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS,
            BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT ->
              onError("مفيش بصمة أو وجه متسجلة على التليفون ده، " +
                "اكتب كلمة السر 6 أرقام")
            else -> onError("البصمة/الوجه ما اشتغلتش دلوقتي، " +
              "اكتب كلمة السر 6 أرقام")
          }
        }
        // المحاولة الغلط الواحدة النافذة الرسمية بتتعامل معاها
        // بنفسها وبتفضل مفتوحة، فما بنعملش حاجة هنا
      })
  }

  fun lock(ctx: Context) {
    if (remoteDisabled) return
    prefs(ctx).edit().putBoolean("locked", true).apply()
    locked = true
    runCatching { activity(ctx)?.startLockTask() }
    reportState(ctx)
  }

  fun unlock(ctx: Context) {
    prefs(ctx).edit().putBoolean("locked", false).apply()
    locked = false
    runCatching { activity(ctx)?.stopLockTask() }
    reportState(ctx)
  }

  /** تبليغ الخادم بحالة القفل الفعلية عشان الأدمن يشوفها في لوحته */
  fun reportState(ctx: Context) {
    val appCtx = ctx.applicationContext
    val p = prefs(appCtx)
    val lockedNow = locked
    val hasPinNow = hasPin
    val disabledNow = remoteDisabled
    val pinVersion = p.getInt("applied_pin_version", 0)
    val remoteVersion = p.getInt("applied_remote_version", 0)
    CoroutineScope(Dispatchers.IO).launch {
      runCatching {
        Api.reportChildLockState(lockedNow, hasPinNow, disabledNow,
          pinVersion, remoteVersion)
      }
    }
  }

  /**
   * تطبيق حالة القفل الجاية من الخادم مع الاستطلاع: تغيير كلمة
   * السر من الأدمن، قفل/فتح التطبيق على المستخدم من عند الأدمن،
   * تعطيل القفل لشخص محدد، أو شيله خالص (كلمة سر فاضية).
   * النسخ بتضمن كل أمر يتنفذ مرة واحدة بس.
   */
  fun applyRemote(ctx: Context, json: JSONObject) {
    load(ctx)
    val p = prefs(ctx)
    var changed = false

    val pinVersion = json.optInt("pin_version", 0)
    if (pinVersion > p.getInt("applied_pin_version", 0)) {
      val pin = json.optString("pin")
      if (pin.length == 6 && pin.all { it.isDigit() }) {
        p.edit().putString("pin_hash", hash(pin))
          .remove("pin_pending_sync")
          .putInt("applied_pin_version", pinVersion).apply()
        hasPin = true
      } else {
        // الأدمن شال القفل خالص: كلمة السر تتمسح من الجهاز،
        // ومعاها اختيار البصمة/الوجه لأنه ما بيشتغلش من غيرها
        p.edit().remove("pin_hash").remove("pin_pending_sync")
          .remove("biometric_enabled")
          .putInt("applied_pin_version", pinVersion).apply()
        hasPin = false
        biometricEnabled = false
      }
      changed = true
    }

    val disabled = json.optBoolean("disabled", false)
    if (disabled != remoteDisabled) {
      remoteDisabled = disabled
      p.edit().putBoolean("remote_disabled", disabled).apply()
      changed = true
    }

    val remoteVersion = json.optInt("remote_version", 0)
    if (remoteVersion > p.getInt("applied_remote_version", 0)) {
      p.edit().putInt("applied_remote_version", remoteVersion).apply()
      val remoteLocked = if (json.has("remote_locked") &&
        !json.isNull("remote_locked"))
        json.optBoolean("remote_locked") else null
      when {
        disabled -> if (locked) unlock(ctx)
        remoteLocked == true -> if (!locked) lock(ctx)
        remoteLocked == false -> if (locked) unlock(ctx)
      }
      changed = true
    } else if (disabled && locked) {
      unlock(ctx)
      changed = true
    }

    if (changed) reportState(ctx)
  }
}

enum class ChildLockMode { SET_AND_LOCK, SET_ONLY, UNLOCK, CHANGE }

/** شرح قفل الأطفال بتنسيق حلو وواضح (أحمد 2026-12-28) */
@Composable
private fun ChildLockExplanation() {
  Box(
    Modifier.fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .background(Color(0xFF0A7A44).copy(alpha = 0.10f))
      .border(1.dp, Color(0xFF0A7A44).copy(alpha = 0.45f),
        RoundedCornerShape(16.dp))
      .padding(horizontal = 14.dp, vertical = 12.dp),
  ) {
    Column {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
          Modifier.size(38.dp).clip(CircleShape)
            .background(Color(0xFF0A7A44)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(Icons.Rounded.Lock, contentDescription = null,
            tint = Color.White, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column {
          Text("قفل الأطفال", fontWeight = FontWeight.ExtraBold,
            fontSize = 17.sp)
          Text("عشان طفلك يفضل جوه «إقرأ» وما يخرجش منه",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      Spacer(Modifier.height(10.dp))
      Text("• القفل بيمنع الخروج من البرنامج والخلفية والستارة بس.",
        fontSize = 13.5.sp)
      Text("• أزرار التنقل تحت تفضل موجودة، والتحكم في البرنامج كله عادي.",
        fontSize = 13.5.sp)
      Text("• فك القفل بكلمة سر 6 أرقام من اختيارك، وهي الأساس دايمًا.",
        fontSize = 13.5.sp)
      Text("• وتقدر تفعّل فك القفل بالبصمة أو الوجه كمان لو حابب، من الاختيارات تحت.",
        fontSize = 13.5.sp)
      Text("• اختار براحتك: عيّن كلمة السر الأول، أو فعّل القفل على طول.",
        fontSize = 13.5.sp)
    }
  }
}

/**
 * اختيار فك القفل بالبصمة أو الوجه (أحمد 2026-12-28): اختياري
 * للمستخدم، وما يتفعّلش إلا بعد تعيين كلمة السر وبعد نجاح
 * بصمة/وجه فعلية مرة، وكلمة السر 6 أرقام هي الأساس وتفضل
 * موجودة دايمًا. لو مفيش بصمة/وجه على الجهاز يظهر تواصل مع
 * الدعم واتساب وبريد المستخدم والID بتاعه على طول.
 */
@Composable
fun ChildLockBiometricToggle(email: String = "", userId: Long = 0) {
  val context = LocalContext.current
  var message by remember { mutableStateOf("") }
  val status = remember { ChildLock.biometricStatus(context) }
  val canEnable = ChildLock.hasPin &&
    status == ChildLock.BiometricStatus.AVAILABLE
  Spacer(Modifier.height(14.dp))
  Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Rounded.Fingerprint, contentDescription = null,
      tint = Color(0xFF0A7A44), modifier = Modifier.size(26.dp))
    Spacer(Modifier.width(10.dp))
    Column(Modifier.weight(1f)) {
      Text("فك القفل بالبصمة أو الوجه", fontWeight = FontWeight.Bold,
        fontSize = 14.5.sp)
      Text(
        when {
          !ChildLock.hasPin ->
            "عيّن كلمة السر 6 أرقام الأول، وبعدها تقدر تفعّل البصمة/الوجه. كلمة السر هي الأساس وتفضل موجودة دايمًا."
          status == ChildLock.BiometricStatus.NO_HARDWARE ->
            "التليفون ده ما فيهوش بصمة ولا وجه، ففك القفل بكلمة السر 6 أرقام."
          status == ChildLock.BiometricStatus.NONE_ENROLLED ->
            "لسه ما سجلتش بصمة ولا وجه على التليفون. سجلها من إعدادات التليفون الأول وبعدين فعّل الاختيار هنا، ولحد ما تعمل كده فك القفل بكلمة السر."
          status == ChildLock.BiometricStatus.UNAVAILABLE ->
            "البصمة/الوجه مش متاحة على التليفون ده دلوقتي، ففك القفل بكلمة السر 6 أرقام."
          ChildLock.biometricEnabled ->
            "مفعّل: تقدر تفك القفل ببصمتك أو وجهك، أو بكلمة السر 6 أرقام في أي وقت."
          else ->
            "اختياري: فعّله لو عايز تفك القفل ببصمتك أو وجهك كمان، وكلمة السر هتفضل موجودة."
        },
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Spacer(Modifier.width(8.dp))
    Switch(
      checked = ChildLock.biometricEnabled,
      // الإلغاء متاح دايمًا، والتفعيل بس لما كلمة السر متعيّنة
      // وفيه بصمة/وجه جاهزة على الجهاز
      enabled = ChildLock.biometricEnabled || canEnable,
      onCheckedChange = { want ->
        if (!want) {
          ChildLock.setBiometricEnabled(context, false)
          message = ""
        } else {
          val started = ChildLock.authenticateBiometric(
            context,
            title = "تفعيل فك القفل بالبصمة أو الوجه",
            subtitle = "أكد ببصمتك أو وجهك عشان الاختيار يتفعّل، وكلمة السر هتفضل موجودة",
            onSuccess = {
              ChildLock.setBiometricEnabled(context, true)
              message = ""
            },
            onCancel = { message = "" },
            onError = { message = it },
          )
          if (!started)
            message = "البصمة/الوجه مش متاحة دلوقتي، فك القفل بكلمة السر 6 أرقام"
        }
      },
    )
  }
  if (message.isNotBlank()) {
    Spacer(Modifier.height(8.dp))
    Text(message, color = Color(0xFFD32F2F), fontSize = 13.sp,
      fontWeight = FontWeight.Bold)
  }
  if (status != ChildLock.BiometricStatus.AVAILABLE) {
    ChildLockForgotBox(email, userId)
  }
}

/**
 * اختيارات القفل براحته (أحمد 2026-12-28): تعيين كلمة سر أو
 * تفعيل، مع شرح إنه للأطفال عشان ما يخرجوش من التطبيق.
 */
@Composable
fun ChildLockOptionsDialog(
  email: String = "",
  userId: Long = 0,
  onDismiss: () -> Unit,
  onActivate: () -> Unit,
  onSetPassword: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("قفل الأطفال", fontWeight = FontWeight.Bold) },
    text = {
      Column(Modifier.verticalScroll(rememberScrollState())) {
        ChildLockExplanation()
        Spacer(Modifier.height(12.dp))
        Text(
          when {
            ChildLock.locked -> "القفل مفعّل دلوقتي."
            ChildLock.hasPin -> "كلمة السر متعيّنة، والقفل مش مفعّل."
            else -> "لسه ما فيش كلمة سر، والقفل مش مفعّل."
          },
          fontSize = 13.5.sp, fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        Button(
          onClick = onActivate,
          modifier = Modifier.fillMaxWidth().height(50.dp),
          shape = RoundedCornerShape(14.dp),
        ) { Text("تفعيل القفل", fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
          onClick = onSetPassword,
          modifier = Modifier.fillMaxWidth().height(50.dp),
          shape = RoundedCornerShape(14.dp),
        ) {
          Text(
            if (ChildLock.hasPin) "تغيير كلمة السر" else "تعيين كلمة السر",
            fontWeight = FontWeight.Bold,
          )
        }
        ChildLockBiometricToggle(email, userId)
      }
    },
    confirmButton = {},
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("إلغاء") }
    },
  )
}

/**
 * تأكيد نعم/لا قبل تفعيل القفل (أحمد 2026-12-28) عشان الضغطة
 * بالغلط ما تفعّلش القفل. بيظهر قبل التفعيل دايمًا، سواء
 * كلمة السر متعيّنة قبل كده أو لسه هتتعيّن.
 */
@Composable
fun ChildLockConfirmDialog(
  onDismiss: () -> Unit,
  onConfirm: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("تفعيل القفل؟", fontWeight = FontWeight.Bold) },
    text = {
      Text(
        "القفل هيمنع الخروج من البرنامج والخلفية والستارة بس، " +
          "وأزرار التنقل تحت هتفضل موجودة وتتحكم في البرنامج كله عادي. " +
          if (ChildLock.biometricEnabled)
            "فك القفل بالبصمة أو الوجه، أو بكلمة السر 6 أرقام."
          else "فك القفل بكلمة السر 6 أرقام.",
        fontSize = 14.sp,
      )
    },
    confirmButton = {
      TextButton(onClick = onConfirm) {
        Text("نعم", fontWeight = FontWeight.Bold)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("لا") }
    },
  )
}

/**
 * لو نسي كلمة السر: يتواصل مع الدعم واتساب من تليفون تاني
 * ببريده والID بتاعه، والدعم يقوله كلمة السر. للمستخدم يظهر
 * «تواصل مع الدعم» بس، من غير اسم شخص ولا كلمة أدمن.
 */
@Composable
private fun ChildLockForgotBox(email: String, userId: Long) {
  Spacer(Modifier.height(14.dp))
  Box(
    Modifier.fillMaxWidth()
      .clip(RoundedCornerShape(14.dp))
      .background(Color(0xFFF59E0B).copy(alpha = 0.12f))
      .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.55f),
        RoundedCornerShape(14.dp))
      .padding(horizontal = 12.dp, vertical = 10.dp),
  ) {
    Column {
      Text("نسيت كلمة السر؟", fontWeight = FontWeight.ExtraBold,
        fontSize = 14.5.sp)
      Spacer(Modifier.height(4.dp))
      Text(
        "تواصل مع الدعم واتساب من تليفون تاني على الرقم ده، " +
          "وقولهم بريدك والID بتاعك، وهيقولولك كلمة السر:",
        fontSize = 13.sp,
      )
      Spacer(Modifier.height(8.dp))
      Text("تواصل مع الدعم: ${ChildLock.SUPPORT_WHATSAPP}",
        fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
      if (email.isNotBlank()) {
        Text("بريدك: $email", fontWeight = FontWeight.Bold,
          fontSize = 13.5.sp)
      }
      if (userId > 0) {
        Text("الID بتاعك: $userId", fontWeight = FontWeight.Bold,
          fontSize = 13.5.sp)
      }
    }
  }
}

@Composable
fun ChildLockDialog(
  mode: ChildLockMode,
  context: Context,
  email: String = "",
  userId: Long = 0,
  onDismiss: () -> Unit,
  onDone: () -> Unit,
) {
  var current by remember { mutableStateOf("") }
  var pin by remember { mutableStateOf("") }
  var confirm by remember { mutableStateOf("") }
  var error by remember { mutableStateOf("") }
  fun digits(s: String) = s.filter { it.isDigit() }.take(6)
  // البصمة/الوجه طريق إضافي اختياري للفك، وكلمة السر تحتها
  // موجودة على طول وتواصل الدعم ظاهر لو نسيها أو مش متاحة
  val biometricStatus = remember { ChildLock.biometricStatus(context) }
  val canBiometric = mode == ChildLockMode.UNLOCK &&
    ChildLock.biometricEnabled &&
    biometricStatus == ChildLock.BiometricStatus.AVAILABLE
  fun unlockWithBiometric() {
    val started = ChildLock.authenticateBiometric(
      context,
      title = "فك قفل الأطفال",
      subtitle = "استخدم بصمتك أو وجهك، أو اكتب كلمة السر 6 أرقام",
      onSuccess = { ChildLock.unlock(context); onDone() },
      onCancel = {},
      onError = { error = it },
    )
    if (!started)
      error = "البصمة/الوجه مش متاحة دلوقتي، اكتب كلمة السر 6 أرقام"
  }
  // النافذة الرسمية بتطلع مرة واحدة أول ما شاشة الفك تفتح لو
  // المستخدم مفعّل الاختيار، والإلغاء يرجع لكلمة السر على طول
  LaunchedEffect(Unit) { if (canBiometric) unlockWithBiometric() }
  val title = when (mode) {
    ChildLockMode.SET_AND_LOCK -> "عيّن كلمة سر القفل"
    ChildLockMode.SET_ONLY -> "تعيين كلمة السر"
    ChildLockMode.UNLOCK -> "اكتب كلمة سر القفل"
    ChildLockMode.CHANGE -> "غيّر كلمة سر القفل"
  }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title, fontWeight = FontWeight.Bold) },
    text = {
      Column(Modifier.verticalScroll(rememberScrollState())) {
        if (mode == ChildLockMode.SET_ONLY ||
          mode == ChildLockMode.SET_AND_LOCK) {
          ChildLockExplanation()
          Spacer(Modifier.height(12.dp))
        }
        Text(
          when (mode) {
            ChildLockMode.SET_AND_LOCK ->
              "كلمة سر 6 أرقام ثابتة، اكتبها مرتين للتأكيد، وبعدها القفل هيتفعّل على طول."
            ChildLockMode.SET_ONLY ->
              "كلمة سر 6 أرقام ثابتة، اكتبها مرتين للتأكيد. القفل مش هيتفعّل دلوقتي، تفعّله براحتك بعدين."
            ChildLockMode.UNLOCK ->
              if (canBiometric)
                "فك القفل ببصمتك أو وجهك، أو اكتب كلمة السر عشان القفل يتفك وتقدر تخرج."
              else "اكتب كلمة السر عشان القفل يتفك وتقدر تخرج."
            ChildLockMode.CHANGE ->
              "اكتب كلمة السر الحالية وبعدها الجديدة مرتين للتأكيد."
          },
          fontSize = 14.sp,
        )
        Spacer(Modifier.height(12.dp))
        if (canBiometric) {
          Button(
            onClick = { unlockWithBiometric() },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
          ) {
            Icon(Icons.Rounded.Fingerprint, contentDescription = null,
              modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
            Text("فك القفل بالبصمة أو الوجه", fontWeight = FontWeight.Bold)
          }
          Spacer(Modifier.height(12.dp))
        } else if (mode == ChildLockMode.UNLOCK &&
          ChildLock.biometricEnabled) {
          // مفعّل الاختيار بس البصمة/الوجه مش متاحة دلوقتي على
          // الجهاز: كلمة السر هي الطريق، وتواصل الدعم تحت ظاهر
          Text(
            "البصمة/الوجه مش متاحة على التليفون ده دلوقتي، اكتب كلمة السر 6 أرقام.",
            fontSize = 13.5.sp, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(Modifier.height(12.dp))
        }
        if (mode == ChildLockMode.CHANGE || mode == ChildLockMode.UNLOCK) {
          OutlinedTextField(
            value = current, onValueChange = { current = digits(it) },
            label = {
              Text(if (mode == ChildLockMode.UNLOCK) "كلمة السر"
                else "كلمة السر الحالية")
            },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
          )
          Spacer(Modifier.height(10.dp))
        }
        if (mode != ChildLockMode.UNLOCK) {
          OutlinedTextField(
            value = pin, onValueChange = { pin = digits(it) },
            label = { Text("كلمة السر الجديدة 6 أرقام") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
          )
          Spacer(Modifier.height(10.dp))
          OutlinedTextField(
            value = confirm, onValueChange = { confirm = digits(it) },
            label = { Text("اكتبها تاني للتأكيد") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
          )
        }
        if (error.isNotBlank()) {
          Spacer(Modifier.height(8.dp))
          Text(error, color = Color(0xFFD32F2F), fontSize = 13.sp,
            fontWeight = FontWeight.Bold)
        }
        if (mode == ChildLockMode.UNLOCK || mode == ChildLockMode.CHANGE) {
          ChildLockForgotBox(email, userId)
        }
      }
    },
    confirmButton = {
      TextButton(onClick = {
        error = when (mode) {
          ChildLockMode.UNLOCK ->
            if (ChildLock.verify(context, current)) "" else "كلمة السر غلط"
          ChildLockMode.SET_AND_LOCK, ChildLockMode.SET_ONLY -> when {
            pin.length != 6 -> "كلمة السر لازم 6 أرقام"
            pin != confirm -> "كلمتين السر مش زي بعض"
            else -> ""
          }
          ChildLockMode.CHANGE -> when {
            !ChildLock.verify(context, current) -> "كلمة السر الحالية غلط"
            pin.length != 6 -> "كلمة السر الجديدة لازم 6 أرقام"
            pin != confirm -> "كلمتين السر مش زي بعض"
            else -> ""
          }
        }
        if (error.isBlank()) {
          when (mode) {
            ChildLockMode.UNLOCK -> {
              // مزامنة كلمة السر الصحيحة مع الحساب عشان الأدمن
              // يقدر يقولها لصاحبها لو نسيها بعد كده
              ChildLock.queuePinSync(context, current)
              ChildLock.unlock(context)
            }
            ChildLockMode.SET_AND_LOCK -> {
              ChildLock.setPin(context, pin); ChildLock.lock(context)
            }
            ChildLockMode.SET_ONLY, ChildLockMode.CHANGE ->
              ChildLock.setPin(context, pin)
          }
          onDone()
        }
      }) { Text("تمام", fontWeight = FontWeight.Bold) }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("إلغاء") }
    },
  )
}
