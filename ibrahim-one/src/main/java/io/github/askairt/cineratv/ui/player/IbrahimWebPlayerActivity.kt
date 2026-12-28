package io.github.askairt.cineratv.ui.player

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat

/**
 * Fallback for a provider page that does not expose a direct stream URL.
 * Uses the site's ordinary browser player and does not bypass DRM, login,
 * bot checks, or the site's own access and embedding restrictions.
 */
class IbrahimWebPlayerActivity : ComponentActivity() {
  companion object {
    const val EXTRA_URL = "ibrahim.web.url"
    const val EXTRA_TITLE = "ibrahim.web.title"
  }

  private var customView: View? = null
  private var customViewCallback: WebChromeClient.CustomViewCallback? = null
  private lateinit var webView: WebView
  private lateinit var root: FrameLayout

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    window.statusBarColor = Color.BLACK
    window.navigationBarColor = Color.BLACK
    WindowCompat.setDecorFitsSystemWindows(window, false)

    val url = intent.getStringExtra(EXTRA_URL).orEmpty()
    if (!url.startsWith("https://") && !url.startsWith("http://")) {
      finish()
      return
    }

    root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
    webView = WebView(this)
    webView.settings.apply {
      javaScriptEnabled = true
      domStorageEnabled = true
      mediaPlaybackRequiresUserGesture = false
      mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
      loadsImagesAutomatically = true
      javaScriptCanOpenWindowsAutomatically = false
      setSupportMultipleWindows(false)
      useWideViewPort = true
      loadWithOverviewMode = true
    }
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
    webView.webViewClient = object : WebViewClient() {
      override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = false
    }
    webView.webChromeClient = object : WebChromeClient() {
      override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
        if (customView != null) {
          callback?.onCustomViewHidden()
          return
        }
        customView = view
        customViewCallback = callback
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        webView.visibility = View.GONE
      }
      override fun onHideCustomView() {
        customView?.let { root.removeView(it) }
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        webView.visibility = View.VISIBLE
      }
    }

    root.addView(webView, FrameLayout.LayoutParams(-1, -1))
    val header = TextView(this).apply {
      text = "‹   " + intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "مشغل الموقع" }
      textSize = 15f
      setTextColor(Color.WHITE)
      gravity = Gravity.CENTER_VERTICAL
      setPadding(dp(16), dp(7), dp(16), dp(7))
      setBackgroundColor(0x99000000.toInt())
      setOnClickListener { finish() }
    }
    root.addView(header, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48), Gravity.TOP))
    setContentView(root)
    webView.loadUrl(url)
  }

  @Suppress("DEPRECATION")
  override fun onBackPressed() {
    if (customView != null) {
      customViewCallback?.onCustomViewHidden()
      customView?.let { root.removeView(it) }
      customView = null
      customViewCallback = null
      webView.visibility = View.VISIBLE
    } else if (::webView.isInitialized && webView.canGoBack()) {
      webView.goBack()
    } else {
      super.onBackPressed()
    }
  }

  override fun onDestroy() {
    if (::webView.isInitialized) {
      webView.stopLoading()
      webView.webChromeClient = null
      webView.destroy()
    }
    super.onDestroy()
  }

  private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
