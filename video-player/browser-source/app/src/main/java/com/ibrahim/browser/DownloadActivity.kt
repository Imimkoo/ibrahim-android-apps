package com.ibrahim.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import org.json.JSONArray

class DownloadActivity : Activity() {
    private val bg = Color.rgb(11, 20, 27)
    private val surface = Color.rgb(20, 35, 45)
    private val card = Color.rgb(25, 44, 56)
    private val ink = Color.rgb(237, 245, 247)
    private val muted = Color.rgb(155, 176, 188)
    private val accent = Color.rgb(101, 210, 201)
    private val border = Color.rgb(44, 70, 85)
    private lateinit var listHost: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var summary: TextView
    private var filter = "الكل"
    private val handler = Handler(Looper.getMainLooper())
    private val refreshTask = object : Runnable {
        override fun run() {
            renderItems()
            handler.postDelayed(this, 900L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        buildUi()
        renderItems()
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(refreshTask)
        handler.post(refreshTask)
    }

    override fun onPause() {
        handler.removeCallbacks(refreshTask)
        super.onPause()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(16))
            setBackgroundColor(bg)
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val titleBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleBlock.addView(label("مدير التنزيلات", 25f, ink, true))
        titleBlock.addView(label("ملفاتك في مكان واحد، مع استئناف ذكي", 12f, muted, false).apply { setPadding(0, dp(4), 0, 0) })
        heading.addView(titleBlock, LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(button("رجوع", false) { finish() })
        root.addView(heading)

        summary = label("", 12f, muted, false).apply {
            setPadding(dp(13), dp(12), dp(13), dp(12))
            background = rounded(surface, dp(16), border)
        }
        root.addView(summary, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })

        val filters = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, dp(10))
        }
        listOf("الكل", "جارية", "مكتملة", "متوقفة").forEach { value ->
            filters.addView(button(value, filter == value) {
                filter = value
                renderItems()
            }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(6) })
        }
        root.addView(filters)

        scroll = ScrollView(this).apply { isFillViewport = true }
        listHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listHost)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        root.addView(button("＋  تنزيل جديد", true) { showAddTypeDialog() },
            LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(12) })
        setContentView(root)
    }

    private fun renderItems() {
        if (!::listHost.isInitialized) return
        val oldScroll = if (::scroll.isInitialized) scroll.scrollY else 0
        val all = (DownloadStore.all(this) + legacyItems()).distinctBy { it.id }.sortedByDescending { it.createdAt }
        val active = all.count { it.status == "queued" || it.status == "downloading" }
        val done = all.count { it.status == "completed" }
        summary.text = active.toString() + " تنزيل نشط     ·     " + done.toString() + " ملف مكتمل     ·     " + all.size.toString() + " إجمالي"

        val filtered = when (filter) {
            "جارية" -> all.filter { it.status == "queued" || it.status == "downloading" }
            "مكتملة" -> all.filter { it.status == "completed" }
            "متوقفة" -> all.filter { it.status == "paused" || it.status == "failed" }
            else -> all
        }
        listHost.removeAllViews()
        if (filtered.isEmpty()) {
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                setPadding(dp(24), dp(60), dp(24), dp(60))
            }
            empty.addView(label("لا توجد تنزيلات هنا", 18f, ink, true).apply { gravity = android.view.Gravity.CENTER })
            empty.addView(label("أضف رابط ملف مباشر أو نزّل ملفًا من المتصفح", 12f, muted, false).apply {
                gravity = android.view.Gravity.CENTER
                setPadding(0, dp(8), 0, 0)
            })
            listHost.addView(empty)
        } else {
            filtered.forEach { item -> listHost.addView(downloadCard(item), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }) }
        }
        scroll.post { scroll.scrollTo(0, oldScroll) }
    }

    private fun downloadCard(item: DownloadItem): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(12))
            background = rounded(card, dp(18), border)
        }
        val top = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        val icon = label(if (item.status == "completed") "✓" else "↓", 19f, accent, true).apply {
            gravity = android.view.Gravity.CENTER
            background = rounded(surface, dp(12), border)
        }
        top.addView(icon, LinearLayout.LayoutParams(dp(42), dp(42)))
        val nameBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        nameBlock.addView(label(item.name, 14f, ink, true).apply { maxLines = 2 })
        nameBlock.addView(label(statusText(item), 11f, statusColor(item), false).apply { setPadding(0, dp(3), 0, 0) })
        top.addView(nameBlock, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10) })
        box.addView(top)

        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            this.progress = if (item.progress in 0..100) item.progress * 10 else if (item.total > 0L) ((item.downloaded.toDouble() / item.total.toDouble()) * 1000.0).toInt().coerceIn(0, 1000) else 0
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(border)
        }
        box.addView(progress, LinearLayout.LayoutParams(-1, dp(5)).apply { topMargin = dp(13) })

        val detail = when {
            item.status == "completed" -> formatBytes(item.downloaded)
            item.progress in 0..100 -> item.progress.toString() + "%   ·   " + formatSpeed(item.speed)
            item.total > 0L -> formatBytes(item.downloaded) + " / " + formatBytes(item.total) + "   ·   " + formatSpeed(item.speed)
            else -> formatBytes(item.downloaded) + "   ·   " + formatSpeed(item.speed)
        }
        box.addView(label(detail, 11f, muted, false).apply { setPadding(0, dp(7), 0, dp(2)) })
        if (item.error.isNotBlank()) box.addView(label(item.error, 11f, Color.rgb(228, 123, 131), false).apply { setPadding(0, dp(4), 0, dp(6)) })

        val actions = LinearLayout(this).apply { gravity = android.view.Gravity.END; orientation = LinearLayout.HORIZONTAL }
        when {
            item.status == "completed" -> {
                actions.addView(button("فتح", true) { openItem(item) })
                actions.addView(button("مشاركة", false) { shareItem(item) }.apply { setPadding(dp(8), 0, dp(8), 0) })
            }
            item.status == "paused" || item.status == "failed" -> {
                if (item.canResume && item.url.startsWith("http")) actions.addView(button("استئناف", true) { DownloadService.resume(this@DownloadActivity, item.id) })
                actions.addView(button("حذف", false) { deleteItem(item) })
            }
            item.status == "queued" || item.status == "downloading" -> {
                if (item.canResume) actions.addView(button("إيقاف مؤقت", false) { DownloadService.pause(this@DownloadActivity, item.id) })
                actions.addView(button("إلغاء", false) { DownloadService.cancel(this@DownloadActivity, item.id) })
            }
        }
        if (actions.childCount > 0) box.addView(actions, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(8) })
        return box
    }

    private fun showAddTypeDialog() {
        AlertDialog.Builder(this).setTitle("نوع التنزيل")
            .setItems(arrayOf("رابط ملف مباشر", "فيديو من موقع (yt-dlp)")) { _, which ->
                if (which == 0) showAddDialog() else showYtDlpDialog()
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun showYtDlpDialog() {
        val url = EditText(this).apply {
            hint = "رابط صفحة الفيديو"
            textSize = 14f
            setSingleLine(true)
            setTextColor(ink)
            setHintTextColor(muted)
            setSelectAllOnFocus(true)
            backgroundTintList = android.content.res.ColorStateList.valueOf(accent)
        }
        AlertDialog.Builder(this).setTitle("تنزيل فيديو من الموقع")
            .setMessage("سيحاول التطبيق استخراج الفيديو والصوت بأفضل جودة متاحة، مع تفضيل AV1 عند توفره.")
            .setView(url)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("اختيار الجودة") { _, _ ->
                val address = url.text.toString().trim()
                if (address.startsWith("https://") || address.startsWith("http://")) {
                    AlertDialog.Builder(this).setTitle("الجودة المطلوبة")
                        .setItems(arrayOf("أفضل جودة مع تفضيل AV1", "720p — توفير بيانات", "480p — توفير أكبر")) { _, choice ->
                            val mode = when (choice) { 1 -> "720"; 2 -> "480"; else -> "best" }
                            DownloadService.enqueueYtDlp(this, address, mode)
                            filter = "الكل"
                            renderItems()
                        }.show()
                } else {
                    Toast.makeText(this, "اكتب رابطًا يبدأ بـ http أو https", Toast.LENGTH_SHORT).show()
                }
            }.show()
    }

    private fun showAddDialog() {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(4)) }
        val url = EditText(this).apply {
            hint = "https://example.com/video.mp4"
            textSize = 14f
            setSingleLine(true)
            setTextColor(ink)
            setHintTextColor(muted)
            setSelectAllOnFocus(true)
            backgroundTintList = android.content.res.ColorStateList.valueOf(accent)
        }
        val name = EditText(this).apply {
            hint = "اسم الملف (اختياري)"
            textSize = 14f
            setSingleLine(true)
            setTextColor(ink)
            setHintTextColor(muted)
            backgroundTintList = android.content.res.ColorStateList.valueOf(accent)
        }
        form.addView(label("رابط مباشر لملف قابل للتنزيل", 12f, muted, false))
        form.addView(url, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(4) })
        form.addView(name, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(8) })
        val dialog = AlertDialog.Builder(this).setTitle("إضافة تنزيل").setView(form)
            .setNegativeButton("إلغاء", null).setPositiveButton("بدء التنزيل", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val address = url.text.toString().trim()
                if (!address.startsWith("https://") && !address.startsWith("http://")) {
                    Toast.makeText(this, "اكتب رابطًا يبدأ بـ http أو https", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                DownloadService.enqueueUrl(this, address, name.text.toString())
                dialog.dismiss()
                filter = "الكل"
                renderItems()
            }
        }
        dialog.show()
    }

    private fun legacyItems(): List<DownloadItem> {
        val raw = getSharedPreferences("browser_data", MODE_PRIVATE).getString("downloads", "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val row = array.optJSONObject(index) ?: return@mapNotNull null
                DownloadItem(
                    id = "legacy-" + index + "-" + row.optLong("time"),
                    url = "",
                    name = row.optString("name", "ملف"),
                    mime = row.optString("mime", "application/octet-stream"),
                    status = "completed",
                    downloaded = 0L,
                    total = -1L,
                    uri = row.optString("uri"),
                    canResume = false,
                    createdAt = row.optLong("time", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun openItem(item: DownloadItem) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(item.uri), item.mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { Toast.makeText(this, "لا يوجد تطبيق يفتح هذا الملف", Toast.LENGTH_SHORT).show() }
    }

    private fun shareItem(item: DownloadItem) {
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = item.mime
                putExtra(Intent.EXTRA_STREAM, Uri.parse(item.uri))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "مشاركة الملف"))
        }.onFailure { Toast.makeText(this, "تعذرت مشاركة الملف", Toast.LENGTH_SHORT).show() }
    }

    private fun deleteItem(item: DownloadItem) {
        if (item.id.startsWith("legacy-")) {
            Toast.makeText(this, "هذا ملف محفوظ من إصدار سابق؛ احذفه من مدير الملفات", Toast.LENGTH_SHORT).show()
        } else {
            DownloadService.cancel(this, item.id)
        }
        renderItems()
    }

    private fun statusText(item: DownloadItem): String = when (item.status) {
        "queued" -> "في قائمة الانتظار"
        "downloading" -> "جارٍ التنزيل"
        "paused" -> "متوقف مؤقتًا"
        "completed" -> "اكتمل التنزيل"
        "failed" -> "فشل التنزيل"
        else -> item.status
    }

    private fun statusColor(item: DownloadItem): Int = when (item.status) {
        "completed" -> accent
        "failed" -> Color.rgb(228, 123, 131)
        "paused" -> Color.rgb(232, 185, 104)
        else -> muted
    }

    private fun button(text: String, primary: Boolean, action: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            textSize = 11f
            isAllCaps = false
            minWidth = dp(0)
            minHeight = dp(38)
            setPadding(dp(10), 0, dp(10), 0)
            setTextColor(if (primary) Color.rgb(8, 32, 39) else ink)
            background = rounded(if (primary) accent else surface, dp(12), if (primary) accent else border)
            stateListAnimator = null
            setOnClickListener { action() }
        }

    private fun label(text: String, size: Float, color: Int, bold: Boolean): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun rounded(color: Int, radius: Int, stroke: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
            setStroke(dp(1), stroke)
        }

    private fun formatBytes(value: Long): String = when {
        value < 1024L -> value.toString() + " B"
        value < 1024L * 1024L -> String.format(Locale.US, "%.0f KB", value / 1024.0)
        value < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", value / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.2f GB", value / (1024.0 * 1024.0 * 1024.0))
    }

    private fun formatSpeed(value: Long): String = if (value <= 0L) "—" else formatBytes(value) + "/ث"
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}