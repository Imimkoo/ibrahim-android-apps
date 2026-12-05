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
import android.os.Build
import android.os.Bundle
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sin

class MainActivity : Activity() {
    private lateinit var folder: File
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
    private var destinationTreeUri: Uri? = null
    private val PICK_SAVE_FOLDER = 72

    private var recordings = mutableListOf<File>()
    private var selected: File? = null
    private var player: MediaPlayer? = null
    private var activeName: String? = null
    private var isRecording = false
    private var isPaused = false
    private var finishRequested = false
    private var segmentStartedAt = 0L
    private var elapsedBeforeSegment = 0L
    private var pendingStartName: String? = null
    private var pendingWasContinue = false
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("recording_details", MODE_PRIVATE) }

    private val progressTask = object : Runnable {
        override fun run() {
            if (isRecording) {
                val elapsed = elapsedBeforeSegment + (SystemClock.elapsedRealtime() - segmentStartedAt)
                timer.text = formatTime(elapsed)
                wave.isActive = true
                wave.invalidate()
                handler.postDelayed(this, 160)
            } else if (player != null) {
                try {
                    val p = player
                    if (p != null && p.isPlaying) {
                        playbackSeek.progress = p.currentPosition
                        handler.postDelayed(this, 350)
                    }
                } catch (_: Exception) {}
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
                    recordStatus.text = "التسجيل متوقف مؤقتًا — يمكنك المتابعة وقتما تحب"
                    name?.let { exportRecording(File(folder, it)) }
                    updateControls()
                    refreshLibrary()
                }
                RecordingService.EVENT_SAVED -> {
                    isRecording = false
                    isPaused = false
                    wave.isActive = false
                    if (finishRequested) {
                        activeName = null
                        elapsedBeforeSegment = 0L
                        timer.text = "00:00"
                    }
                    finishRequested = false
                    recordStatus.text = "تم حفظ التسجيل بأمان على جهازك"
                    name?.let { exportRecording(File(folder, it)) }
                    updateControls()
                    refreshLibrary()
                    if (name != null) selected = File(folder, name)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        folder = File(getExternalFilesDir(Environment.DIRECTORY_MUSIC), "VoiceRecorder")
        destinationTreeUri = prefs.getString("save_tree_uri", null)?.let { Uri.parse(it) }
        if (!folder.exists()) folder.mkdirs()
        window.statusBarColor = Color.rgb(246, 248, 252)
        window.navigationBarColor = Color.WHITE
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        buildScreen()
        refreshLibrary()
        updateControls()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(RecordingService.EVENT_SAVED)
            addAction(RecordingService.EVENT_PAUSED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(savedReceiver, filter, RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(savedReceiver, filter)
        }
    }

    override fun onStop() {
        try { unregisterReceiver(savedReceiver) } catch (_: Exception) {}
        super.onStop()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(246, 248, 252))
            isFillViewport = true
        }
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(20), dp(18), dp(28))
        }
        scroll.addView(page)
        setContentView(scroll)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        header.addView(TextView(this).apply {
            text = "صَوْت"
            textSize = 25f
            setTextColor(Color.rgb(28, 44, 75))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        header.addView(TextView(this).apply {
            text = "مسجّل صوتي"
            textSize = 18f
            setTextColor(Color.rgb(28, 44, 75))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(10), 0, 0, 0)
        })
        header.addView(label("يعمل دون إنترنت", 12f, Color.rgb(27, 132, 101), true).apply {
            background = rounded(Color.rgb(226, 245, 238), 30)
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) })
        page.addView(header)
        page.addView(label("تسجيلاتك وملاحظاتك في مكان واحد", 13f, Color.rgb(105, 117, 137)).apply {
            setPadding(0, dp(5), 0, dp(8))
        })

        val settingsCard = card()
        settingsCard.addView(sectionTitle("إعدادات التطبيق"))
        folderLabel = label(saveFolderDescription(), 12f, Color.rgb(105, 117, 137)).apply {
            setPadding(0, 0, 0, dp(8))
        }
        settingsCard.addView(folderLabel)
        settingsCard.addView(action("اختيار مكان حفظ التسجيلات", Color.rgb(232, 238, 247), Color.rgb(32, 54, 85)) {
            chooseSaveFolder()
        }, matchWrap())
        settingsCard.addView(action("عن التطبيق وصانعه", Color.rgb(232, 238, 247), Color.rgb(32, 54, 85)) {
            showAbout()
        }, topMargin(8))
        page.addView(settingsCard, topMargin(8))

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(25, 43, 75), Color.rgb(39, 64, 101))).apply {
                cornerRadius = dp(24).toFloat()
            }
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        hero.addView(label("مساحة التسجيل", 14f, Color.rgb(198, 213, 233), true))
        recordStatus = label("جاهز لتسجيل جديد", 14f, Color.WHITE).apply { setPadding(0, dp(10), 0, 0) }
        hero.addView(recordStatus)
        timer = TextView(this).apply {
            text = "00:00"
            textSize = 42f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(6))
        }
        hero.addView(timer)
        wave = WaveformView(this).apply { layoutParams = LinearLayout.LayoutParams(-1, dp(54)) }
        hero.addView(wave)
        hero.addView(label("WAV • صوت واضح • حفظ محلي", 12f, Color.rgb(190, 205, 226)).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        })
        page.addView(hero)

        val fieldsCard = card()
        fieldsCard.addView(sectionTitle("تفاصيل التسجيل الجديد"))
        titleInput = editField("اسم التسجيل — مثال: اجتماع العمل", false)
        noteInput = editField("اكتب ملحوظة تساعدك تفتكر محتوى التسجيل…", true)
        fieldsCard.addView(titleInput, matchWrap())
        fieldsCard.addView(noteInput, LinearLayout.LayoutParams(-1, dp(88)).apply { topMargin = dp(10) })
        page.addView(fieldsCard, topMargin(14))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER
        }
        controls.addView(action("●  تسجيل جديد", Color.rgb(25, 145, 108), Color.WHITE) {
            startNewRecording()
        }, LinearLayout.LayoutParams(0, dp(54), 1f).apply { marginEnd = dp(6) })
        pauseButton = action("Ⅱ  إيقاف مؤقت", Color.rgb(232, 238, 247), Color.rgb(32, 54, 85)) {
            togglePause()
        }
        controls.addView(pauseButton, LinearLayout.LayoutParams(0, dp(54), 1f).apply { marginStart = dp(6) })
        page.addView(controls, topMargin(12))
        page.addView(action("■  إنهاء وحفظ التسجيل", Color.rgb(255, 236, 235), Color.rgb(179, 59, 54)) {
            stopCapture()
        }, topMargin(8))

        playbackBox = card().apply { visibility = View.GONE }
        playbackBox.addView(sectionTitle("مشغّل التسجيل"))
        playbackTitle = label("—", 14f, Color.rgb(44, 59, 83), true)
        playbackBox.addView(playbackTitle)
        playbackSeek = SeekBar(this)
        playbackSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) try { player?.seekTo(progress) } catch (_: Exception) {}
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        playbackBox.addView(playbackSeek)
        playbackButton = action("Ⅱ  إيقاف مؤقت", Color.rgb(232, 238, 247), Color.rgb(32, 54, 85)) {
            togglePlayback()
        }
        playbackBox.addView(playbackButton, matchWrap())
        page.addView(playbackBox, topMargin(14))

        val libraryCard = card()
        val libraryHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        libraryHeader.addView(sectionTitle("مكتبة التسجيلات"), LinearLayout.LayoutParams(0, -2, 1f))
        countLabel = label("0 تسجيل", 12f, Color.rgb(27, 132, 101), true)
        libraryHeader.addView(countLabel)
        libraryCard.addView(libraryHeader)
        search = editField("ابحث بالاسم أو الملحوظة", false).apply {
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { refreshLibrary() }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        libraryCard.addView(search, topMargin(12))
        library = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        libraryCard.addView(library, topMargin(8))
        page.addView(libraryCard, topMargin(16))
        page.addView(label("خصوصيتك أولًا: لا يتم رفع التسجيلات إلى أي خدمة أو خادم.", 12f,
            Color.rgb(111, 122, 141)).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(18), dp(8), dp(4))
        })
    }

    private fun chooseSaveFolder() {
        if (isRecording || isPaused) { toast("أوقف التسجيل الحالي قبل تغيير مكان الحفظ"); return }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, PICK_SAVE_FOLDER)
    }

    @Deprecated("Deprecated in Android API; kept for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_SAVE_FOLDER && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                contentResolver.takePersistableUriPermission(uri, flags)
                destinationTreeUri = uri
                prefs.edit().putString("save_tree_uri", uri.toString()).apply()
                if (::folderLabel.isInitialized) folderLabel.text = saveFolderDescription()
                toast("تم اختيار مجلد الحفظ")
                exportAllRecordings()
            } catch (e: Exception) {
                toast("تعذّر اعتماد المجلد المختار: ${e.message ?: "خطأ غير معروف"}")
            }
        }
    }

    private fun saveFolderDescription(): String {
        val uri = destinationTreeUri ?: return "المكان الحالي: مجلد التطبيق الخاص. اختر مجلدًا آخر لنسخ التسجيلات إليه تلقائيًا."
        val root = DocumentFile.fromTreeUri(this, uri)
        return "مكان الحفظ المختار: ${root?.name ?: "المجلد المحدد"} — تُحفظ نسخة هناك بعد كل إيقاف مؤقت أو إنهاء."
    }

    private fun exportRecording(file: File) {
        val treeUri = destinationTreeUri ?: return
        if (!file.exists() || file.length() <= 44L) return
        Thread {
            try {
                val root = DocumentFile.fromTreeUri(this, treeUri) ?: return@Thread
                val old = root.findFile(file.name)
                if (old != null) old.delete()
                val target = root.createFile("audio/wav", file.name) ?: throw IllegalStateException("لم يمكن إنشاء الملف في المجلد")
                contentResolver.openOutputStream(target.uri, "wt")?.use { output ->
                    file.inputStream().use { input -> input.copyTo(output) }
                } ?: throw IllegalStateException("لم يمكن فتح ملف الحفظ")
                runOnUiThread { toast("تم حفظ نسخة في المجلد المختار") }
            } catch (e: Exception) {
                runOnUiThread { toast("تعذّر نسخ التسجيل للمجلد المختار: ${e.message ?: "خطأ"}") }
            }
        }.start()
    }

    private fun exportAllRecordings() {
        recordings.forEach { exportRecording(it) }
    }

    private fun deleteExportedRecording(name: String) {
        val uri = destinationTreeUri ?: return
        Thread {
            try { DocumentFile.fromTreeUri(this, uri)?.findFile(name)?.delete() } catch (_: Exception) {}
        }.start()
    }

    private fun showAbout() {
        AlertDialog.Builder(this)
            .setTitle("صَوْت | من إبراهيم")
            .setMessage("مسجّل صوت عربي بسيط وعملي.\n\nصُنع بكل حب بواسطة إبراهيم.\n\n• يعمل دون إنترنت\n• تسجيلاتك تبقى على جهازك\n• يمكنك اختيار مجلد لحفظ نسخة من تسجيلاتك\n\nشكرًا لاستخدامك صَوْت.")
            .setPositiveButton("تمام", null)
            .show()
    }

    private fun startNewRecording() {
        if (isRecording || isPaused) { toast("أنهِ التسجيل الحالي أولًا"); return }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val name = "audio_$stamp.wav"
        val enteredTitle = titleInput.text.toString().trim()
        val suggested = "تسجيل " + SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date())
        prefs.edit().putString("title:$name", enteredTitle.ifBlank { suggested })
            .putString("note:$name", noteInput.text.toString().trim()).apply()
        titleInput.setText("")
        noteInput.setText("")
        selected = File(folder, name)
        beginCapture(name, false)
    }

    private fun beginCapture(name: String, continuing: Boolean) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingStartName = name
            pendingWasContinue = continuing
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 41)
            return
        }
        activeName = name
        isPaused = false
        isRecording = true
        finishRequested = false
        segmentStartedAt = SystemClock.elapsedRealtime()
        wave.isActive = true
        recordStatus.text = if (continuing) "يتم استكمال التسجيل وإضافة الصوت إلى نفس الملف" else "يتم التسجيل الآن…"
        if (!continuing) elapsedBeforeSegment = 0L
        updateControls()
        handler.removeCallbacks(progressTask)
        handler.post(progressTask)
        val intent = Intent(this, RecordingService::class.java)
            .setAction(RecordingService.ACTION_START)
            .putExtra(RecordingService.EXTRA_NAME, name)
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        } catch (e: Exception) {
            isRecording = false
            wave.isActive = false
            updateControls()
            toast("تعذّر بدء التسجيل: " + (e.message ?: "تحقق من الإذن"))
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                pendingStartName?.let { beginCapture(it, pendingWasContinue) }
            } else toast("اسمح باستخدام الميكروفون حتى يعمل التسجيل")
            pendingStartName = null
        }
    }

    private fun togglePause() {
        val name = activeName
        if (name == null) { toast("ابدأ تسجيلًا جديدًا أولًا"); return }
        if (isRecording) {
            elapsedBeforeSegment += SystemClock.elapsedRealtime() - segmentStartedAt
            isRecording = false
            isPaused = true
            wave.isActive = false
            recordStatus.text = "جارٍ حفظ الجزء الحالي…"
            updateControls()
            startService(Intent(this, RecordingService::class.java).setAction(RecordingService.ACTION_PAUSE))
        } else if (isPaused) beginCapture(name, true)
    }

    private fun stopCapture() {
        if (activeName == null) { toast("لا يوجد تسجيل نشط"); return }
        if (isRecording) {
            finishRequested = true
            isRecording = false
            isPaused = false
            wave.isActive = false
            recordStatus.text = "جارٍ إنهاء التسجيل وحفظه…"
            updateControls()
            startService(Intent(this, RecordingService::class.java).setAction(RecordingService.ACTION_STOP))
        } else if (isPaused) {
            finishRequested = true
            activeName = null
            isPaused = false
            elapsedBeforeSegment = 0L
            timer.text = "00:00"
            recordStatus.text = "تم حفظ التسجيل"
            updateControls()
            refreshLibrary()
        }
    }

    private fun updateControls() {
        if (!::pauseButton.isInitialized) return
        pauseButton.text = when {
            isRecording -> "Ⅱ  إيقاف مؤقت"
            isPaused -> "▶  متابعة"
            else -> "Ⅱ  إيقاف مؤقت"
        }
        pauseButton.alpha = if (activeName == null) 0.55f else 1f
    }

    private fun refreshLibrary() {
        if (!::library.isInitialized) return
        recordings = (folder.listFiles()?.filter { it.isFile && it.extension.equals("wav", true) } ?: emptyList())
            .sortedByDescending { it.lastModified() }.toMutableList()
        countLabel.text = recordings.size.toString() + " تسجيل"
        library.removeAllViews()
        val q = if (::search.isInitialized) search.text.toString().trim().lowercase(Locale.getDefault()) else ""
        val shown = recordings.filter {
            displayTitle(it).lowercase(Locale.getDefault()).contains(q) ||
                displayNote(it).lowercase(Locale.getDefault()).contains(q) ||
                it.name.lowercase(Locale.getDefault()).contains(q)
        }
        if (shown.isEmpty()) {
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(28), dp(12), dp(28))
            }
            empty.addView(label(if (recordings.isEmpty()) "لسه مفيش تسجيلات" else "مفيش نتائج مطابقة",
                16f, Color.rgb(65, 79, 103), true).apply { gravity = Gravity.CENTER })
            empty.addView(label(if (recordings.isEmpty()) "ابدأ أول تسجيل، وهتلاقيه محفوظ هنا." else "جرّب كلمة بحث مختلفة.",
                13f, Color.rgb(125, 135, 151)).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, 0)
            })
            library.addView(empty)
            return
        }
        shown.forEach { file -> library.addView(recordingRow(file), topMargin(8)) }
    }

    private fun recordingRow(file: File): View {
        val chosen = selected?.name == file.name
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = rounded(if (chosen) Color.rgb(236, 245, 255) else Color.rgb(248, 250, 253),
                16, if (chosen) Color.rgb(83, 139, 204) else Color.rgb(232, 237, 245))
            setPadding(dp(13), dp(12), dp(13), dp(12))
            setOnClickListener {
                selected = file
                refreshLibrary()
            }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        top.addView(label(displayTitle(file), 15f, Color.rgb(36, 51, 76), true),
            LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(label(formatDuration(file), 12f, Color.rgb(27, 132, 101), true).apply {
            background = rounded(Color.rgb(225, 243, 236), 30)
            setPadding(dp(9), dp(5), dp(9), dp(5))
        })
        outer.addView(top)
        outer.addView(label(formatDate(file.lastModified()) + "  •  " + formatSize(file.length()),
            11f, Color.rgb(120, 131, 149)).apply { setPadding(0, dp(5), 0, 0) })
        val note = displayNote(file)
        if (note.isNotBlank()) outer.addView(label("ملحوظة: $note", 12f, Color.rgb(82, 96, 119)).apply {
            maxLines = 2
            setPadding(0, dp(7), 0, 0)
        })
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(smallAction("▶ تشغيل", Color.rgb(25, 145, 108), Color.WHITE) {
            selected = file
            playFile(file)
        }, weightParams())
        actions.addView(smallAction("متابعة", Color.rgb(232, 238, 247), Color.rgb(35, 57, 87)) {
            selected = file
            if (isRecording) toast("أنهِ التسجيل الحالي أولًا") else beginCapture(file.name, true)
        }, weightParams())
        actions.addView(smallAction("ملحوظة", Color.rgb(232, 238, 247), Color.rgb(35, 57, 87)) {
            editDetails(file)
        }, weightParams())
        actions.addView(smallAction("حذف", Color.rgb(255, 236, 235), Color.rgb(179, 59, 54)) {
            confirmDelete(file)
        }, weightParams())
        outer.addView(actions, topMargin(10))
        return outer
    }

    private fun editDetails(file: File) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(8), dp(4), 0)
        }
        val title = editField("اسم التسجيل", false).apply { setText(displayTitle(file)) }
        val note = editField("اكتب ملحوظتك هنا", true).apply { setText(displayNote(file)) }
        box.addView(title, matchWrap())
        box.addView(note, LinearLayout.LayoutParams(-1, dp(100)).apply { topMargin = dp(10) })
        AlertDialog.Builder(this).setTitle("تفاصيل التسجيل").setView(box)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حفظ") { _, _ ->
                val newTitle = title.text.toString().trim().ifBlank { "تسجيل صوتي" }
                prefs.edit().putString("title:${file.name}", newTitle)
                    .putString("note:${file.name}", note.text.toString().trim()).apply()
                refreshLibrary()
                toast("تم حفظ الاسم والملحوظة")
            }.show()
    }

    private fun confirmDelete(file: File) {
        AlertDialog.Builder(this).setTitle("حذف التسجيل؟")
            .setMessage("سيتم حذف «" + displayTitle(file) + "» نهائيًا من الهاتف.")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حذف") { _, _ ->
                if (selected?.name == file.name) stopPlayer()
                if (file.delete()) {
                    deleteExportedRecording(file.name)
                    prefs.edit().remove("title:${file.name}").remove("note:${file.name}").apply()
                    if (selected?.name == file.name) selected = null
                    refreshLibrary()
                    toast("تم حذف التسجيل")
                } else toast("تعذّر حذف الملف")
            }.show()
    }

    private fun playFile(file: File) {
        stopPlayer()
        try {
            playbackBox.visibility = View.VISIBLE
            playbackTitle.text = displayTitle(file)
            playbackButton.text = "Ⅱ  إيقاف مؤقت"
            val mp = MediaPlayer()
            player = mp
            mp.setDataSource(file.absolutePath)
            mp.setOnPreparedListener {
                playbackSeek.max = it.duration
                playbackSeek.progress = 0
                it.start()
                playbackButton.text = "Ⅱ  إيقاف مؤقت"
                handler.removeCallbacks(progressTask)
                handler.post(progressTask)
            }
            mp.setOnCompletionListener {
                stopPlayer()
                recordStatus.text = "انتهى تشغيل التسجيل"
            }
            mp.setOnErrorListener { _, _, _ ->
                stopPlayer()
                toast("تعذّر تشغيل هذا التسجيل")
                true
            }
            mp.prepareAsync()
            recordStatus.text = "جارٍ تجهيز التسجيل للتشغيل…"
        } catch (_: Exception) {
            stopPlayer()
            toast("تعذّر تشغيل الملف")
        }
    }

    private fun togglePlayback() {
        val mp = player ?: return
        try {
            if (mp.isPlaying) {
                mp.pause()
                playbackButton.text = "▶  استكمال التشغيل"
            } else {
                mp.start()
                playbackButton.text = "Ⅱ  إيقاف مؤقت"
                handler.post(progressTask)
            }
        } catch (_: Exception) {}
    }

    private fun stopPlayer() {
        handler.removeCallbacks(progressTask)
        try { player?.release() } catch (_: Exception) {}
        player = null
        if (::playbackBox.isInitialized) playbackBox.visibility = View.GONE
    }

    private fun displayTitle(file: File): String =
        prefs.getString("title:${file.name}", null)?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
    private fun displayNote(file: File): String = prefs.getString("note:${file.name}", "") ?: ""

    private fun formatDuration(file: File): String {
        val bytes = (file.length() - 44).coerceAtLeast(0)
        val seconds = bytes / (44100L * 2L)
        return formatTime(seconds * 1000L)
    }
    private fun formatTime(ms: Long): String {
        val seconds = (ms / 1000L).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
    }
    private fun formatSize(bytes: Long): String =
        if (bytes < 1024L * 1024L) String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    private fun formatDate(timestamp: Long): String =
        SimpleDateFormat("dd/MM/yyyy  hh:mm a", Locale.getDefault()).format(Date(timestamp))

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        background = rounded(Color.WHITE, 20, Color.rgb(233, 238, 246))
        setPadding(dp(15), dp(15), dp(15), dp(15))
    }
    private fun sectionTitle(text: String) = label(text, 16f, Color.rgb(36, 51, 76), true).apply {
        setPadding(0, 0, 0, dp(10))
    }
    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER_VERTICAL
            if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
    private fun editField(hintText: String, multiline: Boolean) =
        EditText(this).apply {
            hint = hintText
            textSize = 14f
            setTextColor(Color.rgb(37, 51, 75))
            setHintTextColor(Color.rgb(145, 154, 169))
            background = rounded(Color.rgb(247, 249, 252), 13, Color.rgb(231, 236, 244))
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.RIGHT or (if (multiline) Gravity.TOP else Gravity.CENTER_VERTICAL)
            if (multiline) {
                minLines = 2
                maxLines = 4
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            } else {
                setSingleLine(true)
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            }
        }
    private fun action(text: String, bg: Int, fg: Int, onClick: () -> Unit) =
        TextView(this).apply {
            this.text = text
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(fg)
            background = rounded(bg, 15)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    private fun smallAction(text: String, bg: Int, fg: Int, onClick: () -> Unit) =
        TextView(this).apply {
            this.text = text
            textSize = 11f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(fg)
            background = rounded(bg, 10)
            isClickable = true
            isFocusable = true
            setPadding(dp(2), dp(10), dp(2), dp(10))
            setOnClickListener { onClick() }
        }
    private fun rounded(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }
    private fun topMargin(value: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(value) }
    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2)
    private fun weightParams() = LinearLayout.LayoutParams(0, -2, 1f).apply {
        marginStart = dp(3)
        marginEnd = dp(3)
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        handler.removeCallbacks(progressTask)
        stopPlayer()
        super.onDestroy()
    }
}

private class WaveformView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(92, 210, 174)
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }
    var isActive: Boolean = false
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val count = 40
        val spacing = width.toFloat() / (count + 1)
        val center = height / 2f
        val time = SystemClock.uptimeMillis() / 260.0
        for (i in 0 until count) {
            val bar = (if (isActive) 7.0 + (sin(time + i * 0.73) * 0.5 + 0.5) * 21.0 else (5 + (i % 4) * 2).toDouble()).toFloat()
            val x = spacing * (i + 1)
            canvas.drawLine(x, center - bar, x, center + bar, paint)
        }
        if (isActive) postInvalidateDelayed(110)
    }
}
