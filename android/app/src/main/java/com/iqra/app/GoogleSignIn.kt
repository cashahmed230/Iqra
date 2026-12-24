package com.iqra.app

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.PrepareGetCredentialResponse
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/**
 * دخول جوجل بمنتقي حسابات أندرويد الأصلي (Credential Manager):
 * تجهيز بدري في الخلفية عشان أول ضغطة تظهر الحسابات طلقة.
 * Web client ID العام من مشروع Google Cloud بتاع أحمد.
 */
object GoogleSignIn {
  // Web client ID من Google Cloud Console (OAuth) — معرف عام مش سر
  const val WEB_CLIENT_ID = "YOUR_WEB_CLIENT_ID.apps.googleusercontent.com"

  private var prepared: PrepareGetCredentialResponse? = null

  private fun request(): GetCredentialRequest {
    val option = GetGoogleIdOption.Builder()
      .setFilterByAuthorizedAccounts(false)
      .setServerClientId(WEB_CLIENT_ID)
      .setAutoSelectEnabled(false)
      .build()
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
    val result = prepared?.let {
      it.pendingGetCredentialHandle?.let { h -> runCatching { manager.getCredential(context, h) }.getOrNull() }
    } ?: manager.getCredential(context, request())
    prepared = null
    val credential = result.credential
    check(credential is CustomCredential &&
      credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
      "معرفناش ندخلك بجوجل، حاول تاني"
    }
    return GoogleIdTokenCredential.createFrom(credential.data).idToken
  }
}
