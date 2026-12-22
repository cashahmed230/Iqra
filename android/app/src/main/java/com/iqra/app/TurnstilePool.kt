package com.iqra.app

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * كابتشا Cloudflare Turnstile مخفية تمامًا (أحمد 1.0.25):
 * ما تظهرش قدام المستخدم خالص، وتوكن جديد لكل ريكوست،
 * ومخزون صغير يجهز في الخلفية فلا بطء في الاستخدام.
 * التوكن لمرة واحدة على الخادم وإعادة استخدامه تترفض.
 * بلا sitekey من الخادم النظام نايم ولا يدعي حماية.
 */
object TurnstilePool {
  @Volatile var sitekey: String = ""
  private val queue = ConcurrentLinkedQueue<Pair<String, Long>>()
  private val waiters = ConcurrentLinkedQueue<CompletableDeferred<String?>>()
  @Volatile private var webView: WebView? = null

  fun configure(key: String) {
    if (key.isNotBlank() && key != sitekey) {
      sitekey = key
      queue.clear()
      webView?.post { loadPage() }
    }
  }

  private fun loadPage() {
    val wv = webView ?: return
    if (sitekey.isBlank()) return
    val html = """
      <!DOCTYPE html><html><head>
      <script src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit" async defer></script>
      </head><body><div id="t"></div><script>
      var wid=null;
      function make(){
        if(!window.turnstile){setTimeout(make,300);return;}
        wid=turnstile.render('#t',{sitekey:'$sitekey',size:'invisible',
          callback:function(tok){Android.onToken(tok);},
          'error-callback':function(){setTimeout(reset,1500);},
          'expired-callback':function(){reset();}});
        turnstile.execute(wid);
      }
      function reset(){ if(wid!==null){turnstile.reset(wid);turnstile.execute(wid);} }
      window.nextToken=function(){ reset(); };
      make();
      </script></body></html>
    """.trimIndent()
    wv.loadDataWithBaseURL(
      "https://ahmedhassn5513-iqra.hf.space", html, "text/html", "utf-8", null,
    )
  }

  private fun refill() {
    if (sitekey.isBlank()) return
    if (queue.size < 4) webView?.post {
      webView?.evaluateJavascript("window.nextToken && window.nextToken()", null)
    }
  }

  /** توكن جديد لهذا الريكوست؛ من المخزون فورًا أو انتظار قصير */
  suspend fun nextToken(): String? {
    if (sitekey.isBlank()) return null
    val now = System.currentTimeMillis()
    while (true) {
      val item = queue.poll() ?: break
      if (now - item.second < 240_000) { refill(); return item.first }
    }
    refill()
    val deferred = CompletableDeferred<String?>()
    waiters.add(deferred)
    refill()
    return withTimeoutOrNull(8_000) { deferred.await() }
  }

  @SuppressLint("SetJavaScriptEnabled")
  @Composable
  fun InvisibleHost() {
    AndroidView(
      modifier = Modifier.size(1.dp).alpha(0f),
      factory = { context: Context ->
        WebView(context).apply {
          settings.javaScriptEnabled = true
          settings.domStorageEnabled = true
          addJavascriptInterface(object {
            @JavascriptInterface
            fun onToken(token: String) {
              val waiter = waiters.poll()
              if (waiter != null) waiter.complete(token)
              else queue.add(token to System.currentTimeMillis())
              refill()
            }
          }, "Android")
          webView = this
          loadPage()
        }
      },
    )
  }
}
