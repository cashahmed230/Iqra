package com.iqra.app.data

import com.iqra.app.DeviceKey
import com.iqra.app.Integrity
import com.iqra.app.RecaptchaPool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class ApiException(message: String, val code: Int = 0,
  val captchaRequired: Boolean = false) : Exception(message)

object Api {
  const val BASE = "https://your-server.example.com"
  @Volatile var token: String? = null
  // نسخة التطبيق الحقيقية من النظام، تتظبط عند الإقلاع (مش ثابتة في الكود)
  @Volatile var appVersion: String = "1.0.56"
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
    if (!serverMsg.isNullOrBlank() && serverMsg.length < 160) return serverMsg
    return when (code) {
      400 -> "في حاجة مش مظبوطة في البيانات، راجعها وحاول تاني"
      401 -> "الجلسة خلصت، سجل دخولك بجوجل تاني"
      403 -> "مش مسموح لك تعمل كده دلوقتي"
      404 -> "الحاجة دي مش موجودة على السيرفر"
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
        throw ApiException(egyptianError(code, msg), code,
          json.optBoolean("captcha_required", false))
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
  suspend fun googleLogin(idToken: String, deviceId: String) =
    request("POST", "/api/auth/google", JSONObject()
      .put("id_token", idToken).put("device_id", deviceId), auth = false)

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
  suspend fun updateName(name: String) =
    request("PUT", "/api/me/name", JSONObject().put("name", name))
  suspend fun config() = request("GET", "/api/config", auth = false)

  suspend fun saveSettings(theme: String, shape: String, reciter: String, mushafDark: Boolean, font: String, mushafZoom: Int = 100) =
    request("PUT", "/api/me/settings", JSONObject()
      .put("theme", theme).put("shape", shape).put("reciter", reciter).put("mushaf_dark", mushafDark).put("font", font).put("mushaf_zoom", mushafZoom.coerceIn(100, 250)))

  /** رفع صورة البروفايل مع نسبة تقدم حقيقية من بايتات الإرسال */
  suspend fun uploadAvatar(
    imageBase64: String,
    onProgress: (Float) -> Unit = {},
  ): JSONObject = withContext(Dispatchers.IO) {
    val plainText = JSONObject().put("image_base64", imageBase64).toString()
    val nonce = java.util.UUID.randomUUID().toString()
    val aad = "POST\n/api/me/avatar\n$nonce\n$appVersion\n${Integrity.certSha256()}"
    val payloadText = encryptEnvelope(plainText, aad) ?: plainText
    val payload = payloadText.toByteArray(Charsets.UTF_8)
    val recaptcha: String? = RecaptchaPool.hourlyToken()
    val conn = (URL(BASE + "/api/me/avatar").openConnection() as HttpURLConnection).apply {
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
      DeviceKey.signHeaders("POST", "/api/me/avatar", payloadText, nonce, appVersion, Integrity.certSha256())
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

  suspend fun withdraw(phone: String, amountGems: Long) =
    request("POST", "/api/withdraw", JSONObject().put("phone", phone).put("amount_gems", amountGems))

  suspend fun myWithdrawals() = request("GET", "/api/me/withdrawals")
  suspend fun publicWithdrawals() = request("GET", "/api/withdrawals/public")
  suspend fun leaderboard(period: String) =
    request("GET", "/api/leaderboard?period=$period")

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
  suspend fun adminUsers(q: String, banned: Boolean = false) =
    request("GET", "/api/admin/users?q=${enc(q)}&banned=$banned")
  suspend fun adminUser(username: String) = request("GET", "/api/admin/users/${enc(username)}")
  suspend fun adminUserLog(username: String) =
    request("GET", "/api/admin/users/${enc(username)}/log")
  suspend fun adminUsageAnalysis(q: String = "") =
    request("GET", "/api/admin/usage-analysis?q=${enc(q)}")
  suspend fun adminLevel(username: String, delta: Int) =
    request("POST", "/api/admin/users/${enc(username)}/level",
      JSONObject().put("delta", delta))
  suspend fun adminLevelSet(username: String, level: Long) =
    request("POST", "/api/admin/users/${enc(username)}/level/set",
      JSONObject().put("level", level))
  suspend fun adminDeleteAllWithdrawals() =
    request("POST", "/api/admin/withdrawals/delete-all", JSONObject())
  suspend fun adminDeleteBroadcasts(scope: String) =
    request("POST", "/api/admin/broadcasts/delete",
      JSONObject().put("scope", scope))
  suspend fun adminBan(username: String, banned: Boolean) =
    request("POST", "/api/admin/users/${enc(username)}/ban", JSONObject().put("banned", banned))
  suspend fun adminDeleteUser(username: String, expectedUserId: Long) =
    request("POST", "/api/admin/users/${enc(username)}/delete-user",
      JSONObject().put("confirm_email", username.lowercase())
        .put("expected_user_id", expectedUserId))
  suspend fun adminGems(username: String, delta: Long, reason: String) =
    request("POST", "/api/admin/users/${enc(username)}/gems",
      JSONObject().put("delta", delta).put("reason", reason))
  suspend fun adminWithdrawals() = request("GET", "/api/admin/withdrawals?status=all")
  suspend fun adminPendingWithdrawals() = request("GET", "/api/admin/withdrawals?status=pending")
  suspend fun adminApproveWithdrawal(id: String) =
    request("POST", "/api/admin/withdrawals/${enc(id)}/approve", JSONObject())
  suspend fun adminRejectWithdrawal(id: String) =
    request("POST", "/api/admin/withdrawals/${enc(id)}/reject", JSONObject())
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
