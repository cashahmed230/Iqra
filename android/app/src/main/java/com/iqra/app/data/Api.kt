package com.iqra.app.data

import com.iqra.app.DeviceKey
import com.iqra.app.TurnstilePool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class ApiException(message: String, val code: Int = 0) : Exception(message)

object Api {
  const val BASE = "https://ahmedhassn5513-iqra.hf.space"
  @Volatile var token: String? = null

  private fun egyptianError(code: Int, serverMsg: String?): String {
    if (!serverMsg.isNullOrBlank() && serverMsg.length < 160) return serverMsg
    return when (code) {
      400 -> "في حاجة مش مظبوطة في البيانات، راجعها وحاول تاني"
      401 -> "اسم المستخدم أو كلمة السر مش صح، أو الجلسة خلصت. سجل دخول تاني"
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
    // توكن كابتشا مخفي جديد لكل ريكوست (عدا فحص الصحة والإعدادات)
    val turnstile = if (path == "/api/health" || path == "/api/config") null
      else TurnstilePool.nextToken()
    return withContext(Dispatchers.IO) {
    val conn = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
      turnstile?.let { setRequestProperty("X-Turnstile-Token", it) }
      DeviceKey.signHeaders(method, path, body?.toString())
        .forEach { (k, v) -> setRequestProperty(k, v) }
      requestMethod = method
      connectTimeout = 10_000
      readTimeout = 15_000
      setRequestProperty("Accept", "application/json")
      setRequestProperty("User-Agent", "Iqra-Android/1.0")
      if (auth) token?.let { setRequestProperty("Authorization", "Bearer $it") }
      if (body != null) {
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
      }
    }
    try {
      if (body != null) {
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
      }
      val code = conn.responseCode
      val stream = if (code in 200..299) conn.inputStream else conn.errorStream
      val text = stream?.bufferedReader(Charsets.UTF_8)?.use(BufferedReader::readText).orEmpty()
      val json = when {
        text.isBlank() -> JSONObject()
        text.trimStart().startsWith("[") -> JSONObject().put("items", JSONArray(text))
        else -> runCatching { JSONObject(text) }.getOrElse { JSONObject().put("raw", text) }
      }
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
    } finally {
      conn.disconnect()
    }
    }
  }

  fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

  // ---- Auth ----
  suspend fun register(username: String, password: String, deviceId: String) =
    request("POST", "/api/auth/register", JSONObject()
      .put("username", username).put("password", password).put("device_id", deviceId), auth = false)

  suspend fun login(username: String, password: String, deviceId: String) =
    request("POST", "/api/auth/login", JSONObject()
      .put("username", username).put("password", password).put("device_id", deviceId), auth = false)

  /** فحص اتصال حقيقي بالخادم بمهلة قصيرة (أحمد 1.0.25) */
  suspend fun health(): Boolean = withContext(Dispatchers.IO) {
    val conn = (URL(BASE + "/api/health").openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"; connectTimeout = 6_000; readTimeout = 6_000
      setRequestProperty("Accept", "application/json")
    }
    try { conn.responseCode in 200..299 } catch (e: Exception) { false }
    finally { conn.disconnect() }
  }

  suspend fun registerDeviceKey(publicKey: String, deviceId: String) =
    request("POST", "/api/me/device-key", JSONObject()
      .put("public_key", publicKey).put("device_id", deviceId))

  suspend fun me() = request("GET", "/api/me")
  suspend fun config() = request("GET", "/api/config", auth = false)

  suspend fun changePassword(current: String, new: String) =
    request("POST", "/api/me/change-password", JSONObject()
      .put("current_password", current).put("new_password", new))

  suspend fun saveSettings(theme: String, shape: String, reciter: String, mushafDark: Boolean) =
    request("PUT", "/api/me/settings", JSONObject()
      .put("theme", theme).put("shape", shape).put("reciter", reciter).put("mushaf_dark", mushafDark))

  /** رفع صورة البروفايل مع نسبة تقدم حقيقية من بايتات الإرسال */
  suspend fun uploadAvatar(
    imageBase64: String,
    onProgress: (Float) -> Unit = {},
  ): JSONObject = withContext(Dispatchers.IO) {
    val payloadText = JSONObject().put("image_base64", imageBase64).toString()
    val payload = payloadText.toByteArray(Charsets.UTF_8)
    // نفس حماية باقي الريكوستات: توقيع جهاز + كابتشا مخفية (1.0.26:
    // كان رفع الصورة بلا توقيع فيترفض بعد تسجيل مفتاح الجهاز)
    val turnstile = TurnstilePool.nextToken()
    val conn = (URL(BASE + "/api/me/avatar").openConnection() as HttpURLConnection).apply {
      requestMethod = "POST"
      connectTimeout = 10_000
      readTimeout = 15_000
      doOutput = true
      setFixedLengthStreamingMode(payload.size)
      setRequestProperty("Accept", "application/json")
      setRequestProperty("Content-Type", "application/json; charset=utf-8")
      turnstile?.let { setRequestProperty("X-Turnstile-Token", it) }
      DeviceKey.signHeaders("POST", "/api/me/avatar", payloadText)
        .forEach { (k, v) -> setRequestProperty(k, v) }
      token?.let { setRequestProperty("Authorization", "Bearer $it") }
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
      val text = stream?.bufferedReader(Charsets.UTF_8)?.use(BufferedReader::readText).orEmpty()
      val json = if (text.isBlank()) JSONObject()
        else runCatching { JSONObject(text) }.getOrElse { JSONObject() }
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
    } finally {
      conn.disconnect()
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
  suspend fun publicWithdrawals() = request("GET", "/api/withdrawals/public", auth = false)
  suspend fun leaderboard(period: String) =
    request("GET", "/api/leaderboard?period=$period")

  suspend fun broadcasts() = request("GET", "/api/broadcasts")
  suspend fun markBroadcastRead(id: String) =
    request("POST", "/api/broadcasts/${enc(id)}/read", JSONObject())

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
  suspend fun adminUsageAnalysis() = request("GET", "/api/admin/usage-analysis")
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
