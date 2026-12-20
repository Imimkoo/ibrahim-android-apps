package com.ibrahim.voicerecorder

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sin

class MainActivity : Activity() {
    private lateinit var page: LinearLayout
    private lateinit var library: LinearLayout
    private lateinit var search: EditText
    private lateinit var recordStatus: TextView
    private lateinit var timer: TextView
    private lateinit var wave: WaveformView
    private lateinit var playbackBox: LinearLayout
    private lateinit var playbackTitle: TextView
    private lateinit var playbackButton: TextView
    private lateinit var playbackSeek: SeekBar
    private lateinit var countLabel: TextView
    private lateinit var titleInput: EditText
    private lateinit var noteInput: EditText
    private lateinit var pauseButton: TextView
    private lateinit var folderLabel: TextView
    private lateinit var formatSpinner: Spinner
    private lateinit var qualitySpinner: Spinner
    private lateinit var formatHint: TextView
    private lateinit var formatBadge: TextView

    private var treeUri: Uri? = null
    private val PICK_SAVE_FOLDER = 72
    private var recordings = mutableListOf<DocumentFile>()
    private var selected: DocumentFile? = null
    private var player: MediaPlayer? = null
    private var activeName: String? = null
    private var activeUri: Uri? = null
    private var activeFormat: String = "wav"
    private var activeBitrate: Int = 96000
    private var isRecording = false
    private var isPaused = false
    private var finishRequested = false
    private var segmentStartedAt = 0L
    private var elapsedBeforeSegment = 0L
    private var pendingStart: Pair<String, Uri>? = null
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("recording_details", MODE_PRIVATE) }
    private val legacyFolder by lazy { File(getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC), "VoiceRecorder") }

    private val progressTask = object : Runnable {
        override fun run() {
            if (isRecording) {
                timer.text = formatTime(elapsedBeforeSegment + SystemClock.elapsedRealtime() - segmentStartedAt)
                wave.isActive = true
                wave.invalidate()
                handler.postDelayed(this, 160)
            } else {
                player?.let { p ->
                    try { if (p.isPlaying) { playbackSeek.progress = p.currentPosition; handler.postDelayed(this, 350) } } catch (_: Exception) {}
                }
            }
        }
    }

    private val savedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val name = intent?.getStringExtra(RecordingService.EXTRA_NAME)
            when (intent?.action) {
                RecordingService.EVENT_PAUSED -> {
                    isRecording = false
                    isPaused = true
                    wave.isActive = false
                    recordStatus.text = "التسجيل متوقف مؤقتًا — الملف محفوظ في مكانه"
                    updateControls()
                    refreshLibrary()
                }
                RecordingService.EVENT_SAVED -> {
                    isRecording = false
                    isPaused = false
                    wave.isActive = false
                    if (finishRequested || (name != null && name == activeName)) {
                        activeName = null
                        activeUri = null
                        activeFormat = "wav"
                        elapsedBeforeSegment = 0L
                        timer.text = "00:00"
                    }
                    finishRequested = false
                    recordStatus.text = "تم حفظ التسجيل في مجلده مباشرة"
                    updateControls()
                    refreshLibrary()
                    name?.let { selected = findRecording(it); refreshLibrary() }
                }
                RecordingService.EVENT_RESUMED -> {
                    isRecording = true
                    isPaused = false
                    recordStatus.text = "استكمال التسجيل في نفس الملف"
                    wave.isActive = true
                    updateControls()
                    handler.removeCallbacks(progressTask); handler.post(progressTask)
                }
                RecordingService.EVENT_ERROR -> {
                    isRecording = false
                    isPaused = false
                    finishRequested = false
                    activeName = null
                    activeUri = null
                    activeFormat = "wav"
                    elapsedBeforeSegment = 0L
                    timer.text = "00:00"
                    wave.isActive = false
                    recordStatus.text = "حدثت مشكلة في التسجيل"
                    updateControls()
                    toast(intent.getStringExtra("error_message") ?: "تعذّر حفظ التسجيل")
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        treeUri = prefs.getString("save_tree_uri", null)?.let(Uri::parse)
        window.statusBarColor = Color.rgb(246, 248, 252)
        window.navigationBarColor = Color.WHITE
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        buildScreen()
        treeUri?.let { uri -> DocumentFile.fromTreeUri(this, uri)?.let { root -> migrateLegacyRecordings(root) } }
        refreshLibrary()
        updateControls()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(RecordingService.EVENT_SAVED)
            addAction(RecordingService.EVENT_PAUSED)
            addAction(RecordingService.EVENT_ERROR)
            addAction(RecordingService.EVENT_RESUMED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(savedReceiver, filter, RECEIVER_NOT_EXPORTED)
        else { @Suppress("DEPRECATION") registerReceiver(savedReceiver, filter) }
    }
    override fun onStop() {
        try { unregisterReceiver(savedReceiver) } catch (_: Exception) {}
        super.onStop()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.rgb(246, 248, 252)); isFillViewport = true }
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(20), dp(18), dp(28))
        }
        scroll.addView(page); setContentView(scroll)
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        header.addView(label("صَوْت", 25f, Color.rgb(28, 44, 75), true))
        header.addView(label("مسجّل صوتي", 18f, Color.rgb(28, 44, 75), true).apply { setPadding(dp(10), 0, 0, 0) })
        header.addView(label("يعمل دون إنترنت", 12f, Color.rgb(27, 132, 101), true).apply {
            background = rounded(Color.rgb(226, 245, 238), 30); setPadding(dp(10), dp(7), dp(10), dp(7))
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) })
        page.addView(header)
        page.addView(label("تسجيلاتك في مكان واحد — من غير نسخ مكررة", 13f, Color.rgb(105, 117, 137)).apply { setPadding(0, dp(5), 0, dp(8)) })

        val settings = card()
        settings.addView(sectionTitle("مكان حفظ التسجيلات"))
        folderLabel = label(saveFolderDescription(), 12f, Color.rgb(105, 117, 137)).apply { setPadding(0, 0, 0, dp(8)) }
        settings.addView(folderLabel)
        settings.addView(action("اختيار مجلد التسجيلات", Color.rgb(232, 238, 247), Color.rgb(32, 54, 85)) { chooseSaveFolder() }, matchWrap())
        settings.addView(action("عن التطبيق وصانعه", Color.rgb(232, 238, 247), Color.rgb(32, 54, 85)) { showAbout() }, topMargin(8))
        page.addView(settings, topMargin(8))

        val encoding = card()
        encoding.addView(sectionTitle("صيغة وجودة التسجيل"))
        encoding.addView(label("اختر صيغة مناسبة للمساحة وجودة الصوت", 12f, Color.rgb(105, 117, 137)))
        formatSpinner = Spinner(this)
        val formatAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item,
            listOf("AAC مضغوط — مساحة أقل", "WAV خام — حجم أكبر"))
        formatAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        formatSpinner.adapter = formatAdapter
        formatSpinner.setSelection(if (prefs.getString("record_format", "aac") == "wav") 1 else 0)
        encoding.addView(formatSpinner, topMargin(6))
        encoding.addView(label("مستوى جودة AAC", 13f, Color.rgb(44, 59, 83), true).apply { setPadding(0, dp(10), 0, 0) })
        qualitySpinner = Spinner(this)
        val qualityAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item,
            listOf("64 kbps — توفير أعلى", "96 kbps — متوازن", "128 kbps — جودة أعلى"))
        qualityAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        qualitySpinner.adapter = qualityAdapter
        val savedBitrate = prefs.getInt("aac_bitrate", 96000)
        qualitySpinner.setSelection(when (savedBitrate) { 64000 -> 0; 128000 -> 2; else -> 1 })
        encoding.addView(qualitySpinner, topMargin(4))
        formatHint = label("", 12f, Color.rgb(27, 132, 101)).apply { setPadding(0, dp(8), 0, 0) }
        encoding.addView(formatHint)
        val selectionListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateFormatSummary()
            }
        }
        formatSpinner.onItemSelectedListener = selectionListener
        qualitySpinner.onItemSelectedListener = selectionListener
        page.addView(encoding, topMargin(10))

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(25, 43, 75), Color.rgb(39, 64, 101))).apply { cornerRadius = dp(24).toFloat() }
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        hero.addView(label("مساحة التسجيل", 14f, Color.rgb(198, 213, 233), true))
        recordStatus = label("اختر مجلدًا لبدء التسجيل", 14f, Color.WHITE).apply { setPadding(0, dp(10), 0, 0) }
        hero.addView(recordStatus)
        timer = TextView(this).apply {
            text = "00:00"; textSize = 42f; setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(6))
        }
        hero.addView(timer)
        wave = WaveformView(this).apply { layoutParams = LinearLayout.LayoutParams(-1, dp(54)) }
        hero.addView(wave)
        formatBadge = label("AAC • تسجيل مضغوط", 12f, Color.rgb(190, 205, 226)).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }
        hero.addView(formatBadge)
        page.addView(hero)
        updateFormatSummary()

        val details = card()
        details.addView(sectionTitle("تفاصيل التسجيل الجديد"))
        titleInput = editField("اسم التسجيل — مثال: اجتماع العمل", false)
        noteInput = editField("اكتب ملحوظة تساعدك تفتكر محتوى التسجيل…", true)
        details.addView(titleInput, matchWrap())
        details.addView(noteInput, LinearLayout.LayoutParams(-1, dp(88)).apply { topMargin = dp(10) })
        page.addView(details, topMargin(14))

        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; gravity = Gravity.CENTER }
        controls.addView(action("●  تسجيل جديد", Color.rgb(25, 145, 108), Color.WHITE) { startNewRecording() }, LinearLayout.LayoutParams(0, dp(54), 1f).apply { marginEnd = dp(6) })
        pauseButton = action("Ⅱ  إيقاف مؤقت", Color.rgb(232, 238, 247), Color.rgb(32, 54, 85)) { togglePause() }
        controls.addView(pauseButton, LinearLayout.LayoutParams(0, dp(54), 1f).apply { marginStart = dp(6) })
        page.addView(controls, topMargin(12))
        page.addView(action("■  إنهاء وحفظ التسجيل", Color.rgb(255, 236, 235), Color.rgb(179, 59, 54)) { stopCapture() }, topMargin(8))

        playbackBox = card().apply { visibility = View.GONE }
        playbackBox.addView(sectionTitle("مشغّل التسجيل"))
        playbackTitle = label("—", 14f, Color.rgb(44, 59, 83), true); playbackBox.addView(playbackTitle)
        playbackSeek = SeekBar(this)
        playbackSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { if (fromUser) try { player?.seekTo(progress) } catch (_: Exception) {} }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        playbackBox.addView(playbackSeek)
        playbackButton = action("Ⅱ  إيقاف مؤقت", Color.rgb(232, 238, 247), Color.rgb(32, 54, 85)) { togglePlayback() }
        playbackBox.addView(playbackButton, matchWrap()); page.addView(playbackBox, topMargin(14))

        val libraryCard = card()
        val libHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        libHeader.addView(sectionTitle("مكتبة التسجيلات"), LinearLayout.LayoutParams(0, -2, 1f))
        countLabel = label("0 تسجيل", 12f, Color.rgb(27, 132, 101), true); libHeader.addView(countLabel); libraryCard.addView(libHeader)
        search = editField("ابحث بالاسم أو الملحوظة", false).apply {
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { refreshLibrary() }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        libraryCard.addView(search, topMargin(12))
        library = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        libraryCard.addView(library, topMargin(8)); page.addView(libraryCard, topMargin(16))
        page.addView(label("صوتك وملفاتك على جهازك — لا يتم رفعها لأي خادم.", 12f, Color.rgb(111, 122, 141)).apply {
            gravity = Gravity.CENTER; setPadding(dp(8), dp(18), dp(8), dp(4))
        })
    }

    private fun chooseSaveFolder() {
        if (isRecording || isPaused) { toast("أنهِ التسجيل الحالي قبل تغيير المجلد"); return }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        @Suppress("DEPRECATION") startActivityForResult(intent, PICK_SAVE_FOLDER)
    }

    @Deprecated("Deprecated in Android API; kept for compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_SAVE_FOLDER || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            contentResolver.takePersistableUriPermission(uri, flags)
            val root = DocumentFile.fromTreeUri(this, uri) ?: throw IllegalStateException("المجلد غير متاح")
            if (!root.isDirectory || !root.canWrite()) throw IllegalStateException("اختر مجلدًا يمكن الكتابة بداخله")
            treeUri = uri
            prefs.edit().putString("save_tree_uri", uri.toString()).apply()
            folderLabel.text = saveFolderDescription()
            migrateLegacyRecordings(root)
            refreshLibrary()
            toast("تم اعتماد المجلد — التسجيلات الجديدة ستُحفظ فيه مباشرة")
        } catch (e: Exception) { toast("تعذّر اختيار المجلد: ${e.message ?: "خطأ غير معروف"}") }
    }

    private fun migrateLegacyRecordings(root: DocumentFile) {
        val oldFiles = legacyFolder.listFiles()?.filter { it.isFile && it.extension.equals("wav", true) } ?: return
        if (oldFiles.isEmpty()) return
        Thread {
            var moved = 0
            for (old in oldFiles) {
                try {
                    val existing = root.findFile(old.name)
                    if (existing != null && existing.length() == old.length() && existing.length() > 44L) {
                        old.delete(); moved++; continue
                    }
                    val target = existing ?: root.createFile("audio/wav", old.name) ?: continue
                    contentResolver.openOutputStream(target.uri, "wt")?.use { out -> old.inputStream().use { it.copyTo(out) } } ?: continue
                    if (target.length() == old.length() && target.length() > 44L) { old.delete(); moved++ }
                } catch (_: Exception) {}
            }
            runOnUiThread {
                refreshLibrary()
                toast(if (moved > 0) "تم نقل $moved تسجيل قديم إلى المجلد المختار" else "لم يتم نقل تسجيلات قديمة")
            }
        }.start()
    }

    private fun saveFolderDescription(): String {
        val root = treeUri?.let { DocumentFile.fromTreeUri(this, it) }
        return if (root != null) "المجلد الحالي: ${root.name ?: "المجلد المختار"} — الملفات تُكتب هنا مباشرة."
        else "لم يتم اختيار مجلد بعد. اختر مجلدًا في ذاكرة الهاتف أولًا."
    }

    private fun showAbout() {
        AlertDialog.Builder(this).setTitle("صَوْت | من إبراهيم")
            .setMessage("مسجّل صوت عربي بسيط وعملي.\n\nصُنع بكل حب بواسطة إبراهيم.\n\n• التسجيل يُكتب مباشرة في مجلدك\n• المتابعة تكمل نفس الملف\n• لا يحتفظ التطبيق بنسخة صوتية ثانية")
            .setPositiveButton("تمام", null).show()
    }

    private fun selectedFormat(): String = if (::formatSpinner.isInitialized && formatSpinner.selectedItemPosition == 1) "wav" else "aac"
    private fun selectedBitrate(): Int = when (if (::qualitySpinner.isInitialized) qualitySpinner.selectedItemPosition else 1) {
        0 -> 64000
        2 -> 128000
        else -> 96000
    }
    private fun updateFormatSummary() {
        if (!::formatHint.isInitialized || !::formatBadge.isInitialized) return
        val format = selectedFormat()
        val bitrate = selectedBitrate()
        prefs.edit().putString("record_format", format).putInt("aac_bitrate", bitrate).apply()
        if (format == "aac") {
            val size = bitrate * 60.0 / 8.0 / (1024.0 * 1024.0)
            val quality = when (bitrate) { 64000 -> "اقتصادي"; 128000 -> "جودة أعلى"; else -> "متوازن" }
            formatHint.text = "جودة " + quality + " — حوالي " + String.format(Locale.US, "%.1f", size) + " ميجابايت لكل دقيقة."
            formatBadge.text = "AAC مضغوط • مساحة أقل • " + (bitrate / 1000) + " kbps"
            qualitySpinner.visibility = View.VISIBLE
        } else {
            formatHint.text = "WAV خام — حوالي 5.3 ميجابايت لكل دقيقة."
            formatBadge.text = "WAV خام • بدون ضغط • حجم أكبر"
            qualitySpinner.visibility = View.GONE
        }
        formatSpinner.isEnabled = !isRecording && !isPaused
        qualitySpinner.isEnabled = format == "aac" && !isRecording && !isPaused
    }

    private fun durationMs(doc: DocumentFile): Long {
        val name = doc.name ?: return 0L
        return if (name.endsWith(".aac", true)) {
            val rate = prefs.getInt("bitrate:$name", prefs.getInt("aac_bitrate", 96000)).coerceAtLeast(32000)
            doc.length() * 8_000L / rate
        } else ((doc.length() - 44L).coerceAtLeast(0L) / 88200L) * 1000L
    }

    private fun rootFolder(): DocumentFile? = treeUri?.let { DocumentFile.fromTreeUri(this, it) }
    private fun findRecording(name: String): DocumentFile? = rootFolder()?.findFile(name)?.takeIf { it.isFile }
    private fun startNewRecording() {
        val root = rootFolder()
        if (root == null) { toast("اختَر مجلد التسجيلات أولًا"); chooseSaveFolder(); return }
        if (isRecording || isPaused) { toast("أنهِ التسجيل الحالي أولًا"); return }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val format = selectedFormat()
        val extension = if (format == "aac") "aac" else "wav"
        val mime = if (format == "aac") "audio/aac" else "audio/wav"
        val name = "audio_$stamp.$extension"
        val doc = root.createFile(mime, name)
        if (doc == null) { toast("لم يمكن إنشاء الملف في المجلد المختار"); return }
        val enteredTitle = titleInput.text.toString().trim()
        val suggested = "تسجيل " + SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date())
        prefs.edit().putString("title:$name", enteredTitle.ifBlank { suggested })
            .putString("note:$name", noteInput.text.toString().trim())
            .putString("format:$name", format).putInt("bitrate:$name", selectedBitrate())
            .putLong("elapsed:$name", 0L).apply()
        titleInput.setText(""); noteInput.setText("")
        selected = doc
        beginCapture(doc, false)
    }

    private fun beginCapture(doc: DocumentFile, continuing: Boolean) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingStart = Pair(doc.name ?: "recording.wav", doc.uri)
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 41)
            return
        }
        val name = doc.name ?: "recording.wav"
        activeName = name
        activeUri = doc.uri
        activeFormat = prefs.getString("format:$name", if (name.endsWith(".aac", true)) "aac" else "wav") ?: "wav"
        activeBitrate = prefs.getInt("bitrate:$name", prefs.getInt("aac_bitrate", 96000))
        isPaused = false; isRecording = true; finishRequested = false
        elapsedBeforeSegment = durationMs(doc)
        segmentStartedAt = SystemClock.elapsedRealtime()
        timer.text = formatTime(elapsedBeforeSegment)
        wave.isActive = true
        recordStatus.text = if (continuing) "استكمال التسجيل في نفس الملف ومكانه" else "يتم التسجيل مباشرة في مجلد الملفات…"
        updateControls()
        handler.removeCallbacks(progressTask); handler.post(progressTask)
        val intent = Intent(this, RecordingService::class.java).setAction(RecordingService.ACTION_START)
            .putExtra(RecordingService.EXTRA_NAME, name).putExtra(RecordingService.EXTRA_URI, doc.uri.toString())
            .putExtra(RecordingService.EXTRA_FORMAT, activeFormat)
            .putExtra(RecordingService.EXTRA_BITRATE, activeBitrate)
        try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent) }
        catch (e: Exception) {
            isRecording = false; wave.isActive = false; updateControls()
            toast("تعذّر بدء التسجيل: ${e.message ?: "خطأ"}")
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41) {
            val pending = pendingStart; pendingStart = null
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED && pending != null) {
                val doc = DocumentFile.fromSingleUri(this, pending.second)
                if (doc != null) beginCapture(doc, doc.length() > 44L)
            } else toast("لازم تسمح باستخدام الميكروفون للتسجيل")
        }
    }

    private fun togglePause() {
        val name = activeName ?: run { toast("ابدأ تسجيلًا جديدًا أو اختر تسجيلًا للمتابعة"); return }
        if (isRecording) {
            isRecording = false; wave.isActive = false; recordStatus.text = "جارٍ تثبيت الصوت في نفس الملف…"
            updateControls(); startService(Intent(this, RecordingService::class.java).setAction(RecordingService.ACTION_PAUSE))
        } else if (isPaused) {
            val doc = activeUri?.let { DocumentFile.fromSingleUri(this, it) } ?: findRecording(name)
            if (doc != null) beginCapture(doc, true) else toast("لم أجد ملف التسجيل الأصلي")
        }
    }

    private fun stopCapture() {
        if (activeName == null) { toast("لا يوجد تسجيل نشط"); return }
        if (isRecording) {
            finishRequested = true; isRecording = false; isPaused = false; wave.isActive = false
            recordStatus.text = "جارٍ إنهاء التسجيل وتحديث الملف…"; updateControls()
            startService(Intent(this, RecordingService::class.java).setAction(RecordingService.ACTION_STOP))
        } else if (isPaused) {
            if (activeFormat == "aac") {
                finishRequested = true
                isPaused = false
                recordStatus.text = "جارٍ إنهاء ملف AAC وتثبيت الصوت…"
                updateControls()
                startService(Intent(this, RecordingService::class.java).setAction(RecordingService.ACTION_STOP))
            } else {
                finishRequested = true; activeName = null; activeUri = null; isPaused = false
                elapsedBeforeSegment = 0L; timer.text = "00:00"; recordStatus.text = "تم حفظ التسجيل في مكانه"
                updateControls(); refreshLibrary()
            }
        }
    }

    private fun updateControls() {
        if (!::pauseButton.isInitialized) return
        pauseButton.text = when { isRecording -> "Ⅱ  إيقاف مؤقت"; isPaused -> "▶  متابعة"; else -> "Ⅱ  إيقاف مؤقت" }
        pauseButton.alpha = if (activeName == null) 0.55f else 1f
        if (::formatSpinner.isInitialized) formatSpinner.isEnabled = !isRecording && !isPaused
        if (::qualitySpinner.isInitialized) qualitySpinner.isEnabled = !isRecording && !isPaused && selectedFormat() == "aac"
    }

    private fun refreshLibrary() {
        if (!::library.isInitialized) return
        recordings = (rootFolder()?.listFiles()?.filter {
            it.isFile && (it.name?.endsWith(".wav", true) == true || it.name?.endsWith(".aac", true) == true)
        } ?: emptyList())
            .sortedByDescending { it.lastModified() }.toMutableList()
        countLabel.text = "${recordings.size} تسجيل"
        library.removeAllViews()
        val q = if (::search.isInitialized) search.text.toString().trim().lowercase(Locale.getDefault()) else ""
        val shown = recordings.filter {
            val n = it.name ?: ""
            displayTitle(n).lowercase(Locale.getDefault()).contains(q) ||
                displayNote(n).lowercase(Locale.getDefault()).contains(q) || n.lowercase(Locale.getDefault()).contains(q)
        }
        if (shown.isEmpty()) {
            val empty = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(12), dp(28), dp(12), dp(28)) }
            empty.addView(label(if (recordings.isEmpty()) "لسه مفيش تسجيلات" else "مفيش نتائج مطابقة", 16f, Color.rgb(65, 79, 103), true).apply { gravity = Gravity.CENTER })
            empty.addView(label(if (treeUri == null) "اختَر مجلدًا من إعدادات التطبيق ثم ابدأ التسجيل." else "ابدأ أول تسجيل، وهتلاقيه محفوظ هنا.", 13f, Color.rgb(125, 135, 151)).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0)
            })
            library.addView(empty); return
        }
        shown.forEach { library.addView(recordingRow(it), topMargin(8)) }
    }

    private fun recordingRow(doc: DocumentFile): View {
        val name = doc.name ?: return label("ملف غير معروف", 12f, Color.GRAY)
        val chosen = selected?.uri == doc.uri
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = rounded(if (chosen) Color.rgb(236, 245, 255) else Color.rgb(248, 250, 253), 16,
                if (chosen) Color.rgb(83, 139, 204) else Color.rgb(232, 237, 245))
            setPadding(dp(13), dp(12), dp(13), dp(12))
            setOnClickListener { selected = doc; refreshLibrary() }
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        top.addView(label(displayTitle(name), 15f, Color.rgb(36, 51, 76), true), LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(label(formatDuration(doc), 12f, Color.rgb(27, 132, 101), true).apply {
            background = rounded(Color.rgb(225, 243, 236), 30); setPadding(dp(9), dp(5), dp(9), dp(5))
        })
        outer.addView(top)
        val fmtLabel = if (name.endsWith(".aac", true)) "AAC مضغوط" else "WAV خام"
        outer.addView(label("$fmtLabel  •  " + formatDate(doc.lastModified()) + "  •  " + formatSize(doc.length()), 11f, Color.rgb(120, 131, 149)).apply { setPadding(0, dp(5), 0, 0) })
        val note = displayNote(name)
        if (note.isNotBlank()) outer.addView(label("ملحوظة: $note", 12f, Color.rgb(82, 96, 119)).apply { maxLines = 2; setPadding(0, dp(7), 0, 0) })
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; gravity = Gravity.CENTER_VERTICAL }
        actions.addView(smallAction("▶ تشغيل", Color.rgb(25, 145, 108), Color.WHITE) { selected = doc; playFile(doc) }, weightParams())
        actions.addView(smallAction("متابعة", Color.rgb(232, 238, 247), Color.rgb(35, 57, 87)) {
            if (isRecording || isPaused) toast("أنهِ التسجيل الحالي أولًا") else { selected = doc; beginCapture(doc, true) }
        }, weightParams())
        actions.addView(smallAction("ملحوظة", Color.rgb(232, 238, 247), Color.rgb(35, 57, 87)) { editDetails(name) }, weightParams())
        actions.addView(smallAction("حذف", Color.rgb(255, 236, 235), Color.rgb(179, 59, 54)) { confirmDelete(doc) }, weightParams())
        outer.addView(actions, topMargin(10))
        return outer
    }

    private fun editDetails(name: String) {
        val doc = findRecording(name) ?: return
        if (activeUri == doc.uri && (isRecording || isPaused)) {
            toast("أنهِ التسجيل قبل تغيير اسم الملف"); return
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(8), dp(4), 0) }
        val title = editField("اسم التسجيل", false).apply { setText(displayTitle(name)) }
        val note = editField("اكتب ملحوظتك هنا", true).apply { setText(displayNote(name)) }
        box.addView(title, matchWrap())
        box.addView(label("سيتم تغيير اسم الملف نفسه داخل مجلد التسجيلات.", 11f, Color.rgb(105, 117, 137)).apply { setPadding(0, dp(5), 0, 0) })
        box.addView(note, LinearLayout.LayoutParams(-1, dp(100)).apply { topMargin = dp(10) })
        AlertDialog.Builder(this).setTitle("اسم التسجيل والملحوظة").setView(box).setNegativeButton("إلغاء", null)
            .setPositiveButton("حفظ") { _, _ ->
                val entered = title.text.toString().trim().ifBlank { "تسجيل صوتي" }
                val safeBase = sanitizeFileBase(entered)
                val extension = if (name.endsWith(".aac", true)) ".aac" else ".wav"
                val newName = safeBase + extension
                val root = rootFolder()
                if (root == null) { toast("مجلد التسجيلات غير متاح"); return@setPositiveButton }
                val collision = root.findFile(newName)
                if (newName != name && collision != null && collision.uri != doc.uri) {
                    toast("يوجد ملف آخر بالاسم ده، اختَر اسمًا مختلفًا"); return@setPositiveButton
                }
                val oldFormat = prefs.getString("format:$name", if (extension == ".aac") "aac" else "wav") ?: "wav"
                val oldBitrate = prefs.getInt("bitrate:$name", 96000)
                val oldElapsed = prefs.getLong("elapsed:$name", 0L)
                val renamed = if (newName == name) true else doc.renameTo(newName)
                if (!renamed) { toast("تعذّر تغيير اسم الملف في مجلد الملفات"); return@setPositiveButton }
                val updated = root.findFile(newName) ?: doc
                prefs.edit()
                    .remove("title:$name").remove("note:$name").remove("format:$name")
                    .remove("bitrate:$name").remove("elapsed:$name")
                    .putString("title:$newName", entered)
                    .putString("note:$newName", note.text.toString().trim())
                    .putString("format:$newName", oldFormat)
                    .putInt("bitrate:$newName", oldBitrate)
                    .putLong("elapsed:$newName", oldElapsed).apply()
                selected = updated
                refreshLibrary()
                toast(if (newName == name) "تم حفظ الاسم والملحوظة" else "تم تغيير اسم الملف وحفظ الملحوظة")
            }.show()
    }

    private fun sanitizeFileBase(value: String): String {
        val cleaned = value.trim().map { ch ->
            if (ch.isLetterOrDigit() || ch == ' ' || ch == '-' || ch == '_') ch else '_'
        }.joinToString("").trim().replace(Regex("\\s+"), "_").trim('_', '.')
        return cleaned.take(64).ifBlank { "تسجيل_صوتي" }
    }

    private fun confirmDelete(doc: DocumentFile) {
        val name = doc.name ?: return
        if (activeUri == doc.uri && (isRecording || isPaused)) {
            toast("أنهِ التسجيل الحالي قبل حذفه"); return
        }
        AlertDialog.Builder(this).setTitle("حذف التسجيل؟").setMessage("سيتم حذف «${displayTitle(name)}» نهائيًا من مجلد الملفات.")
            .setNegativeButton("إلغاء", null).setPositiveButton("حذف") { _, _ ->
                if (selected?.uri == doc.uri) stopPlayer()
                if (doc.delete()) {
                    prefs.edit().remove("title:$name").remove("note:$name").remove("format:$name")
                        .remove("bitrate:$name").remove("elapsed:$name").apply()
                    if (selected?.uri == doc.uri) selected = null
                    refreshLibrary(); toast("تم حذف التسجيل من المجلد")
                } else toast("تعذّر حذف الملف")
            }.show()
    }

    private fun playFile(doc: DocumentFile) {
        stopPlayer()
        try {
            playbackBox.visibility = View.VISIBLE
            playbackTitle.text = displayTitle(doc.name ?: "")
            playbackButton.text = "Ⅱ  إيقاف مؤقت"
            val mp = MediaPlayer(); player = mp
            mp.setDataSource(this, doc.uri)
            mp.setOnPreparedListener {
                playbackSeek.max = it.duration; playbackSeek.progress = 0; it.start()
                playbackButton.text = "Ⅱ  إيقاف مؤقت"
                handler.removeCallbacks(progressTask); handler.post(progressTask)
            }
            mp.setOnCompletionListener { stopPlayer(); recordStatus.text = "انتهى تشغيل التسجيل" }
            mp.setOnErrorListener { _, _, _ -> stopPlayer(); toast("تعذّر تشغيل هذا التسجيل"); true }
            mp.prepareAsync(); recordStatus.text = "جارٍ تجهيز التسجيل للتشغيل…"
        } catch (_: Exception) { stopPlayer(); toast("تعذّر تشغيل الملف") }
    }

    private fun togglePlayback() {
        val mp = player ?: return
        try { if (mp.isPlaying) { mp.pause(); playbackButton.text = "▶  استكمال التشغيل" }
            else { mp.start(); playbackButton.text = "Ⅱ  إيقاف مؤقت"; handler.post(progressTask) } } catch (_: Exception) {}
    }
    private fun stopPlayer() {
        handler.removeCallbacks(progressTask); try { player?.release() } catch (_: Exception) {}
        player = null; if (::playbackBox.isInitialized) playbackBox.visibility = View.GONE
    }

    private fun displayTitle(name: String): String = prefs.getString("title:$name", null)?.takeIf { it.isNotBlank() } ?: name.substringBeforeLast(".")
    private fun displayNote(name: String): String = prefs.getString("note:$name", "") ?: ""
    private fun formatDuration(doc: DocumentFile): String = formatTime(durationMs(doc))
    private fun formatTime(ms: Long): String {
        val seconds = (ms / 1000L).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
    }
    private fun formatSize(bytes: Long): String = if (bytes < 1024L * 1024L) String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    private fun formatDate(timestamp: Long): String = SimpleDateFormat("dd/MM/yyyy  hh:mm a", Locale.getDefault()).format(Date(timestamp))

    private fun card() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; background = rounded(Color.WHITE, 20, Color.rgb(233, 238, 246)); setPadding(dp(15), dp(15), dp(15), dp(15)) }
    private fun sectionTitle(text: String) = label(text, 16f, Color.rgb(36, 51, 76), true).apply { setPadding(0, 0, 0, dp(10)) }
    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(color); gravity = Gravity.CENTER_VERTICAL
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private fun editField(hintText: String, multiline: Boolean) = EditText(this).apply {
        hint = hintText; textSize = 14f; setTextColor(Color.rgb(37, 51, 75)); setHintTextColor(Color.rgb(145, 154, 169))
        background = rounded(Color.rgb(247, 249, 252), 13, Color.rgb(231, 236, 244)); setPadding(dp(12), dp(9), dp(12), dp(9))
        layoutDirection = View.LAYOUT_DIRECTION_RTL; gravity = Gravity.RIGHT or (if (multiline) Gravity.TOP else Gravity.CENTER_VERTICAL)
        if (multiline) { minLines = 2; maxLines = 4; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        else { setSingleLine(true); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
    }
    private fun action(text: String, bg: Int, fg: Int, onClick: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 14f; typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        setTextColor(fg); background = rounded(bg, 15); isClickable = true; isFocusable = true; setOnClickListener { onClick() }
    }
    private fun smallAction(text: String, bg: Int, fg: Int, onClick: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 11f; typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        setTextColor(fg); background = rounded(bg, 10); isClickable = true; isFocusable = true
        setPadding(dp(2), dp(10), dp(2), dp(10)); setOnClickListener { onClick() }
    }
    private fun rounded(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); if (stroke != null) setStroke(dp(1), stroke)
    }
    private fun topMargin(value: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(value) }
    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2)
    private fun weightParams() = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(3); marginEnd = dp(3) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        handler.removeCallbacks(progressTask); stopPlayer(); super.onDestroy()
    }
}

private class WaveformView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(92, 210, 174); strokeWidth = 5f; strokeCap = Paint.Cap.ROUND }
    var isActive: Boolean = false
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val count = 40; val spacing = width.toFloat() / (count + 1); val center = height / 2f
        val time = SystemClock.uptimeMillis() / 260.0
        for (i in 0 until count) {
            val bar = (if (isActive) 7.0 + (sin(time + i * 0.73) * 0.5 + 0.5) * 21.0 else (5 + (i % 4) * 2).toDouble()).toFloat()
            val x = spacing * (i + 1); canvas.drawLine(x, center - bar, x, center + bar, paint)
        }
        if (isActive) postInvalidateDelayed(110)
    }
}
