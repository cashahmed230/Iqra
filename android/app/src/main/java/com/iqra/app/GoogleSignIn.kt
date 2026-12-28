package com.iqra.app

import android.content.Context
import android.content.Intent
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.PrepareGetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.gms.common.api.ApiException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/**
 * دخول جوجل بمنتقي حسابات أندرويد الأصلي (Credential Manager):
 * تجهيز بدري في الخلفية عشان أول ضغطة تظهر الحسابات طلقة.
 * Web client ID العام من مشروع Google Cloud بتاع أحمد.
 *
 * خطأ «getCredentialAsync no provider dependencies found» (1.0.74):
 * مكتبة المزوّد موجودة في التطبيق فعلًا (credentials-play-services-auth
 * وبياناتها في المانيفست)، فالخطأ بيحصل على موبايل خدمات جوجل بلاي
 * فيه مش موجودة أو متعطلة أو قديمة جدًا، فالمزوّد مش بيتلاقى وقت
 * التشغيل. الحل: ما نعرضش الرسالة الإنجليزية أبدًا، ونجرّب تلقائيًا
 * تدفق تسجيل الدخول القديم بتاع جوجل (Play Services) كبديل، ولو فشل
 * هو كمان نعرض شرحًا بالعربي بخطوات الإصلاح.
 */
object GoogleSignIn {
  // Web client ID من Google Cloud Console (OAuth) — معرف عام مش سر
  const val WEB_CLIENT_ID = "YOUR_WEB_CLIENT_ID.apps.googleusercontent.com"

  /** مزوّد الدخول مش متاح على الجهاز: الشاشة تجرّب البديل القديم. */
  class ProviderUnavailableException : IllegalStateException(
    "خدمات جوجل بلاي على الموبايل ده مش شغالة أو قديمة، فالدخول بجوجل واقف. " +
      "فعّل «خدمات Google Play» وحدّثها من متجر بلاي، واتأكد إن فيه حساب Gmail مضاف من إعدادات الموبايل ← الحسابات، وبعدين حاول تاني")

  private var prepared: PrepareGetCredentialResponse? = null

  private fun request(): GetCredentialRequest {
    val option = GetGoogleIdOption.Builder()
      .setFilterByAuthorizedAccounts(false)
      .setServerClientId(WEB_CLIENT_ID)
      .setAutoSelectEnabled(false)
      .build()
    return GetCredentialRequest.Builder().addCredentialOption(option).build()
  }

  /** بديل زر «تسجيل الدخول بجوجل» الرسمي: يسمح بإضافة حساب أو إعادة تسجيله. */
  private fun signInWithGoogleRequest(): GetCredentialRequest {
    val option = GetSignInWithGoogleOption.Builder(WEB_CLIENT_ID).build()
    return GetCredentialRequest.Builder().addCredentialOption(option).build()
  }

  suspend fun prepare(context: Context) {
    if (WEB_CLIENT_ID.isBlank()) return
    runCatching {
      prepared = CredentialManager.create(context).prepareGetCredential(request())
    }
  }

  suspend fun signIn(context: Context): String {
    check(WEB_CLIENT_ID.isNotBlank()) {
      "دخول جوجل لسه محتاج إعداد من حساب جوجل، هنكمله معاك"
    }
    val manager = CredentialManager.create(context)
    val result = try {
      val handle = prepared?.pendingGetCredentialHandle
      prepared = null
      if (handle != null) {
        try {
          manager.getCredential(context, handle)
        } catch (e: GetCredentialInterruptedException) {
          // مقبض مجهز قديم بعد مسح/تثبيت: إعادة فورية بطلب
          // جديد من أول مرة بدل ما المستخدم يدوس تاني
          manager.getCredential(context, request())
        } catch (e: GetCredentialCancellationException) {
          manager.getCredential(context, request())
        }
      } else manager.getCredential(context, request())
    } catch (e: NoCredentialException) {
      // مفيش حساب جوجل جاهز على الجهاز (مش موجود، أو محتاج إعادة تسجيل،
      // أو مطالبات الدخول مقفولة): جرّب تدفق الزر الرسمي اللي يفتح إضافة حساب.
      try {
        manager.getCredential(context, signInWithGoogleRequest())
      } catch (e2: NoCredentialException) {
        throw IllegalStateException(
          "مفيش حساب جوجل جاهز على الموبايل ده. ضيف حساب Gmail من إعدادات الموبايل ← الحسابات، أو سجّل دخول الحساب من جديد، وبعدين حاول تاني")
      } catch (e2: GetCredentialCancellationException) {
        throw IllegalStateException("اتلغى تسجيل الدخول، دوس على جوجل وحاول تاني")
      } catch (e2: GetCredentialProviderConfigurationException) {
        throw ProviderUnavailableException()
      } catch (e2: GetCredentialUnsupportedException) {
        throw ProviderUnavailableException()
      } catch (e2: GetCredentialException) {
        throw IllegalStateException("معرفناش ندخلك بجوجل، حاول تاني")
      }
    } catch (e: GetCredentialCancellationException) {
      throw IllegalStateException("اتلغى تسجيل الدخول، دوس على جوجل وحاول تاني")
    } catch (e: GetCredentialProviderConfigurationException) {
      // «no provider dependencies found»: خدمات بلاي مش موجودة/متعطلة/قديمة
      throw ProviderUnavailableException()
    } catch (e: GetCredentialUnsupportedException) {
      throw ProviderUnavailableException()
    } catch (e: GetCredentialInterruptedException) {
      throw IllegalStateException("تسجيل الدخول اتقطع، دوس على جوجل وحاول تاني")
    } catch (e: GetCredentialException) {
      // أي خطأ تاني من مكتبة الدخول: رسالته إنجليزية، ما تتعرضش للناس
      throw IllegalStateException("معرفناش ندخلك بجوجل، حاول تاني")
    }
    val credential = result.credential
    check(credential is CustomCredential &&
      credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
      "معرفناش ندخلك بجوجل، حاول تاني"
    }
    return GoogleIdTokenCredential.createFrom(credential.data).idToken
  }

  /**
   * بديل الدخول القديم (Google Sign-In بتاع Play Services) لما مزوّد
   * Credential Manager مش متاح على الجهاز. بيرجع نفس ID token اللي
   * الخادم بيتحقق منه، فمفيش أي تغيير في الخادم.
   */
  fun legacySignInIntent(context: Context): Intent {
    val options = com.google.android.gms.auth.api.signin.GoogleSignInOptions
      .Builder(com.google.android.gms.auth.api.signin.GoogleSignInOptions.DEFAULT_SIGN_IN)
      .requestIdToken(WEB_CLIENT_ID)
      .requestEmail()
      .build()
    return com.google.android.gms.auth.api.signin.GoogleSignIn
      .getClient(context, options).signInIntent
  }

  /** يستخرج ID token من نتيجة البديل القديم، وكل الأخطاء بالعربي. */
  fun legacyIdToken(data: Intent?): String {
    val account = try {
      com.google.android.gms.auth.api.signin.GoogleSignIn
        .getSignedInAccountFromIntent(data)
        .getResult(ApiException::class.java)
    } catch (e: ApiException) {
      throw IllegalStateException(
        when (e.statusCode) {
          12501 -> "اتلغى تسجيل الدخول، دوس على جوجل وحاول تاني"
          7 -> "مفيش نت أو النت ضعيف، اتأكد من الاتصال وحاول تاني"
          12500, 8, 13 -> ProviderUnavailableException().message!!
          else -> "معرفناش ندخلك بجوجل، حاول تاني"
        })
    }
    return account?.idToken
      ?: throw IllegalStateException("معرفناش ندخلك بجوجل، حاول تاني")
  }
}
