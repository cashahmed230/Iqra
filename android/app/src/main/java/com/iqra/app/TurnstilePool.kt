package com.iqra.app

import androidx.compose.runtime.Composable

/**
 * تمويه فقط (أحمد 1.0.47): كابتشا Cloudflare اتشالت خالص من
 * التطبيق لأنها رجّعت فراغ الترتيب والمستخدمين. الملف ده باقي
 * شكليًا بس، غير مفعل نهائيًا: ما بيولّدش توكن، ما بيبعتش
 * حاجة في أي ريكوست، وما بيركّبش WebView. الكابتشا الشغالة
 * دلوقتي هي Google reCAPTCHA في RecaptchaPool.
 */
object TurnstilePool {
  const val ENABLED = false
  @Volatile var sitekey: String = ""
  fun configure(key: String) { /* تمويه: لا تفعيل */ }
  fun invalidate() { /* تمويه */ }
  fun cachedHourlyToken(): String? = null
  suspend fun hourlyToken(): String? = null
  suspend fun nextToken(): String? = null

  @Composable
  fun InvisibleHost() { /* تمويه: مفيش مضيف ولا WebView */ }
}
