package com.iqra.app

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import java.io.File
import android.os.Process
import java.security.MessageDigest

/**
 * حماية سلامة النسخة (أحمد 1.0.37): توقيع أصلي واحد بالظبط،
 * وكشف ديبجر وحقن شائع (Frida/Xposed/Substrate) بقدر الإمكان.
 * حد صريح: فحص محلي دفاعي، جهاز مروّت ممكن يتجاوزه،
 * ومفيش حماية مطلقة؛ الخادم طبقة تانية بيرفض بصمة مش أصلية.
 */
object Integrity {
  // حط بصمة شهادة توقيعك هنا (SHA-256) بعد ما تعمل مفتاحك.
  // فاضية = نسخة مفتوحة المصدر بتتبني وتشتغل على طول من غير قفل توقيع.
  const val ORIGINAL_CERT_SHA256 = ""

  @Volatile private var certDigest: String? = null
  @Volatile private var verdict: Boolean? = null

  fun init(context: Context) {
    certDigest = computeCertDigest(context.applicationContext)
    verdict = check(context.applicationContext)
  }

  /** بصمة شهادة التوقيع الفعلية، بتتبعت للخادم مع كل طلب. */
  fun certSha256(): String = certDigest.orEmpty()

  fun isOriginal(context: Context): Boolean {
    verdict?.let { return it }
    init(context)
    return verdict == true
  }

  private fun computeCertDigest(context: Context): String? = runCatching {
    val certs = signingCerts(context) ?: return null
    if (certs.size != 1) return null
    MessageDigest.getInstance("SHA-256").digest(certs[0])
      .joinToString("") { "%02x".format(it) }
  }.getOrNull()

  private fun signingCerts(context: Context): List<ByteArray>? {
    val info = if (Build.VERSION.SDK_INT >= 28) {
      context.packageManager.getPackageInfo(
        context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    } else {
      @Suppress("DEPRECATION")
      context.packageManager.getPackageInfo(
        context.packageName, PackageManager.GET_SIGNATURES)
    }
    val sigs = if (Build.VERSION.SDK_INT >= 28) {
      // apkContentsSigners: اللي وقّع محتوى الـAPK فعلًا، مش تاريخ تدوير
      info.signingInfo?.apkContentsSigners
    } else {
      @Suppress("DEPRECATION") info.signatures
    }
    return sigs?.map { it.toByteArray() }
  }

  private fun check(context: Context): Boolean {
    if (ORIGINAL_CERT_SHA256.isNotBlank()) {
      if (context.packageName != "com.iqra.app") return false
      // التوقيع لازم يكون شهادتك الأصلية وحدها؛ أي إعادة توقيع
      // بعد تعديل أو حقن بتغير البصمة فتتقفل النسخة.
      if (certDigest != ORIGINAL_CERT_SHA256) return false
      // نسخة قابلة للديبج = معدلة أو مبنية بره الإصدار الرسمي
      if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
        return false
      }
    }
    if (Debug.isDebuggerConnected() || Debug.waitingForDebugger()) return false
    if (tracerAttached()) return false
    if (injectionPresent()) return false
    return true
  }

  private fun tracerAttached(): Boolean = runCatching {
    File("/proc/self/status").useLines { lines ->
      lines.any { line ->
        line.startsWith("TracerPid:") &&
          line.substringAfter(':').trim().toIntOrNull()?.let { it != 0 } == true
      }
    }
  }.getOrDefault(false)

  private fun injectionPresent(): Boolean {
    val needles = listOf(
      "frida", "gum-js-loop", "xposed", "substrate", "libhook")
    val mapsHit = runCatching {
      File("/proc/self/maps").useLines { lines ->
        lines.any { line ->
          val lower = line.lowercase()
          needles.any { it in lower }
        }
      }
    }.getOrDefault(false)
    if (mapsHit) return true
    // خيوط حقن معروفة الاسم
    return runCatching {
      Thread.getAllStackTraces().keys.any { thread ->
        val name = thread.name.lowercase()
        name.contains("frida") || name.contains("gum-js") ||
          name.contains("xposed")
      }
    }.getOrDefault(false)
  }

  /**
   * بيئة ممنوعة (أحمد 1.0.39): روت أو محاكي أو استنساخ/نسخ مكررة.
   * إشارات قوية بس عشان المستخدم العادي ما يتقفلش بالغلط:
   * المحاكي محتاج إشارتين، والروت محتاج su أو Magisk فعلي،
   * والاستنساخ من مسار البيانات ومستخدم أندرويد غير الأساسي.
   * حد صريح: مفيش كشف مطلق، ودي طبقة فوق التوقيع والخادم.
   */
  @Volatile private var envVerdict: Boolean? = null

  fun environmentBlocked(context: Context): Boolean {
    envVerdict?.let { return it }
    val blocked = runCatching {
      rooted(context) || emulator() || cloned(context)
    }.getOrDefault(false)
    envVerdict = blocked
    return blocked
  }

  private fun rooted(context: Context): Boolean {
    val suPaths = listOf(
      "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
      "/data/local/xbin/su", "/data/local/bin/su", "/system/sd/xbin/su",
      "/data/adb/magisk", "/data/adb/modules", "/cache/magisk.log")
    if (suPaths.any { File(it).exists() }) return true
    val rootPkgs = listOf(
      "com.topjohnwu.magisk", "io.github.huskydg.magisk",
      "eu.chainfire.supersu", "com.noshufou.android.su",
      "com.koushikdutta.superuser", "me.phh.superuser")
    return rootPkgs.any { pkg ->
      runCatching {
        context.packageManager.getPackageInfo(pkg, 0); true
      }.getOrDefault(false)
    }
  }

  private fun emulator(): Boolean {
    var signals = 0
    val fp = Build.FINGERPRINT.lowercase()
    val model = Build.MODEL.lowercase()
    val hw = Build.HARDWARE.lowercase()
    val product = Build.PRODUCT.lowercase()
    val manu = Build.MANUFACTURER.lowercase()
    val brand = Build.BRAND.lowercase()
    val device = Build.DEVICE.lowercase()
    if (fp.startsWith("generic") || "sdk_gphone" in fp || "emulator" in fp) signals++
    if ("sdk_gphone" in model || "emulator" in model || model == "android sdk built for x86") signals++
    if (hw in listOf("ranchu", "goldfish", "qemu", "vbox86")) signals++
    if (product.startsWith("sdk") || "emulator" in product || product == "google_sdk") signals++
    if (manu.contains("genymotion") || manu.contains("nox") || manu.contains("bluestacks")) signals++
    if (brand.startsWith("generic") && device.startsWith("generic")) signals++
    if (File("/dev/qemu_pipe").exists() || File("/dev/socket/qemud").exists()) signals += 2
    val qemu = runCatching {
      val cls = Class.forName("android.os.SystemProperties")
      cls.getMethod("get", String::class.java)
        .invoke(null, "ro.kernel.qemu") as? String
    }.getOrNull()
    if (qemu == "1") signals += 2
    return signals >= 2
  }

  private fun cloned(context: Context): Boolean {
    // مستخدم أندرويد غير الأساسي (مساحة تانية/استنساخ نظامي)
    val userId = Process.myUid() / 100000
    if (userId != 0) return true
    val dataDir = context.applicationInfo.dataDir.lowercase()
    val cloneHosts = listOf(
      "parallel", "dualspace", "dual.space", "clone", "multiapp",
      "com.lbe.", "com.excelliance", "com.applisto", "virtual")
    if (cloneHosts.any { it in dataDir }) return true
    // مسار البيانات الطبيعي فيه اسم حزمتنا؛ غير كده استنساخ مضيف
    return "com.iqra.app" !in dataDir
  }
}
