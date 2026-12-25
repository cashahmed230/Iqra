package com.iqra.app.data

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings

/**
 * تكيف ذكي مع قوة الجهاز (أحمد 1.0.61): التطبيق يتعرف تلقائيًا
 * على الرامات والمعالج والمعمارية 32/64 ويختار الأنسب له، فالضعيف
 * ياخد خفيف جدًا والقوي ياخد أحلى كفاءة، والقراءة والجواهر زي
 * ما هما في الكل. الإشارات رسمية: ActivityManager.MemoryInfo
 * وisLowRamDevice وSUPPORTED_ABIS وMedia Performance Class وعدد
 * الأنوية، ومفيش إشارة واحدة تحكم لوحدها.
 */
enum class PerfTier { LOW, MEDIUM, HIGH }

data class DeviceProfile(
  val tier: PerfTier,
  val ramClassGb: Int,
  val cores: Int,
  val is64Bit: Boolean,
  val lowRamDevice: Boolean,
  val mediaPerformanceClass: Int,
  val memoryClassMb: Int,
  /** نواة الأساس: 1 للضعيف والمتوسط وشرائح الرسم الضعيفة ومنها
   *  M31 (سلوك 1.0.60 المُختبَر؛ نواتان علّقتا تجهيز المحرك عليه
   *  في 1.0.61)، و3 للقوي الحقيقي بس مع رجوع تلقائي لواحدة لو
   *  إنشاء المحرك وقع. */
  val tilawaThreads: Int,
  /** خلفيات وشريط ليفل بيتحركوا؟ الضعيف ثابت خالص */
  val decorativeAnimation: Boolean,
  /** سقف رسم الزخرفة: ضعيف الرسم ومنه M31 ‏12، متوسط 15، قوي 30 */
  val decorativeFps: Int,
  /** كثافة زخرفة الخلفية: 1 كاملة، أقل = رسومات أقل */
  val patternDensity: Float,
  /** جسيمات لمس أقل على الضعيف */
  val touchParticles: Int,
  /** كاش صور بالبايت حسب ذاكرة التطبيق */
  val imageCacheBytes: Long,
  /** شريحة رسم ضعيفة معروفة ومنها M31: تخفيف إضافي وقت الجلسة */
  val weakGpuSoc: Boolean = false,
) {
  val isLow: Boolean get() = tier == PerfTier.LOW

  companion object {
    @Volatile private var cached: DeviceProfile? = null
    @Volatile private var decorativeNowCache: Boolean? = null
    @Volatile private var decorativeNowAtMs: Long = 0L

    fun current(context: Context): DeviceProfile =
      cached ?: synchronized(this) {
        cached ?: runCatching { detect(context.applicationContext) }
          .getOrElse {
            // روم غريب رمى في الكشف: وضع آمن خفيف بنواة واحدة
            // بدل ما التجهيز والزخرفة يقعوا (1.0.62)
            DeviceProfile(
              tier = PerfTier.LOW, ramClassGb = 2, cores = 1,
              is64Bit = false, lowRamDevice = true,
              mediaPerformanceClass = 0, memoryClassMb = 128,
              tilawaThreads = 1, decorativeAnimation = false,
              decorativeFps = 0, patternDensity = 0.4f,
              touchParticles = 2,
              imageCacheBytes = 4L * 1024 * 1024,
              weakGpuSoc = true,
            )
          }.also { cached = it }
      }

    /** المستخدم قافل الأنيميشن من النظام؟ نحترمه ونهدي الزخرفة */
    fun animatorScaleOff(context: Context): Boolean = runCatching {
      Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
      ) == 0f
    }.getOrDefault(false)

    fun powerSaveOn(context: Context): Boolean = runCatching {
      (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
        .isPowerSaveMode
    }.getOrDefault(false)

    /** حرارة الجهاز الحالية (API29+)؛ -1 لو مش متاحة. حالة متغيرة
     *  مش جزء من تصنيف العتاد الثابت. */
    fun thermalStatus(context: Context): Int =
      if (Build.VERSION.SDK_INT < 29) -1 else runCatching {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
          .currentThermalStatus
      }.getOrDefault(-1)

    /** الزخرفة تشتغل دلوقتي؟ الضعيف ثابت دائمًا، وأي جهاز يهدى
     *  فورًا مع إيقاف أنيميشن النظام أو توفير البطارية أو حرارة
     *  شديدة. دي حالة لحظية منفصلة عن قوة العتاد ونواة القراءة. */
    fun decorativeAnimationNow(context: Context): Boolean {
      val profile = current(context)
      if (!profile.decorativeAnimation) return false
      // كاش ثانية واحدة: عناصر زخرفة كتير ولمسات بتسأل نفس
      // السؤال، واستعلام الإعدادات ما يتكررش على مسار الإدخال.
      val now = android.os.SystemClock.uptimeMillis()
      decorativeNowCache?.let {
        if (now - decorativeNowAtMs < 1_000L) return it
      }
      val result = if (animatorScaleOff(context) || powerSaveOn(context)) {
        false
      } else {
        val thermal = thermalStatus(context)
        thermal < 0 || thermal < PowerManager.THERMAL_STATUS_SEVERE
      }
      decorativeNowCache = result
      decorativeNowAtMs = now
      return result
    }

    /** نواة المحرك وقت إنشائه: توفير البطارية/الحرارة الشديدة ينزلوا
     *  القوي من 3 لـ1 بس، وإيقاف الأنيميشن ما يمسش القراءة أبدًا.
     *  ما نعيدش إنشاء المحرك في نص جلسة لو الحالة اتغيرت. */
    fun tilawaThreadsNow(context: Context): Int {
      val base = current(context).tilawaThreads
      if (base <= 1) return base
      val thermal = thermalStatus(context)
      return if (powerSaveOn(context) ||
        (thermal >= PowerManager.THERMAL_STATUS_SEVERE)
      ) 1 else base
    }

    private fun detect(context: Context): DeviceProfile {
      val am = context.getSystemService(Context.ACTIVITY_SERVICE)
        as ActivityManager
      val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
      val advertised = if (Build.VERSION.SDK_INT >= 34) {
        runCatching { info.advertisedMem }.getOrDefault(0L)
      } else 0L
      // advertisedMem رقم تسويقي؛ ما يرفعش جهاز رام افتراضية فوق
      // ذاكرته الفعلية بأكتر من هامش حجوزات الكيرنل
      val ramBytes = if (advertised > 0) {
        minOf(advertised, (info.totalMem * 1.15).toLong())
      } else info.totalMem
      val gib = ramBytes / (1024.0 * 1024 * 1024)
      // الرقم التسويقي: الكيرنل بيحجز جزء فالظاهر أقل من المكتوب
      val ramClass = when {
        gib < 2.2 -> 2
        gib < 3.3 -> 3
        gib < 4.7 -> 4
        gib < 6.8 -> 6
        gib < 10.0 -> 8
        else -> 12
      }
      val lowRam = runCatching { am.isLowRamDevice }.getOrDefault(false)
      val is64 = Process.is64Bit() // عملية التطبيق الحالية مش دعم الجهاز بس
      val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
      val mpc = if (Build.VERSION.SDK_INT >= 31) {
        runCatching { Build.VERSION.MEDIA_PERFORMANCE_CLASS }
          .getOrDefault(0)
      } else 0
      val memoryClass = runCatching { am.memoryClass }.getOrDefault(128)

      // شرائح معروفة بمعالج رسم ضعيف قدام شاشات كبيرة (M31 وأخواته):
      // رامها ممكن تبقى 6 أو 8 لكن الرسم والذاكرة بيخنقوها، فتتقف
      // عند المتوسط مهما كانت الرام. القائمة محافظة ومش بتعاقب قوي.
      val soc = listOf(
        Build.HARDWARE, Build.BOARD, Build.DEVICE, Build.MODEL,
        if (Build.VERSION.SDK_INT >= 31) {
          runCatching { Build.SOC_MODEL }.getOrDefault("")
        } else "",
      ).joinToString(" ").lowercase()
      val weakGpuSoc = listOf(
        "exynos961", "universal961", "s5e961", "sm-m315", "sm-m215",
        "mt676", "mt673", "mt658", "sdm450", "sdm632", "sdm636",
        "msm8953", "msm8937", "msm8917", "sdm439", "sdm429",
        "ums512", "t606", "t612", "t616", "t618", "exynos850",
        "exynos7884", "universal7884", "s5e7884",
      ).any { it in soc }

      var level = when {
        ramClass <= 3 -> 0
        ramClass == 4 -> 1
        ramClass == 6 -> 2
        else -> 3
      }
      // Media Performance Class ضمان حد أدنى مش سقف: يرفع بس،
      // وصفر معناه مش معلن مش ضعيف فما يعاقبش حد
      if (mpc >= 33) level = maxOf(level, 3)
      else if (mpc >= 31) level = maxOf(level, 2)
      if (!is64) level -= 1
      if (cores <= 4) level -= 1
      if (weakGpuSoc) level = minOf(level, 1)
      if (lowRam || ramClass <= 2) level = 0

      val tier = when (level.coerceIn(0, 3)) {
        0 -> PerfTier.LOW
        1, 2 -> PerfTier.MEDIUM
        else -> PerfTier.HIGH
      }
      // M31 برام 6/8 وشريحة رسم ضعيفة: متوسط بنواة واحدة وزخرفة
      // 20 بس. نواتان في 1.0.61 علّقتا/كسّرتا تجهيز المحرك عليه
      // رغم إن 1.0.60 بنواة واحدة كانت شغالة، فالضعيف والمتوسط
      // وشرائح الرسم الضعيفة يرجعوا للنواة المُختبَرة، والتخفيف
      // الباقي (زخرفة/كتابة/كاش/محقق مطفي) يفضل زي ما هو.
      // القوي الحقيقي بس هو اللي ياخد 3 نواة، ولو إنشاء المحرك
      // وقع بيها يرجع تلقائيًا لواحدة في TilawaController.
      val threads = when {
        // قوي حقيقي رام 6 وطالع ومعالج مش ضعيف الرسم: 3 نواة
        level >= 2 && !weakGpuSoc && ramClass >= 6 && cores >= 6 -> 3
        else -> 1
      }
      return DeviceProfile(
        tier = tier,
        ramClassGb = ramClass,
        cores = cores,
        is64Bit = is64,
        lowRamDevice = lowRam,
        mediaPerformanceClass = mpc,
        memoryClassMb = memoryClass,
        tilawaThreads = threads,
        decorativeAnimation = tier != PerfTier.LOW,
        decorativeFps = when {
          tier == PerfTier.LOW -> 0
          weakGpuSoc -> 12
          tier == PerfTier.MEDIUM -> 15
          else -> 30
        },
        patternDensity = when (tier) {
          PerfTier.LOW -> 0.4f
          PerfTier.MEDIUM -> 0.55f
          PerfTier.HIGH -> 1f
        },
        touchParticles = when (tier) {
          PerfTier.LOW -> 2
          PerfTier.MEDIUM -> 3
          PerfTier.HIGH -> 7
        },
        imageCacheBytes = (memoryClass.toLong() * 1024 * 1024 / 8)
          .coerceIn(4L * 1024 * 1024, 24L * 1024 * 1024),
        weakGpuSoc = weakGpuSoc,
      )
    }
  }
}
