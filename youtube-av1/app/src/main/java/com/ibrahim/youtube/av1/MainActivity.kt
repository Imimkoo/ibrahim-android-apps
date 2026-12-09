package com.ibrahim.youtube.av1

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import java.io.File

/**
 * A deliberately minimal YouTube shell. The only job of this app is to run
 * YouTube inside GeckoView with Gecko's bundled dav1d AV1 software decoder.
 */
class MainActivity : Activity() {
    private lateinit var geckoView: GeckoView
    private lateinit var session: GeckoSession
    private lateinit var runtime: GeckoRuntime
    private var sessionStarted = false

    companion object {
        private const val TAG = "IbrahimAV1"
        private const val HOME_URL = "https://m.youtube.com/"
        private const val EXTENSION_ID = "ibrahim-youtube-av1@local"
        private const val EXTENSION_URI = "resource://android/assets/youtube-av1/"
        @Volatile private var sharedRuntime: GeckoRuntime? = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE

        geckoView = GeckoView(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(geckoView, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        })
        initialiseGecko()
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
                        .consoleOutput(true)
                        .build()
                ).also { sharedRuntime = it }
            }

            Log.i(TAG, "GeckoView ready; AV1 enabled; dav1d software decoder requested")
            runtime.webExtensionController
                .ensureBuiltIn(EXTENSION_URI, EXTENSION_ID)
                .accept(
                    { _: WebExtension? ->
                        Log.i(TAG, "AV1 preference extension installed before YouTube navigation")
                        openYouTube()
                    },
                    { error: Throwable? ->
                        Log.e(TAG, "AV1 extension installation failed", error)
                        runOnUiThread {
                            Toast.makeText(this, "تعذر تفعيل أولوية AV1: ${error?.message}", Toast.LENGTH_LONG).show()
                        }
                        openYouTube()
                    }
                )
        } catch (error: Throwable) {
            Log.e(TAG, "Gecko initialisation failed", error)
            Toast.makeText(this, "فشل تشغيل محرك الفيديو: ${error.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun openYouTube() {
        if (isFinishing || sessionStarted) return
        val settings = GeckoSessionSettings.Builder()
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .usePrivateMode(false)
            .suspendMediaWhenInactive(false)
            .build()
        session = GeckoSession(settings)
        session.setProgressDelegate(object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                Log.i(TAG, "YouTube navigation started")
            }
            override fun onPageStop(session: GeckoSession, success: Boolean) {
                Log.i(TAG, "YouTube page loaded=$success")
            }
        })
        session.open(runtime)
        geckoView.setSession(session)
        session.setActive(true)
        session.setFocused(true)
        sessionStarted = true
        session.loadUri(HOME_URL)
        Log.i(TAG, "Minimal AV1-only YouTube shell opened")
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

    override fun onDestroy() {
        if (::geckoView.isInitialized) geckoView.releaseSession()
        if (::session.isInitialized && session.isOpen) session.close()
        super.onDestroy()
    }
}
