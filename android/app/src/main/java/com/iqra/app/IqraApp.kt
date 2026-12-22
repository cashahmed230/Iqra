package com.iqra.app

import android.app.Application

class IqraApp : Application() {
  override fun onCreate() {
    super.onCreate()
    com.iqra.app.data.SafeBoot.install(this)
    runCatching { Notifier.ensureChannel(this) }
  }
}
