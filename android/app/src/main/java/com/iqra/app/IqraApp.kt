package com.iqra.app

import android.app.Application

class IqraApp : Application() {
  override fun onCreate() {
    super.onCreate()
    com.iqra.app.data.SafeBoot.install(this)
    // بصمة الشهادة لازم تتهيأ حتى لو العملية بدأت من منبه
    // الإشعارات في الخلفية، وإلا فحص الجرس يترفض 403 صامتًا
    runCatching { Integrity.init(this) }
    runCatching { Notifier.ensureChannel(this) }
  }
}
