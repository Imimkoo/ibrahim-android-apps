package com.ibrahim.youtube.av1

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import java.io.File

class MainActivity : Activity() {
    private lateinit var browserView: GeckoView
    private lateinit var toolbar: LinearLayout
    private lateinit var session: GeckoSession
    private lateinit var runtime: GeckoRuntime
    private lateinit var statusText: TextView

    private var canGoBack = false
    private var isVideoFullscreen = false
    private var sessionStarted = false

    companion object {
        private const val TAG = "IbrahimAV1"
        private const val HOME_URL = "https://m.youtube.com/"
        private const val EXTENSION_ID = "ibrahim-youtube-av1@local"
        private const val EXTENSION_URI = "resource://android/assets/youtube-av1/"

        @Volatile
        private var sharedRuntime: GeckoRuntime? = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        window.statusBarColor = Color.rgb(12, 14, 18)
        window.navigationBarColor = Color.BLACK
        buildInterface()

        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE

        initialiseGecko()
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }

        toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(5), dp(8), dp(5))
            setBackgroundColor(Color.rgb(15, 18, 23))
        }

        val backButton = makeButton("‹", "رجوع") {
            if (canGoBack && ::session.isInitialized) session.goBack() else finish()
        }
        val homeButton = makeButton("⌂", "الرئيسية") {
            if (::session.isInitialized) session.loadUri(HOME_URL)
        }
        val reloadButton = makeButton("↻", "إعادة التحميل") {
            if (::session.isInitialized) session.reload()
        }

        statusText = TextView(this).apply {
            text = "Ibrahim  •  AV1 PRIORITY"
            textSize = 11f
            setTextColor(Color.rgb(177, 190, 204))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(7), 0, dp(5), 0)
        }

        val av1Button = makeButton("AV1", "معلومات AV1") {
            AlertDialog.Builder(this)
                .setTitle("Ibrahim YouTube AV1")
                .setMessage(
                    "تفضيل AV1 الدائم مفعّل داخل YouTube.\n\n" +
                    "محرك GeckoView مهيأ لفك AV1 برمجيًا عبر dav1d. ويُعطى AV1 أولوية أعلى في تقييم الترميزات.\n\n" +
                    "مهم: تفضيل الترميز لا يجعل فك AV1 البرمجي موفرًا للبطارية فعليًا؛ قد يزيد استهلاك المعالج. " +
                    "لو ظهر تقطيع، قلّل الجودة إلى 480p أو 720p."
                )
                .setPositiveButton("تمام", null)
                .show()
        }

        toolbar.addView(backButton, buttonLayoutParams())
        toolbar.addView(homeButton, buttonLayoutParams())
        toolbar.addView(reloadButton, buttonLayoutParams())
        toolbar.addView(statusText, LinearLayout.LayoutParams(0, dp(42), 1f))
        toolbar.addView(av1Button, buttonLayoutParams())

        browserView = GeckoView(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        root.addView(toolbar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
        ))
        root.addView(browserView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
    }

    private fun initialiseGecko() {
        try {
            val configFile = File(filesDir, "geckoview-av1.yaml")
            assets.open("geckoview.yaml").use { input ->
                configFile.outputStream().use { output -> input.copyTo(output) }
            }

            runtime = sharedRuntime ?: synchronized(MainActivity::class.java) {
                sharedRuntime ?: GeckoRuntime.create(
                    applicationContext,
                    GeckoRuntimeSettings.Builder()
                        .configFilePath(configFile.absolutePath)
                        .consoleOutput(false)
                        .build()
                ).also { sharedRuntime = it }
            }

            Log.i(TAG, "Gecko runtime created; dav1d AV1 preferences configured")

            runtime.webExtensionController
                .ensureBuiltIn(EXTENSION_URI, EXTENSION_ID)
                .accept(
                    { _: WebExtension? ->
                        Log.i(TAG, "Built-in AV1 priority extension ready")
                        openYouTubeSession()
                    },
                    { error: Throwable? ->
                        Log.e(TAG, "AV1 preference extension installation failed", error)
                        runOnUiThread {
                            Toast.makeText(
                                this,
                                "تعذر تثبيت طبقة تفضيل AV1؛ سيظل محرك Gecko متاحًا.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        openYouTubeSession()
                    }
                )
        } catch (error: Throwable) {
            Log.e(TAG, "Gecko initialisation failed", error)
            Toast.makeText(
                this,
                "تعذر تشغيل محرك الفيديو: ${error.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun openYouTubeSession() {
        if (isFinishing || sessionStarted) return

        val settings = GeckoSessionSettings.Builder()
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .usePrivateMode(false)
            .suspendMediaWhenInactive(false)
            .build()

        session = GeckoSession(settings)

        session.setContentDelegate(object : GeckoSession.ContentDelegate {
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                runOnUiThread { setVideoFullscreen(fullScreen) }
            }

            override fun onTitleChange(session: GeckoSession, title: String) {
                runOnUiThread {
                    statusText.text = title.takeIf { it.isNotBlank() }
                        ?: "Ibrahim  •  AV1 PRIORITY"
                }
            }
        })

        session.setNavigationDelegate(object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, value: Boolean) {
                canGoBack = value
            }
        })

        session.setProgressDelegate(object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                runOnUiThread {
                    if (!isVideoFullscreen) statusText.text = "جارٍ تحميل YouTube…"
                }
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                runOnUiThread {
                    if (!isVideoFullscreen) {
                        statusText.text = if (success) {
                            "YouTube  •  AV1 PRIORITY"
                        } else {
                            "تعذّر تحميل الصفحة"
                        }
                    }
                }
            }
        })

        session.open(runtime)
        browserView.setSession(session)
        session.setActive(true)
        session.setFocused(true)
        sessionStarted = true
        session.loadUri(HOME_URL)
        Log.i(TAG, "YouTube session opened with mobile GeckoView")
    }

    private fun setVideoFullscreen(enabled: Boolean) {
        isVideoFullscreen = enabled
        toolbar.visibility = if (enabled) View.GONE else View.VISIBLE

        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (enabled) {
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        } else {
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && isVideoFullscreen) setVideoFullscreen(true)
    }

    override fun onResume() {
        super.onResume()
        if (sessionStarted && ::session.isInitialized && session.isOpen) {
            session.setActive(true)
            session.setFocused(true)
        }
    }

    override fun onPause() {
        if (sessionStarted && ::session.isInitialized && session.isOpen) {
            session.setFocused(false)
        }
        super.onPause()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when {
            isVideoFullscreen -> setVideoFullscreen(false)
            canGoBack && ::session.isInitialized -> session.goBack()
            else -> super.onBackPressed()
        }
    }

    override fun onDestroy() {
        if (::browserView.isInitialized) browserView.releaseSession()
        if (::session.isInitialized && session.isOpen) session.close()
        super.onDestroy()
    }

    private fun makeButton(label: String, description: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            contentDescription = description
            textSize = if (label == "AV1") 13f else 22f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(if (label == "AV1") Color.rgb(115, 224, 164) else Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.rgb(31, 36, 44))
                cornerRadius = dp(9).toFloat()
            }
            setOnClickListener { onClick() }
        }
    }

    private fun buttonLayoutParams() = LinearLayout.LayoutParams(dp(42), dp(42)).apply {
        marginStart = dp(3)
        marginEnd = dp(3)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
