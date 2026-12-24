package com.ibrahim.vpn

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.io.ByteArrayInputStream
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var backend: GoBackend
    private lateinit var profileStore: ProfileStore
    private lateinit var countrySpinner: Spinner
    private lateinit var statusText: TextView
    private lateinit var detailText: TextView
    private lateinit var connectButton: Button
    private lateinit var importButton: Button

    private var pendingProfile: String? = null
    private var busy = false
    private var connected = false

    private val countries = listOf(
        Country("US", "🇺🇸  الولايات المتحدة"),
        Country("GB", "🇬🇧  بريطانيا"),
        Country("DE", "🇩🇪  ألمانيا"),
        Country("NL", "🇳🇱  هولندا"),
        Country("FR", "🇫🇷  فرنسا"),
        Country("CA", "🇨🇦  كندا"),
        Country("CH", "🇨🇭  سويسرا"),
        Country("JP", "🇯🇵  اليابان")
    )

    private val tunnel = object : Tunnel {
        override fun getName(): String = "IbrahimVPN"
        override fun onStateChange(newState: Tunnel.State) {
            runOnUiThread {
                connected = newState == Tunnel.State.UP
                if (!isFinishing) renderStatus()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backend = GoBackend(applicationContext)
        profileStore = ProfileStore(applicationContext)
        buildScreen()
        renderStatus()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(24), dp(22), dp(20))
            setBackgroundColor(Color.rgb(9, 16, 20))
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(text("IBRAHIM VPN", 20f, Color.WHITE, true), LinearLayout.LayoutParams(0, dp(42), 1f))
        header.addView(Button(this).apply {
            text = "⋮"
            textSize = 24f
            setTextColor(Color.WHITE)
            background = rounded(Color.rgb(25, 39, 43), 14)
            setOnClickListener { showServerMenu() }
        }, LinearLayout.LayoutParams(dp(48), dp(44)))
        root.addView(header)

        val subtitle = text("اتصال بسيط. حماية تعمل في الخلفية.", 13f, Color.rgb(153, 173, 174), false)
        subtitle.setPadding(0, dp(4), 0, dp(20))
        root.addView(subtitle)

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = rounded(Color.rgb(17, 30, 34), 26, Color.rgb(35, 57, 58))
            setPadding(dp(18), dp(24), dp(18), dp(22))
        }
        statusText = text("غير متصل", 23f, Color.WHITE, true).apply { gravity = Gravity.CENTER }
        detailText = text("اختر الدولة ثم اضغط اتصال", 13f, Color.rgb(157, 177, 177), false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(9), 0, dp(20))
        }
        connectButton = Button(this).apply {
            text = "تشغيل VPN"
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.rgb(5, 26, 22))
            background = rounded(Color.rgb(54, 215, 158), 22)
            setOnClickListener { toggleConnection() }
        }
        statusCard.addView(statusText)
        statusCard.addView(detailText)
        statusCard.addView(connectButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)))
        root.addView(statusCard)

        val countryTitle = text("موقع الاتصال", 14f, Color.WHITE, true)
        countryTitle.setPadding(dp(2), dp(24), 0, dp(9))
        root.addView(countryTitle)

        countrySpinner = Spinner(this).apply {
            background = rounded(Color.rgb(20, 34, 38), 16, Color.rgb(49, 69, 72))
            val adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, countries.map { it.label })
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            this.adapter = adapter
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                override fun onItemSelected(parent: AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                    renderStatus()
                }
            }
        }
        root.addView(countrySpinner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)))

        importButton = Button(this).apply {
            text = "إدارة الخوادم"
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.rgb(214, 233, 229))
            background = rounded(Color.rgb(27, 43, 47), 16, Color.rgb(49, 69, 72))
            setOnClickListener { showServerMenu() }
        }
        val importParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50))
        importParams.topMargin = dp(12)
        root.addView(importButton, importParams)

        val footer = text(
            "لا توجد إعلانات أو أدوات تتبّع داخل التطبيق. ملفات الاتصال تُحفظ مشفّرة على الجهاز.",
            12f,
            Color.rgb(119, 143, 145),
            false
        ).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(20), dp(8), 0)
        }
        root.addView(footer)

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        })
    }

    private fun toggleConnection() {
        if (busy) return
        if (connected) {
            disconnect()
            return
        }

        val country = countries[countrySpinner.selectedItemPosition]
        val profile = try {
            profileStore.readProfile(country.code)
        } catch (e: Exception) {
            showMessage("تعذر فتح ملف الخادم المحفوظ. احذفه وأعد استيراده.")
            null
        }

        if (profile.isNullOrBlank()) {
            showMessage("لا يوجد خادم مُعدّ لهذه الدولة بعد. من «إدارة الخوادم» أضف ملف WireGuard موثوقًا لهذه الدولة. بعد الإضافة سيكون الاتصال بزر واحد.")
            return
        }

        val permissionIntent = VpnService.prepare(this)
        if (permissionIntent != null) {
            pendingProfile = profile
            startActivityForResult(permissionIntent, REQUEST_VPN_PERMISSION)
        } else {
            connect(profile)
        }
    }

    @Deprecated("Legacy callback retained for compatibility with Android VPN consent and document picker.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQUEST_VPN_PERMISSION -> {
                val config = pendingProfile
                pendingProfile = null
                if (resultCode == RESULT_OK && config != null) connect(config)
                else showMessage("لم يتم منح إذن إنشاء اتصال VPN.")
            }
            REQUEST_IMPORT_PROFILE -> {
                if (resultCode == RESULT_OK && data?.data != null) importProfile(data.data!!)
            }
        }
    }

    private fun connect(profileText: String) {
        setBusy(true, "جارٍ إنشاء النفق المشفّر…")
        worker.execute {
            try {
                val config = parseAndValidate(profileText)
                backend.setState(tunnel, Tunnel.State.UP, config)
                runOnUiThread {
                    busy = false
                    connected = true
                    renderStatus()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    busy = false
                    connected = false
                    renderStatus()
                    showMessage("تعذّر الاتصال: ${safeError(e)}")
                }
            }
        }
    }

    private fun disconnect() {
        setBusy(true, "جارٍ فصل الاتصال…")
        worker.execute {
            try {
                backend.setState(tunnel, Tunnel.State.DOWN, null)
                runOnUiThread {
                    busy = false
                    connected = false
                    renderStatus()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    busy = false
                    renderStatus()
                    showMessage("تعذّر فصل الاتصال: ${safeError(e)}")
                }
            }
        }
    }

    private fun showServerMenu() {
        val options = arrayOf("إضافة ملف خادم للدولة المختارة", "حذف ملف خادم الدولة المختارة", "اختبار حالة VPN في Android")
        AlertDialog.Builder(this)
            .setTitle("إدارة الخوادم")
            .setItems(options) { _, which ->
                val country = countries[countrySpinner.selectedItemPosition]
                when (which) {
                    0 -> {
                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/plain", "application/octet-stream"))
                        }
                        startActivityForResult(intent, REQUEST_IMPORT_PROFILE)
                    }
                    1 -> {
                        profileStore.removeProfile(country.code)
                        showMessage("حُذف ملف ${country.label}.")
                    }
                    2 -> {
                        val active = try { backend.getRunningTunnelNames().contains(tunnel.name) } catch (_: Exception) { false }
                        showMessage(if (active) "WireGuard يعمل حاليًا." else "لا يوجد نفق WireGuard نشط.")
                    }
                }
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun importProfile(uri: android.net.Uri) {
        val selectedCode = countries[countrySpinner.selectedItemPosition].code
        val selectedLabel = countries[countrySpinner.selectedItemPosition].label
        setBusy(true, "جارٍ فحص ملف الخادم…")
        worker.execute {
            try {
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalArgumentException("تعذر قراءة الملف")
                require(bytes.size <= MAX_PROFILE_BYTES) { "حجم ملف الإعداد أكبر من 64 كيلوبايت" }
                val text = String(bytes, Charsets.UTF_8)
                parseAndValidate(text)
                profileStore.saveProfile(selectedCode, text)
                runOnUiThread {
                    busy = false
                    renderStatus()
                    showMessage("تم حفظ إعداد ${selectedLabel} مشفّرًا على الجهاز. يمكنك الاتصال الآن.")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    busy = false
                    renderStatus()
                    showMessage("ملف الخادم غير صالح أو لا يمرر IPv4 وIPv6 وDNS بالكامل: ${safeError(e)}")
                }
            }
        }
    }

    private fun parseAndValidate(text: String): Config {
        require(text.length <= MAX_PROFILE_BYTES) { "ملف الإعداد كبير جدًا" }
        require(Regex("(?im)^\\s*\\[Interface]\\s*$").containsMatchIn(text)) { "قسم Interface مفقود" }
        require(Regex("(?im)^\\s*\\[Peer]\\s*$").containsMatchIn(text)) { "قسم Peer مفقود" }
        require(Regex("(?im)^\\s*DNS\\s*=").containsMatchIn(text)) { "DNS غير محدد" }

        val routes = Regex("(?im)^\\s*AllowedIPs\\s*=([^\\r\\n]+)").findAll(text)
            .joinToString(",") { it.groupValues[1] }
        require(routes.contains("0.0.0.0/0")) { "المسار الافتراضي IPv4 غير موجود" }
        require(routes.contains("::/0")) { "المسار الافتراضي IPv6 غير موجود؛ رُفض الملف لتجنب خروج IPv6 خارج النفق" }

        return Config.parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8))).also {
            require(it.peers.isNotEmpty()) { "لا يوجد خادم Peer في الملف" }
        }
    }

    private fun setBusy(value: Boolean, message: String? = null) {
        busy = value
        message?.let { statusText.text = it }
        connectButton.isEnabled = !value
        importButton.isEnabled = !value
        connectButton.alpha = if (value) 0.65f else 1f
    }

    private fun renderStatus() {
        if (!::statusText.isInitialized || busy) return
        statusText.text = if (connected) "متصل" else "غير متصل"
        val country = countries.getOrNull(countrySpinner.selectedItemPosition)
        detailText.text = if (connected) {
            "النفق يعمل عبر WireGuard"
        } else if (country != null && profileStore.hasProfile(country.code)) {
            "إعداد ${country.label} جاهز"
        } else {
            "اختر الدولة وأضف إعداد خادم صالحًا"
        }
        connectButton.text = if (connected) "قطع الاتصال" else "تشغيل VPN"
        connectButton.background = rounded(if (connected) Color.rgb(237, 105, 93) else Color.rgb(54, 215, 158), 22)
        connectButton.setTextColor(if (connected) Color.WHITE else Color.rgb(5, 26, 22))
    }

    private fun safeError(error: Throwable): String {
        val message = error.message?.take(160).orEmpty()
        return if (message.isBlank()) error.javaClass.simpleName else message
    }

    private fun showMessage(message: String) {
        if (!isFinishing) AlertDialog.Builder(this).setMessage(message).setPositiveButton("حسنًا", null).show()
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun rounded(color: Int, radius: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdown()
    }

    private data class Country(val code: String, val label: String)

    companion object {
        private const val REQUEST_VPN_PERMISSION = 4101
        private const val REQUEST_IMPORT_PROFILE = 4102
        private const val MAX_PROFILE_BYTES = 64 * 1024
    }
}
