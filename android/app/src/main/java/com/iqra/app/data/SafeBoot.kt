package com.iqra.app.data

import android.content.Context
import java.io.File

/**
 * حارس حلقة انهيار الإقلاع: كراش Native (Tilawa/QVP) لا يمسكه
 * runCatching، فالحماية قبل الدخول فيه. علامة تُكتب قبل أي تهيئة
 * Native اختيارية وتُمسح بعد نجاحها؛ لو وُجدت عند الإقلاع فالمرة
 * اللي فاتت ماتت جواها، فنعطّل المحرك الاختياري المرة دي ونمسح
 * كاشه، والتطبيق يفتح على الاحتياطي بدل ما يقفل على طول كل مرة.
 */
object SafeBoot {
  @Volatile var qvpDisabled: Boolean = false
    private set
  @Volatile var tilawaNeedsRecheck: Boolean = false
    private set

  private fun marker(context: Context, name: String) =
    File(context.filesDir, "safeboot_$name.marker")

  fun install(context: Context) {
    val app = context.applicationContext
    runCatching {
      if (marker(app, "qvp").exists()) {
        qvpDisabled = true
        marker(app, "qvp").delete()
        File(app.filesDir, "qvp-v0.8.0-noalif-1.0.22").deleteRecursively()
      }
      if (marker(app, "tilawa").exists()) {
        tilawaNeedsRecheck = true
        marker(app, "tilawa").delete()
      }
    }
    // سجل انهيار محلي صامت (بلا أي منبثق): آخر stacktrace يتحفظ
    // لتشخيص لاحق، وبعدها المعالج الافتراضي يكمل كما هو.
    runCatching {
      val prev = Thread.getDefaultUncaughtExceptionHandler()
      Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        runCatching {
          File(app.filesDir, "last_crash.txt").writeText(
            thread.name + "\n" + error.stackTraceToString().take(8000)
          )
        }
        prev?.uncaughtException(thread, error)
      }
    }
  }

  fun clearTilawaRecheck() { tilawaNeedsRecheck = false }

  fun beginNative(context: Context, name: String) {
    runCatching { marker(context.applicationContext, name).writeText("1") }
  }

  fun endNative(context: Context, name: String) {
    runCatching { marker(context.applicationContext, name).delete() }
  }
}
