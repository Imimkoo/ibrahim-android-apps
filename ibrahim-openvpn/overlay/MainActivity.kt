/*
 * Ibrahim VPN Android client
 * OpenVPN engine: OpenVPN for Android (GPL-2.0 with additional terms).
 * The connection provider and public credentials are fetched at runtime.
 */
package de.blinkt.openvpn.activities

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import de.blinkt.openvpn.LaunchVPN
import de.blinkt.openvpn.VpnProfile
import de.blinkt.openvpn.core.ConfigParser
import de.blinkt.openvpn.core.ConnectionStatus
import de.blinkt.openvpn.core.GlobalPreferences
import de.blinkt.openvpn.core.OpenVPNService
import de.blinkt.openvpn.core.Preferences
import de.blinkt.openvpn.core.ProfileManager
import de.blinkt.openvpn.core.VpnStatus
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.StringReader
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors
import java.util.regex.Pattern
import javax.net.ssl.HttpsURLConnection

class MainActivity : BaseActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var countrySpinner: Spinner
    private lateinit var statusLabel: TextView
    private lateinit var detailLabel: TextView
    private lateinit var connectButton: Button
    private lateinit var countryHint: TextView
    private lateinit var diagnosticsButton: Button

    private var isBusy = false
    private var isConnected = false
    private var shouldRetry = false
    private var retryScheduled = false
    private var attemptIndex = 0
    private var candidates: List<ServerAttempt> = emptyList()
    private var cachedPassword: String? = null

    private val countries = listOf(
        Country("US", "🇺🇸  الولايات المتحدة", listOf("us16.vpnbook.com", "us178.vpnbook.com")),
        Country("CA", "🇨🇦  كندا", listOf("ca149.vpnbook.com", "ca196.vpnbook.com")),
        Country("GB", "🇬🇧  بريطانيا", listOf("uk205.vpnbook.com", "uk68.vpnbook.com")),
        Country("DE", "🇩🇪  ألمانيا", listOf("de20.vpnbook.com", "de220.vpnbook.com")),
        Country("FR", "🇫🇷  فرنسا", listOf("fr200.vpnbook.com", "fr231.vpnbook.com"))
    )

    private val statusListener = object : VpnStatus.StateListener {
        override fun updateState(
            state: String?,
            logmessage: String?,
            localizedResId: Int,
            level: ConnectionStatus?,
            intent: Intent?
        ) {
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                when (level) {
                    ConnectionStatus.LEVEL_CONNECTED -> {
                        isConnected = true
                        isBusy = false
                        shouldRetry = attemptIndex < candidates.size
                        retryScheduled = false
                        statusLabel.text = "تم إنشاء النفق"
                        detailLabel.text = "جارٍ اختبار مرور الإنترنت وDNS عبر النفق…"
                        updateButton()
                        verifyTunnelInternet()
                    }
                    ConnectionStatus.LEVEL_AUTH_FAILED -> {
                        isConnected = false
                        isBusy = false
                        shouldRetry = false
                        retryScheduled = false
                        statusLabel.text = "فشل التحقق"
                        detailLabel.text = "بيانات الدخول لدى مزود الخادم رُفضت. أعد المحاولة بعد تحديث بيانات المزود."
                        updateButton()
                    }
                    else -> {
                        if (state.equals("EXITING", ignoreCase = true) && shouldRetry && !retryScheduled) {
                            retryScheduled = true
                            statusLabel.text = "تجربة خادم بديل"
                            detailLabel.text = "الاتصال الحالي لم يكتمل؛ يجري الانتقال تلقائيًا إلى إعداد بديل."
                            mainHandler.postDelayed({
                                retryScheduled = false
                                if (shouldRetry && !isConnected) startNextAttempt()
                            }, 1800L)
                        } else if (shouldRetry && state != null && state.contains("CONNECT", true)) {
                            statusLabel.text = "جارٍ الاتصال"
                            detailLabel.text = "يجري إنشاء نفق مشفّر. قد يستغرق ذلك بعض الوقت."
                        } else if (!isConnected && !isBusy && !shouldRetry) {
                            statusLabel.text = "غير متصل"
                            detailLabel.text = "اختر الدولة واضغط تشغيل."
                        }
                    }
                }
            }
        }

        override fun setConnectedVPN(uuid: String?) = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        GlobalPreferences.setInstance(false, false, false)
        supportActionBar?.hide()
        buildScreen()
        VpnStatus.addStateListener(statusListener)

        val savedCountry = Preferences.getDefaultSharedPreferences(this)
            .getString("ibrahim_vpn_country", "US")
        val selected = countries.indexOfFirst { it.code == savedCountry }
        countrySpinner.setSelection(if (selected >= 0) selected else 0)
        updateButton()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(22), dp(24), dp(22), dp(24))
            setBackgroundColor(Color.rgb(8, 16, 20))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        header.addView(label("IBRAHIM VPN", 25f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
        })
        header.addView(label("اتصال بسيط • حماية تعمل في الخلفية", 13f, Color.rgb(150, 172, 174), false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(24))
        })
        root.addView(header)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = rounded(Color.rgb(17, 31, 36), 26, Color.rgb(41, 68, 70))
            setPadding(dp(18), dp(25), dp(18), dp(22))
        }
        statusLabel = label("غير متصل", 24f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
        }
        detailLabel = label("اختر الدولة واضغط تشغيل.", 13f, Color.rgb(164, 183, 183), false).apply {
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(10), dp(4), dp(22))
        }
        connectButton = Button(this).apply {
            text = "تشغيل VPN"
            isAllCaps = false
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(5, 27, 22))
            background = rounded(Color.rgb(56, 214, 157), 20)
            setOnClickListener { onConnectPressed() }
        }
        card.addView(statusLabel)
        card.addView(detailLabel)
        card.addView(connectButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(58)
        ))
        root.addView(card)

        root.addView(label("موقع الاتصال", 14f, Color.WHITE, true).apply {
            setPadding(dp(3), dp(25), 0, dp(9))
        })

        countrySpinner = Spinner(this).apply {
            background = rounded(Color.rgb(21, 37, 42), 15, Color.rgb(47, 73, 75))
            val adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_item,
                countries.map { it.label }
            )
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            this.adapter = adapter
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    if (position in countries.indices) {
                        Preferences.getDefaultSharedPreferences(this@MainActivity)
                            .edit().putString("ibrahim_vpn_country", countries[position].code).apply()
                        countryHint.text = countries[position].hosts.size.toString() + " خادم متاح في القائمة الحالية"
                    }
                }
            }
        }
        root.addView(countrySpinner, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(54)
        ))

        countryHint = label("خوادم OpenVPN تُحمّل تلقائيًا عند الاتصال.", 12f, Color.rgb(130, 154, 156), false)
        countryHint.setPadding(dp(3), dp(8), 0, dp(8))
        root.addView(countryHint)

        diagnosticsButton = Button(this).apply {
            text = "عرض سجل تشخيص الاتصال"
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.WHITE)
            background = rounded(Color.rgb(42, 65, 73), 14, Color.rgb(75, 105, 112))
            setOnClickListener { showConnectionDiagnostics() }
        }
        root.addView(diagnosticsButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(50)
        ))

        val footer = label(
            "لا توجد إعلانات أو أدوات تحليل داخل التطبيق. ملفات الخوادم وبيانات الدخول تُجلب من مزود الخدمة عند الطلب.",
            11f, Color.rgb(111, 137, 140), false
        ).apply {
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(18), dp(5), 0)
        }
        root.addView(footer)

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        })
    }

    private fun onConnectPressed() {
        if (isBusy && shouldRetry) {
            disconnectVpn()
            return
        }
        if (isBusy) return
        if (isConnected || VpnStatus.isVPNActive()) {
            disconnectVpn()
            return
        }

        val country = countries.getOrNull(countrySpinner.selectedItemPosition) ?: countries.first()
        val preferences = Preferences.getDefaultSharedPreferences(this)
        preferences.edit().putString("ibrahim_vpn_country", country.code).apply()

        candidates = buildList {
            val protocols = listOf("tcp443", "tcp80", "udp53", "udp25000")
            for (protocol in protocols) {
                for (host in country.hosts) add(ServerAttempt(country, host, protocol))
            }
        }.take(MAX_ATTEMPTS)

        attemptIndex = 0
        cachedPassword = null
        shouldRetry = true
        isConnected = false
        isBusy = true
        statusLabel.text = "تجهيز الاتصال"
        detailLabel.text = "جارٍ جلب إعداد حديث وبيانات دخول صالحة من مزود الخادم."
        updateButton()
        startNextAttempt()
    }

    private fun startNextAttempt() {
        if (!shouldRetry || isFinishing || isDestroyed) return
        if (attemptIndex >= candidates.size) {
            shouldRetry = false
            isBusy = false
            statusLabel.text = "تعذر الاتصال"
            detailLabel.text = "لم ينجح أي خادم أو بروتوكول متاح. أعد المحاولة لاحقًا."
            updateButton()
            return
        }

        val attempt = candidates[attemptIndex++]
        isBusy = true
        statusLabel.text = "جارٍ الاتصال"
        detailLabel.text = "الخادم: ${attempt.country.code} • ${attempt.protocol.uppercase()}"
        updateButton()

        worker.execute {
            try {
                val password = cachedPassword ?: fetchCurrentPassword().also { cachedPassword = it }
                val configText = fetchProfile(attempt)
                val profile = parseProfile(configText, attempt, password)
                mainHandler.post {
                    if (!shouldRetry || isFinishing || isDestroyed) return@post
                    try {
                        saveAndLaunch(profile)
                    } catch (e: Exception) {
                        handleAttemptError(e)
                    }
                }
            } catch (e: Exception) {
                mainHandler.post { handleAttemptError(e) }
            }
        }
    }

    private fun handleAttemptError(error: Throwable) {
        if (!shouldRetry || isFinishing || isDestroyed) return
        statusLabel.text = "تجربة إعداد بديل"
        detailLabel.text = "تعذر تجهيز الخادم الحالي؛ يجري اختبار بديل تلقائيًا."
        mainHandler.postDelayed({ startNextAttempt() }, 600L)
    }

    private fun fetchCurrentPassword(): String {
        val pages = listOf(
            "https://static.vpnbook.com/freevpn/openvpn",
            "https://www.vpnbook.com/freevpn/openvpn"
        )
        val patterns = listOf(
            Pattern.compile("(?is)<label[^>]*>\\s*Password\\s*</label>\\s*<div[^>]*>.*?<code[^>]*>\\s*([A-Za-z0-9]{6,32})\\s*</code>"),
            Pattern.compile("(?is)Password.{0,220}?<code[^>]*>\\s*([A-Za-z0-9]{6,32})\\s*</code>")
        )
        for (page in pages) {
            try {
                val html = readHttps(page)
                for (pattern in patterns) {
                    val match = pattern.matcher(html)
                    if (match.find()) return match.group(1)
                }
            } catch (_: Exception) {
                // Try the alternate official VPNBook page.
            }
        }
        throw IllegalStateException("تعذر قراءة بيانات الدخول الحالية من مزود الخدمة")
    }

    private fun fetchProfile(attempt: ServerAttempt): String {
        val url = "https://www.vpnbook.com/api/openvpn?hostname=${attempt.host}&protocol=${attempt.protocol}"
        val body = readHttps(url)
        require(body.contains("client") && body.contains("auth-user-pass")) {
            "استجابة مزود الخدمة ليست ملف OpenVPN صالحًا"
        }
        require(body.contains(attempt.host)) { "اسم الخادم لا يطابق الدولة المختارة" }
        return body
    }

    private fun readHttps(address: String): String {
        val connection = (URL(address).openConnection() as HttpsURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            requestMethod = "GET"
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "text/html,application/x-openvpn-profile,*/*")
            instanceFollowRedirects = true
            useCaches = false
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("مزود الخادم أعاد HTTP $code")
            return BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun parseProfile(configText: String, attempt: ServerAttempt, password: String): VpnProfile {
        val parser = ConfigParser()
        parser.parseConfig(StringReader(configText))
        val profile = parser.convertProfile()

        profile.mName = "Ibrahim VPN ${attempt.country.code} ${attempt.host}"
        profile.mUsername = "vpnbook"
        profile.mPassword = password
        profile.mAuthRetry = VpnProfile.AUTH_RETRY_NOINTERACT
        profile.mConnectRetry = "2"
        profile.mConnectRetryMax = "1"
        profile.mConnectRetryMaxTime = "15"
        // VPNBook pushes its own network settings. Do not replace its DNS with
        // a forced public resolver: that can create a connected tunnel with no DNS.
        profile.mUsePull = true
        profile.mRoutenopull = false
        profile.mUseDefaultRoute = true
        // VPNBook's free profiles are IPv4-only; do not install an IPv6 default route
        // without a negotiated IPv6 tunnel address, because it can black-hole app traffic.
        profile.mUseDefaultRoutev6 = false
        profile.mBlockUnusedAddressFamilies = true
        profile.mOverrideDNS = false

        val fixedUuid = Preferences.getDefaultSharedPreferences(this)
            .getString("ibrahim_vpn_profile_uuid", null) ?: UUID.randomUUID().toString().also {
                Preferences.getDefaultSharedPreferences(this)
                    .edit().putString("ibrahim_vpn_profile_uuid", it).apply()
            }
        profile.setUUID(UUID.fromString(fixedUuid))
        return profile
    }

    private fun saveAndLaunch(profile: VpnProfile) {
        val manager = ProfileManager.getInstance(this)
        manager.addProfile(profile)
        ProfileManager.saveProfile(this, profile)
        manager.saveProfileList(this)

        val launch = Intent(this, LaunchVPN::class.java).apply {
            action = Intent.ACTION_MAIN
            putExtra(LaunchVPN.EXTRA_KEY, profile.getUUID().toString())
            putExtra(LaunchVPN.EXTRA_HIDELOG, true)
            putExtra(OpenVPNService.EXTRA_START_REASON, "Ibrahim VPN")
        }
        startActivity(launch)
    }

    /**
     * A successful TLS handshake with the VPN server is not enough: verify that
     * packets and DNS actually pass through the tunnel before showing "Internet OK".
     */
    private fun verifyTunnelInternet() {
        worker.execute {
            var ipRouteOk = false
            for (address in listOf("1.1.1.1", "8.8.8.8")) {
                try {
                    java.net.Socket().use { socket ->
                        socket.connect(java.net.InetSocketAddress(address, 443), 4500)
                    }
                    ipRouteOk = true
                    break
                } catch (_: Exception) {
                    // Test the next independent endpoint.
                }
            }

            val dnsOk = try {
                java.net.InetAddress.getAllByName("example.com").isNotEmpty()
            } catch (_: Exception) {
                false
            }

            mainHandler.post {
                if (isFinishing || isDestroyed || !isConnected) return@post
                if (ipRouteOk && dnsOk) {
                    shouldRetry = false
                    isBusy = false
                    statusLabel.text = "متصل والإنترنت يعمل"
                    detailLabel.text = "تم التحقق من مسار البيانات وDNS عبر النفق."
                    updateButton()
                } else if (attemptIndex < candidates.size) {
                    retryConnectedServer(
                        if (!ipRouteOk) "الخادم لم يمرر حركة الإنترنت" else "DNS لا يعمل عبر الخادم"
                    )
                } else {
                    shouldRetry = false
                    isBusy = false
                    statusLabel.text = "النفق متصل لكن الإنترنت متوقف"
                    detailLabel.text = if (!ipRouteOk) {
                        "كل الخوادم التي جُرّبت لم تمرر البيانات. افصل الاتصال أو جرّب شبكة مختلفة."
                    } else {
                        "مسار البيانات موجود لكن DNS لا يستجيب. جرّب خادمًا آخر لاحقًا."
                    }
                    updateButton()
                }
            }
        }
    }

    private fun retryConnectedServer(reason: String) {
        if (retryScheduled || isFinishing || isDestroyed) return
        retryScheduled = true
        shouldRetry = true
        isBusy = true
        statusLabel.text = "تبديل الخادم تلقائيًا"
        detailLabel.text = "$reason؛ يجري الانتقال إلى خادم أو بروتوكول آخر."
        updateButton()

        Preferences.getDefaultSharedPreferences(this).edit()
            .putBoolean("disableconfirmation", true).apply()
        startActivity(Intent(this, DisconnectVPN::class.java))
        mainHandler.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            isConnected = false
            isBusy = false
            retryScheduled = false
            startNextAttempt()
        }, 2200L)
    }

    private fun disconnectVpn() {
        shouldRetry = false
        retryScheduled = false
        isBusy = true
        statusLabel.text = "جارٍ فصل الاتصال"
        detailLabel.text = "يجري إيقاف نفق OpenVPN."
        updateButton()
        Preferences.getDefaultSharedPreferences(this).edit()
            .putBoolean("disableconfirmation", true).apply()
        startActivity(Intent(this, DisconnectVPN::class.java))
        mainHandler.postDelayed({
            isBusy = false
            isConnected = false
            statusLabel.text = "غير متصل"
            detailLabel.text = "تم طلب فصل الاتصال."
            updateButton()
        }, 1200L)
    }

    private fun showConnectionDiagnostics() {
        val entries = VpnStatus.getlogbuffer()
        val report = entries.takeLast(180).joinToString("\\n") { item ->
            try { item.getString(this) } catch (_: Exception) { item.toString() }
        }.ifBlank { "لا توجد سجلات اتصال حتى الآن." }

        val content = TextView(this).apply {
            text = report
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setTextIsSelectable(true)
            setBackgroundColor(Color.rgb(8, 16, 20))
        }
        val scroll = ScrollView(this).apply {
            addView(content)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        AlertDialog.Builder(this)
            .setTitle("سجل تشخيص اتصال VPN")
            .setView(scroll)
            .setPositiveButton("إغلاق", null)
            .setNeutralButton("نسخ السجل") { _, _ ->
                val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Ibrahim VPN diagnostics", report))
            }
            .show()
    }

    private fun updateButton() {
        if (!::connectButton.isInitialized) return
        connectButton.isEnabled = !isBusy || shouldRetry
        connectButton.text = when {
            isBusy && shouldRetry -> "إلغاء / فصل الاتصال"
            isBusy -> "جارٍ التنفيذ"
            isConnected -> "قطع الاتصال"
            else -> "تشغيل VPN"
        }
        connectButton.background = rounded(
            if (isConnected) Color.rgb(218, 91, 83) else Color.rgb(56, 214, 157),
            20
        )
        connectButton.setTextColor(if (isConnected) Color.WHITE else Color.rgb(5, 27, 22))
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean): TextView =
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
        VpnStatus.removeStateListener(statusListener)
        worker.shutdownNow()
        super.onDestroy()
    }

    private data class Country(val code: String, val label: String, val hosts: List<String>)
    private data class ServerAttempt(val country: Country, val host: String, val protocol: String)

    companion object {
        private const val MAX_ATTEMPTS = 8
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; CPH2457) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36"
    }
}
