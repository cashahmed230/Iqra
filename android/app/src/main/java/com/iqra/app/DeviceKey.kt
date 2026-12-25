package com.iqra.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.UUID

/**
 * توقيع كل ريكوست بمفتاح جهاز EC P-256 في Android Keystore
 * (أحمد 1.0.25): المفتاح الخاص ما يطلعش من الجهاز، والتوقيع
 * على الطريقة والمسار والوقت وnonce وبصمة الجسم، فإعادة
 * تشغيل ريكوست مسروق أو تعديله يترفض على الخادم.
 */
object DeviceKey {
  private const val ALIAS = "iqra_device_signing"
  @Volatile var registered: Boolean = false

  fun init(context: Context) {
    registered = context.getSharedPreferences("iqra_secure", Context.MODE_PRIVATE)
      .getBoolean("device_key_registered", false)
  }

  fun markRegistered(context: Context) {
    registered = true
    context.getSharedPreferences("iqra_secure", Context.MODE_PRIVATE)
      .edit().putBoolean("device_key_registered", true).commit()
  }

  @Volatile private var cachedKeyPair: java.security.KeyPair? = null
  private fun keyPair(): java.security.KeyPair {
    // كاش زوج المفاتيح (1.0.61): تحميل KeyStore كل ريكوست كان
    // شغل على الفاضي، والمفتاح نفسه ما بيتغيرش طول العملية
    cachedKeyPair?.let { return it }
    val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (ks.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry)?.let {
      return java.security.KeyPair(it.certificate.publicKey, it.privateKey)
        .also { kp -> cachedKeyPair = kp }
    }
    val gen = KeyPairGenerator.getInstance(
      KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
    gen.initialize(
      KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
        .setDigests(KeyProperties.DIGEST_SHA256)
        .build())
    return gen.generateKeyPair().also { cachedKeyPair = it }
  }

  fun publicKeyBase64(): String =
    Base64.encodeToString(keyPair().public.encoded, Base64.NO_WRAP)

  /** هيدرز التوقيع لهذا الريكوست، أو فاضية لو لسه ما اتسجلش */
  fun signHeaders(method: String, path: String, body: String?,
                  nonce: String = UUID.randomUUID().toString(),
                  appVersion: String = "", certSha256: String = ""):
      Map<String, String> {
    if (!registered) return emptyMap()
    return runCatching {
      val ts = (System.currentTimeMillis() / 1000).toString()
      val bodyHash = MessageDigest.getInstance("SHA-256")
        .digest((body ?: "").toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
      // رقم الإصدار وبصمة الشهادة جوه التوقيع (أحمد 1.0.56):
      // تغيير الهيدر لوحده يكسر التوقيع فما حدش يزوّر الإصدار
      val canonical = "$method\n$path\n$ts\n$nonce\n$bodyHash\n$appVersion\n$certSha256"
      val sig = Signature.getInstance("SHA256withECDSA").apply {
        initSign(keyPair().private)
        update(canonical.toByteArray(Charsets.UTF_8))
      }.sign()
      mapOf(
        "X-Device-Timestamp" to ts,
        "X-Device-Nonce" to nonce,
        "X-Device-Signature" to Base64.encodeToString(sig, Base64.NO_WRAP),
      )
    }.getOrDefault(emptyMap())
  }
}
