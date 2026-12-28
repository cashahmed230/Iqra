package com.iqra.app.audio

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * مفتاح Gemini بتاع المستخدم نفسه (محرك رقم ٤ الاختياري).
 *
 * - مفيش أي مفتاح مدمج في التطبيق، ومفيش guest غير رسمي.
 * - المفتاح يتحفظ على الجهاز بس، مشفرًا AES-256-GCM بمفتاح
 *   Android Keystore ما بيطلعش من الجهاز، في ملف تفضيلات خاص
 *   منفصل. النسخ الاحتياطي مقفول أصلًا في المانيفست.
 * - المفتاح ما بيتبعتش لخادم «إقرأ» أبدًا؛ بيروح في هيدر
 *   x-goog-api-key لجوجل مباشرة وقت جلسة القراءة بس، وده
 *   الاختيار الصريح للمستخدم لما يشغّل محرك رقم ٤.
 * - ما بيتسجلش في أي لوج، وما بيظهرش في الواجهة بعد حفظه.
 */
class GeminiKeyStore(context: Context) {
  private val prefs = context.applicationContext
    .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

  val hasKey: Boolean
    get() = !prefs.getString(KEY_CIPHER, null).isNullOrBlank() &&
      !prefs.getString(KEY_IV, null).isNullOrBlank()

  /** يحفظ مفتاح المستخدم مشفرًا. يرجع false لو الشكل مش مقبول. */
  fun save(rawKey: String): Boolean {
    val key = rawKey.trim()
    // مفاتيح AI Studio الجديدة (auth keys) شكلها اتغير عن AIza
    // القديمة، فما نفرضش بادئة؛ نرفض بس الفراغات والقصير جدًا.
    if (key.length < MIN_KEY_LENGTH || key.any { it.isWhitespace() }) {
      return false
    }
    return runCatching {
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.ENCRYPT_MODE, secretKey())
      val encrypted = cipher.doFinal(key.toByteArray(Charsets.UTF_8))
      prefs.edit()
        .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
        .putString(
          KEY_CIPHER,
          Base64.encodeToString(encrypted, Base64.NO_WRAP),
        )
        .commit()
    }.getOrDefault(false)
  }

  /** المفتاح لفك التشفير وقت الاتصال بجوجل بس؛ null لو مفيش/باظ. */
  fun load(): String? {
    val ivText = prefs.getString(KEY_IV, null) ?: return null
    val cipherText = prefs.getString(KEY_CIPHER, null) ?: return null
    return runCatching {
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(
        Cipher.DECRYPT_MODE,
        secretKey(),
        GCMParameterSpec(GCM_TAG_BITS, Base64.decode(ivText, Base64.NO_WRAP)),
      )
      String(
        cipher.doFinal(Base64.decode(cipherText, Base64.NO_WRAP)),
        Charsets.UTF_8,
      ).takeIf { it.isNotBlank() }
    }.getOrNull()
  }

  fun clear() {
    prefs.edit().remove(KEY_IV).remove(KEY_CIPHER).commit()
  }

  private fun secretKey(): SecretKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)
      ?.let { return it.secretKey }
    val generator = KeyGenerator.getInstance(
      KeyProperties.KEY_ALGORITHM_AES,
      ANDROID_KEYSTORE,
    )
    generator.init(
      KeyGenParameterSpec.Builder(
        ALIAS,
        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
      )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        // بلا بصمة/باسورد جهاز: جلسة القراءة لازم تشتغل على طول،
        // والحماية هنا من استخراج المفتاح من ملفات التطبيق.
        .setUserAuthenticationRequired(false)
        .build(),
    )
    return generator.generateKey()
  }

  private companion object {
    const val PREFS = "iqra_gemini_key"
    const val KEY_IV = "gemini_key_iv"
    const val KEY_CIPHER = "gemini_key_cipher"
    const val ALIAS = "iqra_gemini_api_key_v1"
    const val ANDROID_KEYSTORE = "AndroidKeyStore"
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val GCM_TAG_BITS = 128
    const val MIN_KEY_LENGTH = 20
  }
}
