package com.iqra.app.data

import com.iqra.app.DeviceKey
import com.iqra.app.Integrity
import com.iqra.app.RecaptchaPool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class ApiException(
  message: String,
  val code: Int = 0,
  val captchaRequired: Boolean = false,
  val banned: Boolean = false,
  val banReason: String = "",
  val supportWhatsapp: String = "",
  val errorCode: String = "",
  // صفحات الخادم المؤكدة عند رفض استلام مهمة لسه مش جاهزة،
  // عشان الواجهة تصحح رقمها بدل ما تفضل عارضة تقدم محلي.
  val pagesRead: Double? = null,
  val sessionResetRequired: Boolean = false,
  val deviceMismatch: Boolean = false,
  val deviceKeyRequired: Boolean = false,
) : Exception(message)

object Api {
  const val BASE = "https://your-server.example.com"
  @Volatile var token: String? = null
  // نسخة التطبيق الحقيقية من النظام، تتظبط عند الإقلاع (مش ثابتة في الكود)
  @Volatile var appVersion: String = "1.0.74"
  @Volatile var onUpdateRequired: (() -> Unit)? = null

  // طبقة تشفير AES-256-GCM فوق HTTPS (أحمد 1.0.48): جسم كل
  // ريكوست ورد متشفر بمفتاح مشتق من توكن الجلسة، IV عشوائي
  // كل مرة فالجسم ما يتكررش، وربط AAD بالطريقة والمسار وnonce
  // الجهاز فالجسم ما يتنقلش لريكوست تاني ولا يتعاد استخدامه.
  // خفيف: JSON صغير وتشفيره أجزاء من الميلي ثانية.
  @Volatile private var cachedEncToken: String? = null
  @Volatile private var cachedEncKey: javax.crypto.spec.SecretKeySpec? = null
  private val secureRandom = java.security.SecureRandom()
  private fun encKey(): javax.crypto.spec.SecretKeySpec? {
    val tok = token ?: return null
    if (tok == cachedEncToken) return cachedEncKey
    val digest = java.security.MessageDigest.getInstance("SHA-256")
      .digest("iqra-enc-v1:$tok".toByteArray(Charsets.UTF_8))
    return javax.crypto.spec.SecretKeySpec(digest, "AES").also {
      cachedEncToken = tok; cachedEncKey = it
    }
  }

  private fun encryptEnvelope(plain: String, aad: String): String? =
    runCatching {
      val key = encKey() ?: return null
      val iv = ByteArray(12).also { secureRandom.nextBytes(it) }
      val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key,
        javax.crypto.spec.GCMParameterSpec(128, iv))
      cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
      val blob = iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
      JSONObject().put("enc",
        android.util.Base64.encodeToString(blob, android.util.Base64.NO_WRAP)
      ).toString()
    }.getOrNull()

  private fun decryptEnvelope(text: String, aad: String): String? =
    runCatching {
      val key = encKey() ?: return null
      val enc = JSONObject(text).optString("enc")
      if (enc.isBlank()) return null
      val blob = android.util.Base64.decode(enc, android.util.Base64.NO_WRAP)
      val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key,
        javax.crypto.spec.GCMParameterSpec(128, blob.copyOfRange(0, 12)))
      cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
      String(cipher.doFinal(blob.copyOfRange(12, blob.size)),
        Charsets.UTF_8)
    }.getOrNull()

  private fun egyptianError(code: Int, serverMsg: String?): String {
    // رسائل الخادم الإنجليزية الخام زي Method Not Allowed ما
    // تظهرش للمستخدم أبدًا؛ العربية بس تعدي، وغيرها يترجم هنا.
    val clean = serverMsg?.trim().orEmpty()
    if (clean.isNotBlank() && clean.length < 160 &&
      clean.any { it in '\u0600'..'\u06FF' }
    ) return clean
    return when (code) {
      400 -> "في حاجة مش مظبوطة في البيانات، راجعها وحاول تاني"
      401 -> "الجلسة خلصت، سجل دخولك بجوجل تاني"
      403 -> "مش مسموح لك تعمل كده دلوقتي"
      404, 405 -> "الحاجة دي مش متاحة على السيرفر دلوقتي"
      409 -> "الاسم ده مستخدم قبل كده، جرّب اسم تاني"
      422 -> "البيانات ناقصة أو مش مظبوطة"
      429 -> "حاولت كتير بسرعة، استنى شوية وحاول تاني"
      in 500..599 -> "السيرفر تعبان دلوقتي، حاول بعد شوية"
      else -> "حصلت مشكلة في الاتصال، حاول تاني"
    }
  }

  suspend fun request(
    method: String,
    path: String,
    body: JSONObject? = null,
    auth: Boolean = true,
  ): JSONObject {
    try {
      return requestOnce(method, path, body, auth)
    } catch (e: ApiException) {
      // توكن كابتشا اترفض مرة: نرمي المخزون ونعيد بتوكن جديد مرة
      // واحدة بس، عشان عطل عابر ما يقفلش الدخول ولا الاستخدام.
      if (e.code == 403 && e.captchaRequired && path.startsWith("/api/")) {
        RecaptchaPool.invalidate()
        return requestOnce(method, path, body, auth)
      }
      throw e
    }
  }

  private suspend fun requestOnce(
    method: String,
    path: String,
    body: JSONObject? = null,
    auth: Boolean = true,
  ): JSONObject {
    // كابتشا Google reCAPTCHA مخفية (أحمد 1.0.47): توكن واحد
    // لكل مستخدم يتجدد كل ساعة وبيتبعت في كل ريكوست. Cloudflare
    // اتشالت خالص (تمويه غير مفعل، ما بتبعتش توكن). بلا مفاتيح
    // Google على الخادم النظام نايم ومفيش توكن ولا حجب.
    val recaptcha = if (path in setOf("/api/config", "/api/auth/google",
        "/api/me/device-key")) RecaptchaPool.cachedHourlyToken()
      else RecaptchaPool.hourlyToken()
    return withContext(Dispatchers.IO) {
    // التشفير لكل ريكوست مسجل؛ بوابات الإقلاع بلا توكن تعدي عادي
    val encrypt = auth && token != null &&
      path !in setOf("/api/config", "/api/auth/google", "/api/health")
    val nonce = java.util.UUID.randomUUID().toString()
    val aad = "$method\n$path\n$nonce\n$appVersion\n${Integrity.certSha256()}"
    val envelope = if (encrypt && body != null) {
      encryptEnvelope(body.toString(), aad)
    } else null
    val useEnc = encrypt && (body == null || envelope != null)
    val wireBody = envelope ?: body?.toString()
    val conn = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
      recaptcha?.let { setRequestProperty("X-Recaptcha-Token", it) }
      if (useEnc) setRequestProperty("X-Enc", "aesgcm1")
      setRequestProperty("X-Device-Nonce", nonce)
      DeviceKey.signHeaders(method, path, wireBody, nonce, appVersion, Integrity.certSha256())
        .forEach { (k, v) -> setRequestProperty(k, v) }
      requestMethod = method
      connectTimeout = 10_000
      readTimeout = 15_000
      setRequestProperty("Accept", "application/json")
      setRequestProperty("User-Agent", "Iqra-Android/1.0")
      setRequestProperty("X-App-Version", appVersion)
      setRequestProperty("X-App-Cert-Sha256", Integrity.certSha256())
      if (auth) token?.let { setRequestProperty("Authorization", "Bearer $it") }
      if (wireBody != null) {
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
      }
    }
    try {
      if (wireBody != null) {
        conn.outputStream.use { it.write(wireBody.toByteArray(Charsets.UTF_8)) }
      }
      val code = conn.responseCode
      val stream = if (code in 200..299) conn.inputStream else conn.errorStream
      val rawText = stream?.bufferedReader(Charsets.UTF_8)?.use(BufferedReader::readText).orEmpty()
      val text = if (useEnc) {
        decryptEnvelope(rawText, aad + "\nresponse") ?: rawText
      } else rawText
      val json = when {
        text.isBlank() -> JSONObject()
        text.trimStart().startsWith("[") -> JSONObject().put("items", JSONArray(text))
        else -> runCatching { JSONObject(text) }.getOrElse { JSONObject().put("raw", text) }
      }
      if (code == 426) onUpdateRequired?.invoke()
      if (code !in 200..299) {
        val msg = json.optString("message").ifBlank { json.optString("error") }
          .ifBlank { json.optString("detail") }
        val banReason = json.optString("ban_reason")
          .ifBlank { json.optJSONObject("user")?.optString("ban_reason").orEmpty() }
          .ifBlank { json.optString("reason") }.trim().take(500)
        val banned = json.optBoolean("banned", false) ||
          json.optJSONObject("user")?.optBoolean("banned", false) == true ||
          json.optString("error_code") == "banned" ||
          json.optString("code") == "banned"
        throw ApiException(
          if (banned) "أنت محظور" else egyptianError(code, msg), code,
          json.optBoolean("captcha_required", false),
          banned = banned,
          banReason = banReason,
          supportWhatsapp = json.optString("support_whatsapp"),
          errorCode = json.optString("error_code")
            .ifBlank { json.optString("code") },
          pagesRead = if (json.has("pages_read") &&
            !json.isNull("pages_read")) {
            json.optDouble("pages_read").takeIf { it.isFinite() }
          } else null,
          sessionResetRequired = json.optBoolean("session_reset_required", false),
          deviceMismatch = json.optBoolean("device_mismatch", false),
          deviceKeyRequired = json.optBoolean("device_key_required", false),
        )
      }
      json
    } catch (e: ApiException) {
      throw e
    } catch (e: Exception) {
      throw ApiException("مفيش اتصال بالنت دلوقتي. اتأكد من الشبكة وحاول تاني")
    }
    }
  }

  fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

  // ---- Auth ----
  // طابور دخول (1.0.74): ضغطة واحدة بس شغالة، ولو الخادم أو
  // جوجل زحمة (429/503/شبكة) نستنى ونعيد بهدوء لحد ما الدور
  // ييجي، من غير خطأ أحمر لناس حسابها سليم. الرفض الحقيقي بس
  // (حظر/جهاز/بيانات غلط) يظهر فورًا.
  private val googleLoginMutex = kotlinx.coroutines.sync.Mutex()
  suspend fun googleLogin(idToken: String, deviceId: String, devicePublicKey: String = ""): JSONObject =
    googleLoginMutex.withLock {
      var last: ApiException? = null
      repeat(10) { attempt ->
        try {
          return@withLock request("POST", "/api/auth/google", JSONObject()
            .put("id_token", idToken).put("device_id", deviceId)
            .put("device_public_key", devicePublicKey), auth = false)
        } catch (e: ApiException) {
          last = e
          val transient = e.code == 0 || e.code == 408 ||
            e.code == 429 || e.code in 500..599
          if (!transient || attempt == 9) throw e
          kotlinx.coroutines.delay(
            minOf(4_000L, 600L * (attempt + 1)) +
              (0..400).random())
        }
      }
      throw last ?: ApiException("معرفناش ندخلك بجوجل، حاول تاني")
    }

  /** فحص اتصال حقيقي بالخادم بمهلة قصيرة (أحمد 1.0.25) */
  suspend fun health(): Boolean = withContext(Dispatchers.IO) {
    val conn = (URL(BASE + "/api/health").openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"; connectTimeout = 6_000; readTimeout = 6_000
      setRequestProperty("Accept", "application/json")
    }
    try {
      val ok = conn.responseCode in 200..299
      runCatching {
        (if (ok) conn.inputStream else conn.errorStream)
          ?.bufferedReader(Charsets.UTF_8)?.use(BufferedReader::readText)
      }
      ok
    } catch (e: Exception) { false }
  }

  suspend fun registerDeviceKey(publicKey: String, deviceId: String) =
    request("POST", "/api/me/device-key", JSONObject()
      .put("public_key", publicKey).put("device_id", deviceId))

  suspend fun me() = request("GET", "/api/me")

  // ---- حسابات عائلية بنفس الجيميل (1.0.74) ----
  /** حالة الحسابات العائلية: الصلاحية والحد والحسابات والحالي. */
  suspend fun familyProfiles() = request("GET", "/api/me/family-profiles")

  /** إضافة شخص جديد للعيلة بالاسم، لحد الحد اللي الأدمن حاطه. */
  suspend fun createFamilyProfile(displayName: String) =
    request("POST", "/api/me/family-profiles",
      JSONObject().put("name", displayName.trim()))

  /**
   * التبديل لحساب عائلي تاني من غير تسجيل خروج جوجل. الرد زي
   * دخول جوجل: {token, me/user...} بتوكن الحساب الجديد وحالته
   * كاملة، فالتطبيق يبدل التوكن ويعيد تحميل حالته كلها.
   */
  suspend fun switchFamilyProfile(username: String) =
    request("POST", "/api/me/family-profiles/switch",
      JSONObject().put("username", username))

  /** الأدمن بس: تفعيل/تعطيل صلاحية الحسابات العائلية وحدها برقم حر 2-100000. */
  suspend fun adminSetFamilyProfiles(
    username: String, enabled: Boolean, limit: Int, expectedUserId: Long,
  ) = request(
    "PUT", "/api/admin/users/${enc(username)}/family-profiles",
    JSONObject().put("enabled", enabled)
      .put("limit", limit.coerceIn(2, 100000))
      .put("expected_user_id", expectedUserId),
  )
  suspend fun updateName(name: String) =
    request("PUT", "/api/me/name", JSONObject().put("name", name))
  /** حفظ كلمة سر قفل الأطفال في الحساب عشان الأدمن يقولها لصاحبها لو نسيها */
  suspend fun saveChildLockPin(pin: String, pinVersion: Int = 0) =
    request("PUT", "/api/me/child-lock-pin",
      JSONObject().put("pin", pin).put("pin_version", pinVersion))
  /** تبليغ حالة القفل الفعلية على الجهاز عشان الأدمن يشوف تنفيذ أمره */
  suspend fun reportChildLockState(
    locked: Boolean, hasPin: Boolean, disabled: Boolean,
    pinVersion: Int, remoteVersion: Int,
  ) = request("PUT", "/api/me/child-lock-state", JSONObject()
    .put("locked", locked).put("has_pin", hasPin)
    .put("disabled", disabled).put("pin_version", pinVersion)
    .put("remote_version", remoteVersion))
  suspend fun config() = request("GET", "/api/config", auth = false)

  suspend fun saveSettings(theme: String, shape: String, reciter: String, mushafDark: Boolean, font: String, mushafZoom: Int = 100) =
    request("PUT", "/api/me/settings", JSONObject()
      .put("theme", theme).put("shape", shape).put("reciter", reciter).put("mushaf_dark", mushafDark).put("font", font).put("mushaf_zoom", mushafZoom.coerceIn(100, 250)))

  /** رفع صورة البروفايل مع نسبة تقدم حقيقية من بايتات الإرسال */
  suspend fun uploadAvatar(
    imageBase64: String,
    onProgress: (Float) -> Unit = {},
  ): JSONObject = uploadAvatarTo("/api/me/avatar", imageBase64, onProgress)

  /** الأدمن بس: رفع صورة مستخدم تاني من تفاصيله (خادم النشر). */
  suspend fun adminUploadUserAvatar(
    username: String,
    imageBase64: String,
    onProgress: (Float) -> Unit = {},
  ): JSONObject = uploadAvatarTo(
    "/api/admin/users/${enc(username)}/avatar", imageBase64, onProgress)

  private suspend fun uploadAvatarTo(
    path: String,
    imageBase64: String,
    onProgress: (Float) -> Unit = {},
  ): JSONObject = withContext(Dispatchers.IO) {
    val plainText = JSONObject().put("image_base64", imageBase64).toString()
    val nonce = java.util.UUID.randomUUID().toString()
    val aad = "POST\n$path\n$nonce\n$appVersion\n${Integrity.certSha256()}"
    val payloadText = encryptEnvelope(plainText, aad) ?: plainText
    val payload = payloadText.toByteArray(Charsets.UTF_8)
    val recaptcha: String? = RecaptchaPool.hourlyToken()
    val conn = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
      requestMethod = "POST"
      connectTimeout = 10_000
      readTimeout = 15_000
      doOutput = true
      setFixedLengthStreamingMode(payload.size)
      setRequestProperty("Accept", "application/json")
      setRequestProperty("Content-Type", "application/json; charset=utf-8")
      recaptcha?.let { setRequestProperty("X-Recaptcha-Token", it) }
      if (payloadText != plainText) setRequestProperty("X-Enc", "aesgcm1")
      setRequestProperty("X-Device-Nonce", nonce)
      DeviceKey.signHeaders("POST", path, payloadText, nonce, appVersion, Integrity.certSha256())
        .forEach { (k, v) -> setRequestProperty(k, v) }
      token?.let { setRequestProperty("Authorization", "Bearer $it") }
      setRequestProperty("X-App-Version", appVersion)
      setRequestProperty("X-App-Cert-Sha256", Integrity.certSha256())
    }
    try {
      conn.outputStream.use { out ->
        var sent = 0
        while (sent < payload.size) {
          val n = minOf(16_384, payload.size - sent)
          out.write(payload, sent, n)
          sent += n
          onProgress(sent.toFloat() / payload.size)
        }
        out.flush()
      }
      val code = conn.responseCode
      val stream = if (code in 200..299) conn.inputStream else conn.errorStream
      val rawText = stream?.bufferedReader(Charsets.UTF_8)?.use(BufferedReader::readText).orEmpty()
      val text = decryptEnvelope(rawText, aad + "\nresponse") ?: rawText
      val json = if (text.isBlank()) JSONObject()
        else runCatching { JSONObject(text) }.getOrElse { JSONObject() }
      if (code == 426) onUpdateRequired?.invoke()
      if (code !in 200..299) {
        val msg = json.optString("message").ifBlank { json.optString("error") }
          .ifBlank { json.optString("detail") }
        throw ApiException(egyptianError(code, msg), code)
      }
      json
    } catch (e: ApiException) {
      throw e
    } catch (e: Exception) {
      throw ApiException("مفيش اتصال بالنت دلوقتي. اتأكد من الشبكة وحاول تاني")
    }
  }

  suspend fun readingNext() = request("GET", "/api/reading/next")

  suspend fun readingComplete(body: JSONObject) = request("POST", "/api/reading/complete", body)

  suspend fun syncPosition(surah: Int, ayah: Int, khatma: Int) =
    request("POST", "/api/reading/sync-position",
      JSONObject().put("surah", surah).put("ayah", ayah).put("khatma", khatma))

  suspend fun withdraw(
    phone: String, amountGems: Long, idempotencyKey: String,
  ) = request(
    "POST", "/api/withdraw",
    JSONObject().put("phone", phone).put("amount_gems", amountGems)
      .put("idempotency_key", idempotencyKey),
  )

  suspend fun myWithdrawals() = request("GET", "/api/me/withdrawals")
  suspend fun publicWithdrawals() = request("GET", "/api/withdrawals/public")

  /** تبرع للبرنامج من جواهر المستخدم، بمفتاح منع تكرار ثابت للمحاولة. */
  suspend fun donateToProgram(
    amountGems: Long,
    anonymous: Boolean,
    idempotencyKey: String,
  ) = request(
    "POST", "/api/donations/program",
    JSONObject()
      .put("amount_gems", amountGems)
      .put("anonymous", anonymous)
      .put("idempotency_key", idempotencyKey),
  )

  /** تبرع لشخص بالبريد فقط، معلق لحد قراءة الصفحات المطلوبة فعليًا. */
  suspend fun donateToPerson(
    recipientEmail: String,
    amountGems: Long,
    requiredPages: Int,
    durationDays: Int,
    idempotencyKey: String,
  ) = request(
    "POST", "/api/donations/person",
    JSONObject()
      .put("recipient_email", recipientEmail.trim().lowercase())
      .put("amount_gems", amountGems)
      .put("required_pages", requiredPages)
      .put("duration_days", durationDays)
      .put("idempotency_key", idempotencyKey),
  )

  suspend fun publicDonations() = request("GET", "/api/donations/public")

  /** سجل تبرعات الناس لبعضها للأدمن فقط، بحث بالبريد أو الاسم. */
  suspend fun adminDonations(query: String = "") =
    request("GET", "/api/admin/donations?q=${enc(query)}&status=all")

  /** إلغاء تبرع شخص معلق: رجوع الجواهر للمتبرع مرة واحدة فقط. */
  suspend fun adminCancelDonation(id: String, idempotencyKey: String) =
    request(
      "POST", "/api/admin/donations/${enc(id)}/cancel",
      JSONObject().put("idempotency_key", idempotencyKey),
    )

  /** حذف سجل تبرع منتهٍ لتوفير مساحة؛ المعلق يتلغي الأول. */
  suspend fun adminDeleteDonation(id: String) =
    request("DELETE", "/api/admin/donations/${enc(id)}")

  suspend fun adminDeleteTerminalDonations() =
    request("POST", "/api/admin/donations/delete-terminal", JSONObject())

  suspend fun adminDeleteDonationNotifications() =
    request(
      "POST", "/api/admin/donations/notifications/delete-all",
      JSONObject(),
    )
  /**
   * استلام مكافأة مهمة يومية مرة واحدة. المفتاح ثابت لمحاولة
   * نفس المهمة في نفس الفترة، والخادم يقفلها ذريًا بمفتاح فريد
   * للمستخدم والفترة والمهمة فلا ضغطة متكررة تصرف مرتين.
   */
  suspend fun claimMemorizationTask(
    taskId: String,
    periodKey: String,
    idempotencyKey: String,
  ) = request(
    "POST", "/api/memorization-tasks/${enc(taskId)}/claim",
    JSONObject()
      .put("period_key", periodKey)
      .put("idempotency_key", idempotencyKey),
  )

  suspend fun claimDailyTask(
    taskId: String,
    periodKey: String,
    idempotencyKey: String,
  ) = request(
    "POST", "/api/daily-tasks/${enc(taskId)}/claim",
    JSONObject()
      .put("period_key", periodKey)
      .put("idempotency_key", idempotencyKey),
  )

  /** سجل حفظ/مراجعة: بلا جواهر ولا خبرة ولا ليفل، ويتحذف بعد شهر. */
  suspend fun createMemorizationLog(body: JSONObject) =
    request("POST", "/api/memorization/logs", body)

  suspend fun myMemorizationLogs() =
    request("GET", "/api/memorization/logs")

  suspend fun deleteMyMemorizationLog(id: String) =
    request("DELETE", "/api/memorization/logs/${enc(id)}")

  suspend fun deleteMyMemorizationLogs() =
    request("POST", "/api/memorization/logs/delete-all", JSONObject())

  /**
   * «شجّع ابنك وبنتك»: خصم وحجز ذري عند الخادم، ومفتاح منع
   * تكرار ثابت لنفس المحاولة فلا خصم مرتين عند إعادة الطلب.
   */
  suspend fun createEncouragementTask(
    recipientEmail: String,
    selection: MemorizationSelection,
    amountGems: Long,
    durationDays: Int,
    idempotencyKey: String,
  ) = request(
    "POST", "/api/memorization/encouragements",
    JSONObject()
      .put("recipient_email", recipientEmail.trim().lowercase())
      .put("selection", selection.normalized().toJson())
      .put("mode", selection.normalized().mode.id)
      .put("from_surah", selection.normalized().fromSurah)
      .put("to_surah", selection.normalized().toSurah)
      .put("from_ayah", selection.normalized().fromAyah)
      .put("to_ayah", selection.normalized().toAyah)
      .put("repetitions", selection.normalized().repetitions)
      .put("amount_gems", amountGems)
      .put("duration_days", durationDays)
      .put("idempotency_key", idempotencyKey),
  )

  suspend fun myEncouragementTasks() =
    request("GET", "/api/memorization/encouragements")

  /**
   * تقدم مهمة من بوابة الحفظ/المراجعة. الخادم يتحقق من صاحب
   * المهمة والموضع والتكرار والانتهاء، ولا يصدق ادعاء إتمام
   * من العميل وحده عند الصرف.
   */
  suspend fun updateEncouragementProgress(
    taskId: String,
    body: JSONObject,
  ) = request(
    "POST",
    "/api/memorization/encouragements/${enc(taskId)}/progress",
    body,
  )

  /**
   * طلب تثبيت إتمام مهمة. الصرف أو الرجوع انتقال ذري واحد عند
   * الخادم؛ إعادة الطلب ترجع الحالة النهائية نفسها بلا صرف ثانٍ.
   */
  suspend fun completeEncouragementTask(
    taskId: String,
    sessionLogId: String,
    idempotencyKey: String,
    body: JSONObject = JSONObject(),
  ) = request(
    "POST",
    "/api/memorization/encouragements/${enc(taskId)}/complete",
    JSONObject(body.toString())
      .put("session_log_id", sessionLogId)
      .put("completed", true)
      .put("idempotency_key", idempotencyKey),
  )

  /** لوج الابن كاملًا لولي الأمر صاحب المهمة فقط، قراءة فقط. */
  suspend fun encouragementTaskLogs(taskId: String) =
    request(
      "GET",
      "/api/memorization/encouragements/${enc(taskId)}/logs",
    )

  /** الأدمن: بحث بالبريد في سجل الحفظ والمراجعة. */
  suspend fun adminMemorizationLogs(query: String = "") =
    request("GET", "/api/admin/memorization/logs?q=${enc(query)}")

  suspend fun adminDeleteMemorizationLogsForUser(username: String) =
    request(
      "POST",
      "/api/admin/memorization/logs/delete-user",
      JSONObject().put("username", username).put("email", username),
    )

  suspend fun adminDeleteAllMemorizationLogs() =
    request("POST", "/api/admin/memorization/logs/delete-all", JSONObject())

  suspend fun leaderboard(period: String) =
    request("GET", "/api/leaderboard?period=$period")

  /** ترتيب الحفظ والمراجعة بالتفاح (خادم النشر). */
  suspend fun memorizationLeaderboard(period: String) =
    request("GET", "/api/memorization/leaderboard?period=$period")

  /** إرسال أحداث تفاح الحفظ/المراجعة للخادم (1.0.74): من غيرها
   *  الترتيب كان محليًا على كل تليفون وكل واحد شايف نفسه الأول. */
  suspend fun submitMemorizationApples(events: JSONArray) =
    request("POST", "/api/memorization/apples",
      JSONObject().put("events", events))

  /** دعم واحد من أول 3، مرة واحدة لكل شخص وفترة وترتيب.
   *  عطل عابر يتعاد تلقائيًا لحد 3 مرات (الخادم منع تكرار
   *  بالمفتاح الفريد) فالضغطة الواحدة توصل صح بلا أخطاء. */
  suspend fun supportLeaderboard(
    board: String,
    period: String,
    recipient: String,
  ): JSONObject {
    var last: ApiException? = null
    repeat(3) { attempt ->
      try {
        return request(
          "POST", "/api/leaderboard/support",
          JSONObject()
            .put("board", board)
            .put("period", period)
            .put("recipient", recipient)
            .put(
              "idempotency_key",
              "leaderboard-support:$board:$period:$recipient",
            ),
        )
      } catch (e: ApiException) {
        last = e
        val transient = e.code == 0 || e.code in 500..599 || e.code == 429
        if (!transient || attempt == 2) throw e
        kotlinx.coroutines.delay(500L * (attempt + 1))
      }
    }
    throw last ?: ApiException("معرفناش نبعت الدعم، حاول تاني")
  }

  /** متابعة/إلغاء متابعة شخص من الترتيب (خادم النشر). */
  suspend fun setFollowing(target: String, follow: Boolean) = request(
    "POST", "/api/follows",
    JSONObject().put("target", target).put("follow", follow),
  )

  /** حذف مهمة قديمة من سجل الأب بس. */
  suspend fun deleteEncouragementHistory(taskId: String) =
    request(
      "DELETE",
      "/api/memorization/encouragements/history/${enc(taskId)}",
    )

  /** ملف عام بس: بلا بريد ولا دخول ولا آخر فتح ولا رصيد. */
  suspend fun publicProfile(username: String) =
    request("GET", "/api/users/${enc(username)}/public-profile")

  suspend fun broadcasts() = request("GET", "/api/broadcasts")
  /** استطلاع واحد خفيف: حسابي + إشعارات + شارة الأدمن (1.0.49) */
  suspend fun poll() = request("GET", "/api/poll")
  suspend fun markBroadcastRead(id: String) =
    request("POST", "/api/broadcasts/${enc(id)}/read", JSONObject())
  /** فتح الجرس = قرأ كل حاجة (أحمد 1.0.53) */
  suspend fun markAllBroadcastsRead() =
    request("POST", "/api/broadcasts/read-all", JSONObject())
  /** حذف من عندي بس، مش عند الناس كلها (أحمد 1.0.53) */
  suspend fun deleteBroadcastMine(id: String) =
    request("DELETE", "/api/broadcasts/${enc(id)}/mine")
  suspend fun deleteAllBroadcastsMine() =
    request("POST", "/api/broadcasts/delete-mine-all", JSONObject())

  // ---- Admin ----
  suspend fun adminSetModerator(username: String, isMod: Boolean, perms: List<String>) =
    request("POST", "/api/admin/users/${enc(username)}/moderator",
      JSONObject().put("is_moderator", isMod)
        .put("permissions", org.json.JSONArray(perms)))
  suspend fun adminStats() = request("GET", "/api/admin/stats")
  /**
   * «على الضبط»: تصفير مهام النهاردة عند كل الناس كإن اليوم
   * لسه بدأ. الخادم يغيّر period_key لجيل جديد (#rN) للقراءة
   * والحفظ، فالاستلامات والتقدم القديمين ما يرجعوش عند أي
   * حد. مفتاح منع تكرار واحد لكل تأكيد: إعادة إرسال نفس
   * التأكيد (دبل كليك/انقطاع نت) ترجع نفس التصفير بلا جيل
   * جديد، وتأكيد جديد بمفتاح جديد = تصفير جديد مقصود.
   */
  suspend fun adminResetDailyTasksToday(idempotencyKey: String) =
    request(
      "POST", "/api/admin/tasks/reset-today",
      JSONObject().put("idempotency_key", idempotencyKey),
    )
  /** معاينة توزيع جماعي: الخادم يثبت لقطة الجمهور ويرجع العدد والإجمالي. */
  suspend fun adminGemDistributionPreview(body: JSONObject) =
    request("POST", "/api/admin/gem-distributions/preview", body)
  /** تنفيذ لقطة المعاينة مرة واحدة بمفتاح منع تكرار ثابت. */
  suspend fun adminGemDistributionExecute(body: JSONObject) =
    request("POST", "/api/admin/gem-distributions", body)
  suspend fun adminUsers(q: String, banned: Boolean = false) =
    request("GET", "/api/admin/users?q=${enc(q)}&banned=$banned")
  suspend fun adminUser(username: String) = request("GET", "/api/admin/users/${enc(username)}")
  /** لوحة القفل في تفاصيل مستخدم: قفل/فتح/تغيير كلمة سر/تعطيل/إزالة (الأدمن الحقيقي بس) */
  suspend fun adminChildLock(username: String, action: String, pin: String = "") =
    request("POST", "/api/admin/users/${enc(username)}/child-lock",
      JSONObject().put("action", action).put("pin", pin))
  /** الأدمن بس: تغيير اسم مستخدم تاني من تفاصيله (خادم النشر). */
  suspend fun adminUpdateUserName(username: String, name: String) =
    request("PUT", "/api/admin/users/${enc(username)}/name",
      JSONObject().put("name", name))
  suspend fun adminUserLog(username: String) =
    request("GET", "/api/admin/users/${enc(username)}/log")
  suspend fun adminUsageAnalysis(q: String = "") =
    request("GET", "/api/admin/usage-analysis?q=${enc(q)}")
  suspend fun adminLevel(
    username: String, delta: Int, idempotencyKey: String,
  ) = request(
    "POST", "/api/admin/users/${enc(username)}/level",
    JSONObject().put("delta", delta)
      .put("idempotency_key", idempotencyKey),
  )
  suspend fun adminLevelSet(username: String, level: Long) =
    request("POST", "/api/admin/users/${enc(username)}/level/set",
      JSONObject().put("level", level))
  suspend fun adminDeleteAllWithdrawals() =
    request("POST", "/api/admin/withdrawals/delete-all", JSONObject())
  suspend fun adminDeleteBroadcasts(scope: String) =
    request("POST", "/api/admin/broadcasts/delete",
      JSONObject().put("scope", scope))
  /**
   * تعدد الحسابات لشخص محدد وجهازه الحالي بس. الخادم يتحقق من
   * expected_user_id ويربط المنحة ببصمة جهاز الشخص، وينفذ الحد
   * ذريًا عند إنشاء أو دخول أي حساب جديد على نفس الجهاز.
   */
  suspend fun adminSetMultiAccount(
    username: String,
    expectedUserId: Long,
    enabled: Boolean,
    limit: Int?,
  ) = request(
    "PUT", "/api/admin/users/${enc(username)}/multi-account",
    JSONObject()
      .put("expected_user_id", expectedUserId)
      .put("enabled", enabled)
      .put(
        "limit",
        if (!enabled) 1 else limit ?: JSONObject.NULL,
      ),
  )
  suspend fun adminBan(username: String, banned: Boolean, reason: String = "") =
    request("POST", "/api/admin/users/${enc(username)}/ban",
      JSONObject().put("banned", banned)
        .put("ban_reason", if (banned) reason.trim().take(500) else "")
        .put("reason", if (banned) reason.trim().take(500) else ""))
  suspend fun adminDeleteUser(username: String, expectedUserId: Long) =
    request("POST", "/api/admin/users/${enc(username)}/delete-user",
      JSONObject().put("confirm_email", username.lowercase())
        .put("expected_user_id", expectedUserId))
  /** حذف حساب عائلي إضافي بالID وتأكيد بريد الحساب الرئيسي */
  suspend fun adminDeleteFamilyUser(userId: Long, ownerEmail: String) =
    request("POST", "/api/admin/users/$userId/delete-user",
      JSONObject().put("confirm_email", ownerEmail.lowercase())
        .put("expected_user_id", userId))
  suspend fun adminGems(
    username: String, delta: Long, reason: String,
    idempotencyKey: String,
  ) = request(
    "POST", "/api/admin/users/${enc(username)}/gems",
    JSONObject().put("delta", delta).put("reason", reason)
      .put("idempotency_key", idempotencyKey),
  )
  suspend fun adminWithdrawals() = request("GET", "/api/admin/withdrawals?status=all")
  suspend fun adminPendingWithdrawals() = request("GET", "/api/admin/withdrawals?status=pending")
  suspend fun adminApproveWithdrawal(id: String) =
    request(
      "POST", "/api/admin/withdrawals/${enc(id)}/approve",
      JSONObject().put("idempotency_key", "withdrawal-approve:$id"),
    )
  suspend fun adminRejectWithdrawal(id: String) =
    request(
      "POST", "/api/admin/withdrawals/${enc(id)}/reject",
      JSONObject().put("idempotency_key", "withdrawal-reject:$id"),
    )
  suspend fun adminBroadcasts() = request("GET", "/api/admin/broadcasts")
  suspend fun adminCreateBroadcast(body: JSONObject) = request("POST", "/api/admin/broadcasts", body)
  suspend fun adminDeleteBroadcast(id: String) =
    request("DELETE", "/api/admin/broadcasts/${enc(id)}")
  suspend fun adminSettings() = request("GET", "/api/admin/settings")
  suspend fun adminSaveSettings(body: JSONObject) = request("PUT", "/api/admin/settings", body)
  suspend fun adminTexts() = request("GET", "/api/admin/texts")
  suspend fun adminSaveText(key: String, value: String) =
    request("PUT", "/api/admin/texts", JSONObject().put("key", key).put("value", value))
  suspend fun adminResetText(key: String) =
    request("POST", "/api/admin/texts/${enc(key)}/reset", JSONObject())
  suspend fun adminBootPhrases() = request("GET", "/api/admin/boot-phrases")
  suspend fun adminAddBootPhrase(text: String) =
    request("POST", "/api/admin/boot-phrases", JSONObject().put("text", text))
  suspend fun adminDeleteBootPhrase(index: Int) =
    request("DELETE", "/api/admin/boot-phrases/$index")
}

/** يطلع قائمة من رد السيرفر مهما كان اسم المفتاح */
fun JSONObject.items(vararg keys: String): List<JSONObject> {
  for (k in listOf(*keys, "items")) {
    val arr = optJSONArray(k) ?: continue
    return List(arr.length()) { arr.optJSONObject(it) ?: JSONObject() }
  }
  return emptyList()
}

fun JSONObject.longOf(vararg keys: String, default: Long = 0): Long {
  for (k in keys) if (has(k) && !isNull(k)) return optLong(k, default)
  return default
}

fun JSONObject.intOf(vararg keys: String, default: Int = 0): Int = longOf(*keys, default = default.toLong()).toInt()

fun JSONObject.strOf(vararg keys: String, default: String = ""): String {
  for (k in keys) {
    val v = optString(k)
    if (v.isNotBlank() && v != "null") return v
  }
  return default
}

fun JSONObject.boolOf(vararg keys: String, default: Boolean = false): Boolean {
  for (k in keys) if (has(k) && !isNull(k)) return optBoolean(k, default)
  return default
}
