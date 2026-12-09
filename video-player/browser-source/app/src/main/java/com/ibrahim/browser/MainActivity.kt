package com.ibrahim.browser

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.content.Intent
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.net.URLDecoder
import java.util.concurrent.Executors

class MainActivity : Activity(), BrowserScriptApi.Host {
    private data class BrowserTab(val session: GeckoSession, var url: String = "about:blank", var title: String = "صفحة جديدة", var canGoBack: Boolean = false, var canGoForward: Boolean = false)
    companion object { private var runtime: GeckoRuntime? = null }
    private val bg = Color.rgb(11, 20, 27)
    private val dark = Color.rgb(237, 245, 247)
    private val muted = Color.rgb(155, 176, 188)
    private val blue = Color.rgb(101, 210, 201)
    private lateinit var address: EditText
    private lateinit var toolbar: LinearLayout
    private lateinit var tabsBar: LinearLayout
    private lateinit var page: GeckoView
    private lateinit var scriptApi: BrowserScriptApi
    private lateinit var scriptManager: BrowserScriptManager
    private val tabs = mutableListOf<BrowserTab>()
    private val downloadExecutor = Executors.newSingleThreadExecutor()
    private var activeIndex = -1
    private val store by lazy { getSharedPreferences("browser_data", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 9001)
        }
        buildUi()
        scriptApi = BrowserScriptApi(this)
        scriptManager = BrowserScriptManager(this, scriptApi) { activeTab()?.session?.reload() }
        scriptManager.loadAll()
        val engine = runtime ?: GeckoRuntime.create(this).also { runtime = it }
        engine.webExtensionController.ensureBuiltIn(
            "resource://android/assets/ibrahim_extension/",
            "ibrahim-extension@example.com"
        ).accept(
            { extension ->
                extension?.setMessageDelegate(object : WebExtension.MessageDelegate {
                    override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
                        if (nativeApp != "browser" || message !is JSONObject || message.optString("type") != "ibrahim:get-scripts") return null
                        return GeckoResult.fromValue<Any>(scriptManager.pageScriptsFor(message.optString("url")))
                    }
                }, "browser")
                openTab("https://www.google.com")
            },
            { error ->
                android.util.Log.e("IbrahimBrowser", "Extension install failed", error)
                openTab("https://www.google.com")
            }
        )
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(8, 8, 8, 8); setBackgroundColor(Color.rgb(20, 35, 45))
        }
        top.addView(makeButton("‹", false) { activeTab()?.session?.goBack() })
        top.addView(makeButton("›", false) { activeTab()?.session?.goForward() })
        address = EditText(this).apply {
            hint = "ابحث أو اكتب عنوان الموقع"; textSize = 14f; setSingleLine(true)
            setTextColor(dark); setHintTextColor(muted)
            backgroundTintList = ColorStateList.valueOf(Color.rgb(44, 70, 85))
            imeOptions = EditorInfo.IME_ACTION_GO; setPadding(12, 4, 12, 4)
            setSelectAllOnFocus(true)
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_GO || action == EditorInfo.IME_ACTION_DONE) { navigate(text.toString()); true } else false
            }
        }
        top.addView(address, LinearLayout.LayoutParams(0, 44, 1f).apply { setMargins(5, 0, 5, 0) })
        top.addView(makeButton("↻", false) { activeTab()?.session?.reload() })
        top.addView(makeButton("⇩", true) { showDownloads() })
        top.addView(makeButton("⋮", true) { showBrowserMenu() })
        val tabsHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(Color.rgb(20, 35, 45)); setPadding(8, 0, 8, 6) }
        val tabsScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        tabsBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tabsScroll.addView(tabsBar)
        tabsHeader.addView(tabsScroll, LinearLayout.LayoutParams(0, 42, 1f))
        tabsHeader.addView(makeButton("+", true) { openTab("https://www.google.com") })
        toolbar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(8, 2, 8, 6); setBackgroundColor(Color.rgb(20, 35, 45)) }
        page = GeckoView(this)
        root.addView(top)
        root.addView(tabsHeader)
        root.addView(toolbar)
        root.addView(View(this).apply { setBackgroundColor(Color.rgb(44, 70, 85)) }, LinearLayout.LayoutParams(-1, 1))
        root.addView(page, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun makeButton(label: String, primary: Boolean, action: () -> Unit): Button =
        Button(this).apply {
            text = label; textSize = if (label.length == 1) 21f else 15f; isAllCaps = false
            minWidth = 40; minHeight = 42; setPadding(3, 0, 3, 0)
            setTextColor(if (primary) Color.rgb(8, 32, 39) else dark)
            backgroundTintList = ColorStateList.valueOf(if (primary) blue else Color.rgb(33, 52, 64))
            stateListAnimator = null; setOnClickListener { action() }
        }

    private fun activeTab(): BrowserTab? = tabs.getOrNull(activeIndex)

    private fun openTab(url: String) { createTab(url, true) }

    private fun createTab(url: String, shouldLoad: Boolean): GeckoSession? {
        val engine = runtime ?: return null
        val session = GeckoSession()
        val tab = BrowserTab(session, url)
        tabs.add(tab)
        session.open(engine)
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { tabs.firstOrNull { it.session === session }?.canGoBack = canGoBack }
            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { tabs.firstOrNull { it.session === session }?.canGoForward = canGoForward }
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                return createTab(uri, false)?.let { GeckoResult.fromValue(it) }
            }
            override fun onLocationChange(session: GeckoSession, url: String?, perms: List<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
                val current = tabs.firstOrNull { it.session === session } ?: return
                if (!url.isNullOrBlank()) {
                    current.url = url
                    addHistory(current.title, url)
                    if (activeTab() === current) address.setText(url)
                    refreshTabs()
                }
            }
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                val current = tabs.firstOrNull { it.session === session } ?: return
                current.title = title?.takeIf { it.isNotBlank() } ?: current.url
                refreshTabs()
            }
            override fun onExternalResponse(session: GeckoSession, response: WebResponse) { saveDownload(response) }
            override fun onCloseRequest(session: GeckoSession) {
                val index = tabs.indexOfFirst { it.session === session }
                if (index >= 0) closeTab(index)
            }
        }
        switchTab(tabs.lastIndex)
        if (shouldLoad && url.isNotBlank()) session.loadUri(url)
        return session
    }

    private fun switchTab(index: Int) {
        if (index !in tabs.indices) return
        if (activeIndex != index) {
            if (activeIndex >= 0) page.releaseSession()
            activeIndex = index
            page.setSession(tabs[index].session)
        }
        address.setText(tabs[index].url.takeUnless { it == "about:blank" } ?: "")
        refreshTabs()
        scriptApi.reset()
        scriptManager.loadAll()
    }

    private fun closeTab(index: Int) {
        if (index !in tabs.indices) return
        val wasActive = index == activeIndex
        val closing = tabs.removeAt(index)
        if (wasActive) page.releaseSession()
        closing.session.close()
        if (tabs.isEmpty()) { activeIndex = -1; openTab("https://www.google.com"); return }
        activeIndex = -1
        switchTab((index - 1).coerceAtLeast(0).coerceAtMost(tabs.lastIndex))
    }

    private fun refreshTabs() {
        if (!::tabsBar.isInitialized) return
        tabsBar.removeAllViews()
        tabs.forEachIndexed { index, tab ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(9, 0, 5, 0)
                setBackgroundColor(if (index == activeIndex) Color.rgb(35, 65, 72) else Color.rgb(20, 35, 45))
            }
            val title = TextView(this).apply {
                text = (tab.title.ifBlank { "صفحة جديدة" }).take(17)
                textSize = 12f; setTextColor(dark); maxWidth = 150
                setOnClickListener { switchTab(index) }
            }
            val close = TextView(this).apply {
                text = " × "; textSize = 17f; setTextColor(muted)
                setOnClickListener { closeTab(index) }
            }
            item.addView(title); item.addView(close)
            tabsBar.addView(item, LinearLayout.LayoutParams(-2, 34).apply { setMargins(0, 0, 6, 0) })
        }
    }

    private fun navigate(raw: String) {
        val value = raw.trim()
        if (value.isEmpty()) return
        val url = when {
            value.startsWith("https://") || value.startsWith("http://") -> value
            value.contains(".") && !value.contains(" ") -> "https://$value"
            else -> "https://www.google.com/search?q=" + java.net.URLEncoder.encode(value, "UTF-8")
        }
        activeTab()?.session?.loadUri(url)
    }

    private fun addHistory(title: String, url: String) {
        if (!url.startsWith("http")) return
        val list = readList("history")
        if (list.optJSONObject(0)?.optString("url") != url) {
            list.put(0, JSONObject().put("title", title).put("url", url).put("time", System.currentTimeMillis()))
            while (list.length() > 500) list.remove(list.length() - 1)
            store.edit().putString("history", list.toString()).apply()
        }
    }

    private fun readList(key: String): JSONArray = runCatching { JSONArray(store.getString(key, "[]")) }.getOrDefault(JSONArray())

    private fun addBookmark() {
        val tab = activeTab() ?: return
        if (!tab.url.startsWith("http")) return
        val list = readList("bookmarks")
        if ((0 until list.length()).any { list.optJSONObject(it)?.optString("url") == tab.url }) {
            android.widget.Toast.makeText(this, "الموقع محفوظ بالفعل", android.widget.Toast.LENGTH_SHORT).show(); return
        }
        list.put(JSONObject().put("title", tab.title).put("url", tab.url))
        store.edit().putString("bookmarks", list.toString()).apply()
        android.widget.Toast.makeText(this, "تمت إضافة المفضلة", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun showSavedPages(key: String, heading: String) {
        val list = readList(key)
        val labels = (0 until list.length()).map { i ->
            val item = list.optJSONObject(i) ?: JSONObject()
            (item.optString("title").ifBlank { item.optString("url") }) + "\\n" + item.optString("url")
        }.toTypedArray()
        if (labels.isEmpty()) {
            AlertDialog.Builder(this).setTitle(heading).setMessage("لا توجد عناصر بعد").setPositiveButton("إغلاق", null).show(); return
        }
        AlertDialog.Builder(this).setTitle(heading).setItems(labels) { _, which ->
            val url = list.optJSONObject(which)?.optString("url") ?: return@setItems
            openTab(url)
        }.setNegativeButton("إغلاق", null).show()
    }


    private fun saveDownload(response: WebResponse) {
        val body = response.body
        if (body == null) {
            showMessage("تعذر تنزيل الملف: لا يوجد محتوى للاستجابة")
            return
        }
        val disposition = response.headers.entries.firstOrNull { it.key.equals("content-disposition", true) }?.value.orEmpty()
        val encodedName = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(disposition)?.groupValues?.get(1)
        val plainName = Regex("filename=\"?([^\";]+)", RegexOption.IGNORE_CASE).find(disposition)?.groupValues?.get(1)
        val rawName = runCatching { encodedName?.let { URLDecoder.decode(it, "UTF-8") } }.getOrNull()
            ?: plainName ?: Uri.parse(response.uri).lastPathSegment ?: "download"
        val filename = rawName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120).ifBlank { "download" }
        val mime = response.headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value?.substringBefore(";")
            ?: "application/octet-stream"
        val total = response.headers.entries.firstOrNull { it.key.equals("content-length", true) }?.value?.toLongOrNull() ?: -1L
        DownloadService.enqueueStream(this, response.uri, filename, mime, body, total)
        showMessage("أُضيف إلى مدير التنزيلات: $filename")
    }

    private fun playCurrentPageInMpv() {
        val pageUrl = activeTab()?.url.orEmpty()
        if (!pageUrl.startsWith("http://") && !pageUrl.startsWith("https://")) {
            showMessage("افتح صفحة الفيديو أولاً")
            return
        }
        showMessage("جاري استخراج رابط التشغيل واختيار AV1 إن توفر...")
        downloadExecutor.execute {
            try {
                YoutubeDL.getInstance().init(applicationContext)
                FFmpeg.getInstance().init(applicationContext)
                val request = YoutubeDLRequest(pageUrl)
                request.addOption("-f", "best")
                request.addOption("-S", "vcodec:av01,res,br")
                val info = YoutubeDL.getInstance().getInfo(request)
                val streamUrl = info.url
                if (streamUrl.isNullOrBlank()) throw IllegalStateException("الموقع لم يوفر رابط تشغيل مباشر")
                runOnUiThread {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(streamUrl))
                        .setClassName(this, "is.xyz.mpv.MPVActivity")
                    if (intent.resolveActivity(packageManager) != null) startActivity(intent)
                    else showMessage("مشغل MPV غير متاح في هذه النسخة")
                }
            } catch (error: Exception) {
                showMessage("تعذر تجهيز الفيديو: " + (error.message ?: "خطأ غير معروف"))
            }
        }
    }

    private fun showDownloads() {
        startActivity(Intent(this, DownloadActivity::class.java))
    }

    private fun showBrowserMenu() {
        val options = arrayOf("تبويب جديد", "المفضلة", "السجل", "مدير التنزيلات", "تنزيل فيديو من الصفحة الحالية", "تشغيل الفيديو في MPV مع تفضيل AV1", "إضافة الصفحة للمفضلة", "إدارة السكربتات", "إعادة تحميل الصفحة")
        AlertDialog.Builder(this).setTitle("إبراهيم").setItems(options) { _, which ->
            when (which) {
                0 -> openTab("https://www.google.com")
                1 -> showSavedPages("bookmarks", "المفضلة")
                2 -> showSavedPages("history", "السجل")
                3 -> showDownloads()
                4 -> {
                    val url = activeTab()?.url.orEmpty()
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        DownloadService.enqueueYtDlp(this, url, "best")
                        showMessage("أُضيف الفيديو إلى قائمة التنزيلات")
                    } else showMessage("افتح صفحة الفيديو أولاً")
                }
                5 -> playCurrentPageInMpv()
                6 -> addBookmark()
                7 -> scriptManager.showManager(this)
                8 -> activeTab()?.session?.reload()
            }
        }.show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == BrowserScriptManager.IMPORT_REQUEST && resultCode == Activity.RESULT_OK) {
            scriptManager.importScript(this, data?.data)
            scriptManager.showManager(this)
        }
    }

    override fun addToolbarButton(id: String, title: String, actionName: String) {
        runOnUiThread {
            if (toolbar.findViewWithTag<View>(id) != null) return@runOnUiThread
            toolbar.addView(makeButton(title, false) { scriptApi.invokeAction(actionName) }.apply { tag = id })
        }
    }
    override fun clearScriptToolbar() { runOnUiThread { toolbar.removeAllViews() } }
    override fun showMessage(message: String) { runOnUiThread { android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show() } }

    override fun onBackPressed() {
        val tab = activeTab()
        if (tab?.canGoBack == true) tab.session.goBack() else if (tabs.size > 1) closeTab(activeIndex) else super.onBackPressed()
    }

    override fun onDestroy() {
        if (::page.isInitialized) page.releaseSession()
        tabs.forEach { runCatching { it.session.close() } }
        tabs.clear()
        super.onDestroy()
    }
}
