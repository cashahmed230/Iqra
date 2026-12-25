package com.iqra.app.ui

import androidx.compose.ui.graphics.Color

/** محاكاة كاش بناء صفحة المصحف (1.0.72): بناء مرة لكل مفتاح. */
object PageBuildCacheSimulation {
  private var checks = 0
  private fun check(condition: Boolean, name: String) {
    checks++
    check(condition) { "FAILED: $name" }
  }

  @JvmStatic
  fun main(args: Array<String>) {
    var builds = 0
    val key = "sim-${System.nanoTime()}"
    val first = cachedPageBuild(key) {
      builds++
      PageBuild(
        listOf(
          PageRun("بسم ", Color.Black, 1f, 1, 1, 1),
          PageRun("الله ", Color.Red, 1f, 1, 1, 2),
          PageRun("﴿١﴾ ", Color.Blue, 0.72f, 1, 1, -1, true),
        ),
      )
    }
    val second = cachedPageBuild(key) {
      builds++
      PageBuild(emptyList())
    }
    check(builds == 1, "build once per page/theme key")
    check(first === second, "same cached instance")
    check(first.plainLength == "بسم الله ﴿١﴾ ".length, "plain length")
    check(first.runs[1].refIdx == 2, "word metadata kept")
    val other = cachedPageBuild("$key-dark") {
      builds++
      PageBuild(emptyList())
    }
    check(builds == 2 && other !== first, "theme key separate")
    println("PageBuildCacheSimulation OK: $checks checks")
  }
}
