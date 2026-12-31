package com.ibrahim.voicerecorder

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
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
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var page: LinearLayout
    private lateinit var rootScroll: ScrollView
    private lateinit var library: LinearLayout
    private lateinit var search: EditText
    private lateinit var recordStatus: TextView
    private lateinit var timer: TextView
    private lateinit var wave: WaveformView
    private lateinit var playbackBox: LinearLayout
    private lateinit var playbackButton: TextView
    private lateinit var playbackClose: TextView
    private lateinit var playbackTimeLabel: TextView
    private lateinit var playbackTitle: TextView
    private lateinit var playbackSpeedButton: TextView
    private lateinit var pauseCaption: TextView
    private lateinit var detailsToggle: TextView
    private lateinit var detailsFields: LinearLayout
    private lateinit var playbackSeek: SeekBar
    private lateinit var countLabel: TextView
    private lateinit var categoryFilterButton: TextView
    private lateinit var titleInput: EditText
    private lateinit var noteInput: EditText
    private lateinit var pauseButton: TextView
    private lateinit var formatBadge: TextView
    private lateinit var recordButton: TextView
    private lateinit var stopButton: TextView
    private var darkMode = false
    private var inputLevel = 0f
    private var libraryRequest = 0
    private var libraryLoadError = false
    private var showAllRecordings = false
    private var pendingNewFile = false
    private var detailsExpanded = false
    private val uncategorizedFilter = "__uncategorized__"
    private val PICK_CATEGORY_IMAGE = 73
    private val PICK_AUDIO_FILE = 74
    private var pendingCategoryEditorName: String? = null
    private var pendingCategoryDraftName: String? = null
    private var pendingCategoryDraftEmoji: String? = null
    private var pendingCategoryDraftImage: String? = null
    private var savedCategoriesCache: List<String>? = null
    private val categoryMembershipCache = HashMap<String, Set<String>>()
    private var categoryCountsDirty = true
    private var cachedCategoryCounts: Map<String, Int> = emptyMap()
    private var cachedUnassignedCount = 0
    private var filterRenderTaskPending = false
    private var categoryManagerDialog: AlertDialog? = null
    private var recordingCategoryDialog: AlertDialog? = null
    private var categoryEditorDialog: AlertDialog? = null
    private var categoryEditorSaveCompleted = false
    private var launchingCategoryImagePicker = false
    private var reopenControlPanelAfterEditor = false
    private var reopenAssignmentAfterEditor: String? = null
    private val categoryImageExecutor = Executors.newFixedThreadPool(2)
    private val playbackIoExecutor = Executors.newSingleThreadExecutor()
    private val fileIoExecutor = Executors.newSingleThreadExecutor()
    private val deferredLibraryRender = object : Runnable {
        override fun run() { renderLibrary() }
    }
    private val searchRenderTask = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) renderLibrary()
        }
    }
    private val searchTextByName = HashMap<String, String>()
    private val categoryBitmapCache = object : LinkedHashMap<String, Bitmap>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > 32
    }
    private var activePlaybackUri: Uri? = null
    private var activePlaybackIsExternal = false
    private var activePlaybackLabel = ""
    private var playbackSpeedIndex = 0
    private val playbackSpeeds = floatArrayOf(1f, 1.25f, 1.5f, 2f)
    private var isPlayerPrepared = false
    private var preloadedPlayer: MediaPlayer? = null
    private var preloadedUri: Uri? = null
    private var preloadedReady = false
    private var recordingSizes: Map<String, Long> = emptyMap()
    private var recordingDates: Map<String, Long> = emptyMap()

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
    private var isPreparingRecording = false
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
                    try {
                        if (p.isPlaying) {
                            playbackSeek.progress = p.currentPosition
                            updatePlaybackTime(p.currentPosition.toLong(), p.duration.toLong())
                            handler.postDelayed(this, 350)
                        }
                    } catch (_: Exception) {}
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
                    inputLevel = 0f
                    wave.isActive = false
                    wave.setLevel(0f)
                    updateControls()
                    refreshLibrary()
                }
                RecordingService.EVENT_SAVED -> {
                    isRecording = false
                    isPaused = false
                    inputLevel = 0f
                    wave.isActive = false
                    wave.setLevel(0f)
                    if (finishRequested || (name != null && name == activeName)) {
                        activeName = null
                        activeUri = null
                        activeFormat = "wav"
                        elapsedBeforeSegment = 0L
                        timer.text = "00:00"
                    }
                    finishRequested = false
                    updateControls()
                    refreshLibrary()
                    name?.let { selected = findRecording(it); refreshLibrary() }
                }
                RecordingService.EVENT_RESUMED -> {
                    isRecording = true
                    isPaused = false
                    inputLevel = 0f
                    wave.setLevel(0f)
                    updateControls()
                    handler.removeCallbacks(progressTask); handler.post(progressTask)
                }
                RecordingService.EVENT_LEVEL -> {
                    inputLevel = intent?.getFloatExtra(RecordingService.EXTRA_LEVEL, 0f) ?: 0f
                    if (::wave.isInitialized) wave.setLevel(inputLevel)
                    updateAudioIndicator()
                }
                RecordingService.EVENT_ERROR -> {
                    isRecording = false
                    isPaused = false
                    inputLevel = 0f
                    wave.setLevel(0f)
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
        darkMode = prefs.getBoolean("dark_mode", false)
        applySystemBars()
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
            addAction(RecordingService.EVENT_LEVEL)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(savedReceiver, filter, RECEIVER_NOT_EXPORTED)
        else { @Suppress("DEPRECATION") registerReceiver(savedReceiver, filter) }
    }
    override fun onStop() {
        try { unregisterReceiver(savedReceiver) } catch (_: Exception) {}
        super.onStop()
    }

    private fun buildScreen() {
        rootScroll = ScrollView(this).apply { setBackgroundColor(backgroundColor()); isFillViewport = true }
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(16), dp(12), dp(16), dp(26))
        }
        rootScroll.addView(page); setContentView(rootScroll)

        val stage = card().apply {
            tag = "stage"
            setPadding(dp(18), dp(17), dp(18), dp(16))
            background = rounded(stageColor(), 25, borderColor())
        }
        val stageHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        recordStatus = label(if (isRecording) "●  يسجّل" else if (isPaused) "Ⅱ  متوقف مؤقتًا" else "جاهز",
            11f, if (isRecording) recordColor() else secondaryTextColor(), true).apply { tag = "status" }
        stageHeader.addView(recordStatus, LinearLayout.LayoutParams(0, -2, 1f))
        formatBadge = label(formatShortLabel() + "  ▾", 10f, accentColor(), true).apply {
            tag = "formatBadge"
            background = rounded(accentSoftColor(), 30)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            contentDescription = "فتح لوحة التحكم"
            isClickable = true
            isFocusable = true
            if (Build.VERSION.SDK_INT >= 26) tooltipText = "لوحة التحكم"
            setOnClickListener { showCategoryManagerDialog() }
        }
        stageHeader.addView(formatBadge)
        stage.addView(stageHeader)

        timer = TextView(this).apply {
            text = if (isRecording) formatTime(elapsedBeforeSegment + SystemClock.elapsedRealtime() - segmentStartedAt) else formatTime(elapsedBeforeSegment)
            textSize = 44f; setTextColor(if (darkMode) Color.WHITE else primaryTextColor())
            tag = "recordTimer"
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER; letterSpacing = 0.02f
            setPadding(0, dp(5), 0, dp(6))
        }
        stage.addView(label("مدة التسجيل", 10f, secondaryTextColor()).apply { gravity = Gravity.CENTER; setPadding(0, dp(13), 0, 0) })
        stage.addView(timer)
        wave = WaveformView(this, accentColor()).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(26)); isActive = isRecording
            setLevel(inputLevel)
        }
        stage.addView(wave)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR; setPadding(0, dp(12), 0, 0)
        }
        val pauseGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        pauseButton = iconAction(if (isPaused) "▶" else "Ⅱ", controlColor(), primaryTextColor(), 44,
            if (isPaused) "متابعة التسجيل" else "إيقاف مؤقت") { togglePause() }
        pauseGroup.addView(pauseButton, LinearLayout.LayoutParams(dp(44), dp(44)))
        pauseCaption = label(if (isPaused) "متابعة" else "إيقاف مؤقت", 9f, secondaryTextColor()).apply { gravity = Gravity.CENTER; setPadding(0, dp(3), 0, 0) }
        pauseGroup.addView(pauseCaption)
        controls.addView(pauseGroup, LinearLayout.LayoutParams(0, -2, 1f))
        val recordGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        recordButton = iconAction("●", recordColor(), Color.WHITE, 58, "بدء تسجيل جديد") { startNewRecording() }
        recordGroup.addView(recordButton, LinearLayout.LayoutParams(dp(58), dp(58)))
        recordGroup.addView(label("تسجيل", 9f, secondaryTextColor()).apply { gravity = Gravity.CENTER; setPadding(0, dp(3), 0, 0) })
        controls.addView(recordGroup, LinearLayout.LayoutParams(0, -2, 1f))
        val stopGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        stopButton = iconAction("■", controlColor(), primaryTextColor(), 44, "إنهاء وحفظ التسجيل") { stopCapture() }
        stopGroup.addView(stopButton, LinearLayout.LayoutParams(dp(44), dp(44)))
        stopGroup.addView(label("إنهاء", 9f, secondaryTextColor()).apply { gravity = Gravity.CENTER; setPadding(0, dp(3), 0, 0) })
        controls.addView(stopGroup, LinearLayout.LayoutParams(0, -2, 1f))
        stage.addView(controls)

        detailsToggle = action("＋ اسم وملحوظة (اختياري)", controlColor(), primaryTextColor()) {
            detailsExpanded = !detailsExpanded
            detailsFields.visibility = if (detailsExpanded) View.VISIBLE else View.GONE
            detailsToggle.text = if (detailsExpanded) "− إخفاء التفاصيل" else "＋ اسم وملحوظة (اختياري)"
        }
        stage.addView(detailsToggle, topMargin(12))
        detailsFields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        titleInput = editField("اسم التسجيل (اختياري)", false).apply {
            textSize = 14f; minHeight = dp(44); setPadding(dp(12), dp(7), dp(12), dp(7))
        }
        noteInput = editField("ملاحظة (اختياري)", false).apply {
            textSize = 13f; minHeight = dp(42); setPadding(dp(12), dp(7), dp(12), dp(7))
        }
        detailsFields.addView(titleInput, matchWrap())
        detailsFields.addView(noteInput, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
        stage.addView(detailsFields, topMargin(8))
        page.addView(stage)

        val libraryCard = card().apply { setPadding(dp(13), dp(13), dp(13), dp(13)) }
        val libHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        libHeader.addView(label("التسجيلات", 16f, primaryTextColor(), true), LinearLayout.LayoutParams(0, -2, 1f))
        countLabel = label("0", 11f, secondaryTextColor(), true).apply {
            tag = "chip"
            background = rounded(controlColor(), 30); setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        libHeader.addView(countLabel)
        libHeader.addView(iconAction("↻", controlColor(), primaryTextColor(), 36, "تحديث التسجيلات") { refreshLibrary() },
            LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(7) })
        libraryCard.addView(libHeader)
        search = editField("⌕   ابحث في التسجيلات", false).apply {
            textSize = 13f; minHeight = dp(42); setPadding(dp(11), dp(6), dp(11), dp(6))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    showAllRecordings = false
                    handler.removeCallbacks(searchRenderTask)
                    handler.postDelayed(searchRenderTask, 40)
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        val searchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        searchRow.addView(search, LinearLayout.LayoutParams(0, -2, 1f))
        searchRow.addView(iconAction("×", controlColor(), primaryTextColor(), 38, "مسح البحث") { search.setText("") },
            LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(6) })
        libraryCard.addView(searchRow, topMargin(10))

        // Persistent audio player: it stays below search and is independent of recording rows.
        playbackBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            tag = "inlinePlayer"
            background = rounded(controlColor(), 15, borderColor())
            setPadding(dp(10), dp(9), dp(10), dp(8))
            visibility = View.VISIBLE
        }
        val playbackHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        playbackTitle = label("المشغّل جاهز — اختر ملفًا صوتيًا", 12f, primaryTextColor(), true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        playbackHeader.addView(playbackTitle, LinearLayout.LayoutParams(0, -2, 1f))
        playbackHeader.addView(
            action("＋ فتح ملف صوتي", accentSoftColor(), accentColor()) { chooseAudioFile() },
            LinearLayout.LayoutParams(-2, dp(36)).apply { marginStart = dp(4) }
        )
        playbackBox.addView(playbackHeader)

        val playerControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        fun playerControlParams(width: Int) = LinearLayout.LayoutParams(dp(width), dp(38)).apply {
            marginStart = dp(3)
            marginEnd = dp(3)
            topMargin = dp(7)
        }
        playerControls.addView(
            iconAction("−15", controlColor(), primaryTextColor(), 38, "رجوع 15 ثانية") { seekPlaybackBy(-15) },
            playerControlParams(43)
        )
        playbackButton = iconAction("▶", accentSoftColor(), accentColor(), 40, "تشغيل") {
            togglePlayback()
        }.apply {
            tag = "playbackAction"
            isEnabled = false
            alpha = 0.42f
        }
        playerControls.addView(playbackButton, playerControlParams(43))
        playerControls.addView(
            iconAction("+15", controlColor(), primaryTextColor(), 38, "تقديم 15 ثانية") { seekPlaybackBy(15) },
            playerControlParams(43)
        )
        playbackSpeedButton = action("1×", controlColor(), primaryTextColor()) {
            cyclePlaybackSpeed()
        }.apply {
            textSize = 12f
            isEnabled = false
            alpha = 0.42f
        }
        playerControls.addView(playbackSpeedButton, playerControlParams(52))
        playbackClose = iconAction("×", controlColor(), primaryTextColor(), 38, "إغلاق المشغّل") {
            stopPlayer()
            renderLibrary()
            preloadLatestRecording()
        }.apply {
            isEnabled = false
            alpha = 0.42f
        }
        playerControls.addView(playbackClose, playerControlParams(38))
        playbackBox.addView(playerControls)

        val playbackSeekRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        playbackSeek = SeekBar(this).apply {
            max = 0
            isEnabled = false
            progressTintList = android.content.res.ColorStateList.valueOf(accentColor())
            thumbTintList = android.content.res.ColorStateList.valueOf(accentColor())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        try {
                            if (isPlayerPrepared) player?.seekTo(progress)
                            updatePlaybackTime(progress.toLong(), (player?.duration ?: 0).toLong())
                        } catch (_: Exception) {}
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        playbackSeekRow.addView(playbackSeek, LinearLayout.LayoutParams(0, dp(38), 1f))
        playbackTimeLabel = label("00:00 / 00:00", 10f, secondaryTextColor()).apply {
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_LTR
            setPadding(dp(5), 0, dp(3), 0)
        }
        playbackSeekRow.addView(playbackTimeLabel)
        playbackBox.addView(playbackSeekRow)
        libraryCard.addView(playbackBox, topMargin(8))

        categoryFilterButton = action(categoryFilterSummary(), accentSoftColor(), accentColor()) {
            showCategoryManagerDialog()
        }
        libraryCard.addView(categoryFilterButton, topMargin(8))
        library = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        libraryCard.addView(library, topMargin(7)); page.addView(libraryCard, topMargin(12))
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
        if (requestCode == PICK_CATEGORY_IMAGE) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) {
                try {
                    val granted = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    contentResolver.takePersistableUriPermission(uri, granted or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    pendingCategoryDraftImage = uri.toString()
                } catch (_: Exception) { toast("تعذّر حفظ صلاحية الصورة") }
            }
            launchingCategoryImagePicker = false
            showCategoryEditor(
                pendingCategoryEditorName,
                pendingCategoryDraftName,
                pendingCategoryDraftEmoji,
                pendingCategoryDraftImage
            )
            return
        }
        if (requestCode == PICK_AUDIO_FILE) {
            if (resultCode != RESULT_OK) return
            val audioUri = data?.data ?: return
            val readGrant = data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION
            if (readGrant != 0) {
                try { contentResolver.takePersistableUriPermission(audioUri, readGrant) }
                catch (_: Exception) { /* A temporary picker grant is still enough for this session. */ }
            }
            playAudioUri(audioUri, audioFileName(audioUri), external = true)
            return
        }
        if (requestCode != PICK_SAVE_FOLDER || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            contentResolver.takePersistableUriPermission(uri, flags)
            val root = DocumentFile.fromTreeUri(this, uri) ?: throw IllegalStateException("المجلد غير متاح")
            if (!root.isDirectory || !root.canWrite()) throw IllegalStateException("اختر مجلدًا يمكن الكتابة بداخله")
            treeUri = uri
            prefs.edit().putString("save_tree_uri", uri.toString()).apply()
            migrateLegacyRecordings(root)
            refreshLibrary()
            toast("تم اعتماد المجلد — التسجيلات الجديدة ستُحفظ فيه مباشرة")
        } catch (e: Exception) { toast("تعذّر اختيار المجلد: ${e.message ?: "خطأ غير معروف"}") }
    }

    private fun chooseAudioFile() {
        if (isRecording || isPaused) {
            toast("أنهِ التسجيل الحالي أولًا قبل تشغيل ملف صوتي")
            return
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, PICK_AUDIO_FILE)
        } catch (_: Exception) {
            toast("لا يوجد تطبيق متاح لاختيار الملفات الصوتية")
        }
    }

    private fun audioFileName(uri: Uri): String {
        val resolvedName = try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        } catch (_: Exception) { null }
        return resolvedName
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "ملف صوتي"
    }

    private fun migrateLegacyRecordings(root: DocumentFile) {
        Thread({
            val oldFiles = try {
                legacyFolder.listFiles()?.filter { it.isFile && it.extension.equals("wav", true) } ?: emptyList()
            } catch (_: Exception) { emptyList() }
            if (oldFiles.isEmpty()) return@Thread
            var moved = 0
            for (old in oldFiles) {
                try {
                    val existing = root.findFile(old.name)
                    if (existing != null && existing.length() == old.length() && existing.length() > 44L) {
                        old.delete(); moved++; continue
                    }
                    val target = existing ?: root.createFile("audio/wav", old.name) ?: continue
                    contentResolver.openOutputStream(target.uri, "wt")?.use { out ->
                        old.inputStream().use { it.copyTo(out) }
                    } ?: continue
                    if (target.length() == old.length() && target.length() > 44L) {
                        old.delete(); moved++
                    }
                } catch (_: Exception) {}
            }
            if (moved > 0) runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    refreshLibrary()
                    toast("تم نقل $moved تسجيل قديم إلى المجلد المختار")
                }
            }
        }, "Sawt-Legacy-Migration").start()
    }

    private fun saveFolderDescription(): String {
        val root = treeUri?.let { DocumentFile.fromTreeUri(this, it) }
        return if (root != null) "المجلد الحالي: ${root.name ?: "المجلد المختار"} — الملفات تُكتب هنا مباشرة."
        else "لم يتم اختيار مجلد بعد. اختر مجلدًا في ذاكرة الهاتف أولًا."
    }

    private fun showAbout() {
        dialogBuilder().setTitle("صَوْت | من إبراهيم")
            .setMessage("مسجّل صوت عربي بسيط وعملي.\n\nصُنع بكل حب بواسطة إبراهيم.\n\n• التسجيل يُكتب مباشرة في مجلدك\n• المتابعة تكمل نفس الملف\n• لا يحتفظ التطبيق بنسخة صوتية ثانية")
            .setPositiveButton("تمام", null).show()
    }

    private fun selectedFormat(): String = prefs.getString("record_format", "aac") ?: "aac"
    private fun selectedBitrate(): Int = prefs.getInt("aac_bitrate", 96000).let {
        when (it) { 64000 -> 64000; 128000 -> 128000; else -> 96000 }
    }
    private fun formatShortLabel(): String =
        if (selectedFormat() == "aac") "AAC  ·  " + (selectedBitrate() / 1000) + " kbps" else "WAV"
    private fun updateFormatSummary() {
        if (::formatBadge.isInitialized) formatBadge.text = formatShortLabel() + "  ▾"
    }

    private fun showSettingsDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(4), dp(8), dp(4), 0)
        }
        var dialog: AlertDialog? = null
        val folderButton = action("▣   مجلد الحفظ: " + folderShortName(), controlColor(), primaryTextColor()) {
            dialog?.dismiss(); chooseSaveFolder()
        }
        box.addView(folderButton, matchWrap())
        box.addView(action("◉   صيغة التسجيل: " + if (selectedFormat() == "aac") "AAC" else "WAV",
            controlColor(), primaryTextColor()) { chooseFormat() }, topMargin(8))
        if (selectedFormat() == "aac") box.addView(action("⌁   جودة الصوت: " + (selectedBitrate() / 1000) + " kbps",
            controlColor(), primaryTextColor()) { chooseQuality() }, topMargin(8))
        box.addView(action(if (darkMode) "☀  المظهر النهاري" else "☾  المظهر الليلي",
            controlColor(), primaryTextColor()) {
            dialog?.dismiss()
            toggleTheme()
            showSettingsDialog()
        }, topMargin(8))
        dialog = dialogBuilder().setTitle("إعدادات التسجيل").setView(box).setPositiveButton("تم", null).create()
        dialog.show()
    }

    private fun chooseFormat() {
        val choices = arrayOf("AAC  ·  مضغوط ويوفر المساحة", "WAV  ·  صوت خام وحجم أكبر")
        dialogBuilder().setTitle("صيغة التسجيل")
            .setSingleChoiceItems(choices, if (selectedFormat() == "wav") 1 else 0) { dialog, which ->
                prefs.edit().putString("record_format", if (which == 0) "aac" else "wav").apply()
                updateFormatSummary(); dialog.dismiss()
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun chooseQuality() {
        val rates = intArrayOf(64000, 96000, 128000)
        val choices = arrayOf("64 kbps  ·  أصغر حجم", "96 kbps  ·  متوازن", "128 kbps  ·  جودة أعلى")
        val selectedIndex = when (selectedBitrate()) { 64000 -> 0; 128000 -> 2; else -> 1 }
        dialogBuilder().setTitle("جودة تسجيل AAC")
            .setSingleChoiceItems(choices, selectedIndex) { dialog, which ->
                prefs.edit().putInt("aac_bitrate", rates[which]).apply()
                updateFormatSummary(); dialog.dismiss()
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun durationMs(doc: DocumentFile, fileSize: Long = doc.length()): Long {
        val name = doc.name ?: return 0L
        return if (name.endsWith(".aac", true)) {
            val rate = prefs.getInt("bitrate:$name", prefs.getInt("aac_bitrate", 96000)).coerceAtLeast(32000)
            fileSize * 8_000L / rate
        } else ((fileSize - 44L).coerceAtLeast(0L) / 88200L) * 1000L
    }

    private fun rootFolder(): DocumentFile? = treeUri?.let { DocumentFile.fromTreeUri(this, it) }
    private fun findRecording(name: String): DocumentFile? =
        recordings.firstOrNull { it.name == name && it.isFile }
            ?: rootFolder()?.findFile(name)?.takeIf { it.isFile }
    private fun startNewRecording() {
        val root = rootFolder()
        if (root == null) { toast("اختَر مجلد التسجيلات أولًا"); chooseSaveFolder(); return }
        if (isRecording || isPaused || isPreparingRecording) {
            toast("انتظر انتهاء العملية الحالية"); return
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val format = selectedFormat()
        val extension = if (format == "aac") "aac" else "wav"
        val mime = if (format == "aac") "audio/aac" else "audio/wav"
        val name = "audio_${stamp}.$extension"
        val enteredTitle = titleInput.text.toString().trim()
        val enteredNote = noteInput.text.toString().trim()
        val suggested = "تسجيل " + SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date())
        val categories = HashSet(defaultRecordingCategories())
        val bitrate = selectedBitrate()

        isPreparingRecording = true
        recordStatus.text = "جارٍ تجهيز ملف التسجيل…"
        updateControls()
        try {
            fileIoExecutor.execute {
                val doc = try { root.createFile(mime, name) } catch (_: Exception) { null }
                runOnUiThread {
                    if (isFinishing || isDestroyed) {
                        if (doc != null) fileIoExecutor.execute { try { doc.delete() } catch (_: Exception) {} }
                        return@runOnUiThread
                    }
                    isPreparingRecording = false
                    if (doc == null) {
                        recordStatus.text = "تعذّر إنشاء ملف التسجيل"
                        updateControls()
                        toast("لم يمكن إنشاء الملف في المجلد المختار")
                        return@runOnUiThread
                    }
                    prefs.edit().putString("title:$name", enteredTitle.ifBlank { suggested })
                        .putString("note:$name", enteredNote)
                        .putStringSet("categories_for:$name", categories)
                        .putString("format:$name", format).putInt("bitrate:$name", bitrate)
                        .putLong("elapsed:$name", 0L).apply()
                    titleInput.setText("")
                    noteInput.setText("")
                    detailsExpanded = false
                    detailsFields.visibility = View.GONE
                    detailsToggle.text = "＋ اسم وملحوظة (اختياري)"
                    selected = doc
                    updateControls()
                    beginCapture(doc, false)
                }
            }
        } catch (_: Exception) {
            isPreparingRecording = false
            updateControls()
            toast("تعذّر بدء تجهيز التسجيل")
        }
    }

    private fun beginCapture(doc: DocumentFile, continuing: Boolean) {
        if (player != null) stopPlayer()
        releasePreloadedPlayer()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingStart = Pair(doc.name ?: "recording.wav", doc.uri)
            pendingNewFile = !continuing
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
                pendingNewFile = false
                if (doc != null) beginCapture(doc, doc.length() > 44L)
            } else {
                if (pendingNewFile && pending != null) {
                    DocumentFile.fromSingleUri(this, pending.second)?.delete()
                    val name = pending.first
                    prefs.edit().remove("title:$name").remove("note:$name")
                        .remove("categories_for:$name").remove("category:$name")
                        .remove("format:$name").remove("bitrate:$name").remove("elapsed:$name").apply()
                }
                pendingNewFile = false
                toast("لازم تسمح باستخدام الميكروفون للتسجيل")
            }
        }
    }

    private fun togglePause() {
        val name = activeName ?: run { toast("ابدأ تسجيلًا جديدًا أو اختر تسجيلًا للمتابعة"); return }
        if (isRecording) {
            elapsedBeforeSegment += (SystemClock.elapsedRealtime() - segmentStartedAt).coerceAtLeast(0L)
            timer.text = formatTime(elapsedBeforeSegment)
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
                finishRequested = false; activeName = null; activeUri = null; isPaused = false
                elapsedBeforeSegment = 0L; timer.text = "00:00"; recordStatus.text = "READY"
                updateControls(); refreshLibrary()
            }
        }
    }

    private fun updateControls() {
        if (!::pauseButton.isInitialized) return
        pauseButton.text = if (isPaused) "▶" else "Ⅱ"
        pauseButton.contentDescription = if (isPaused) "متابعة التسجيل" else "إيقاف مؤقت"
        if (::pauseCaption.isInitialized) pauseCaption.text = if (isPaused) "متابعة" else "إيقاف مؤقت"
        pauseButton.alpha = if (activeName == null) 0.42f else 1f
        pauseButton.isEnabled = activeName != null
        val busy = isRecording || isPaused || finishRequested || isPreparingRecording
        if (::recordButton.isInitialized) {
            recordButton.isEnabled = !busy && activeName == null
            recordButton.alpha = if (busy || activeName != null) 0.4f else 1f
        }
        if (::stopButton.isInitialized) {
            val canStop = isRecording || isPaused || finishRequested
            stopButton.isEnabled = canStop
            stopButton.alpha = if (canStop) 1f else 0.4f
        }
        if (::recordStatus.isInitialized) {
            recordStatus.text = when { isPreparingRecording -> "جارٍ تجهيز ملف التسجيل…"; isRecording -> "●  يسجّل"; isPaused -> "Ⅱ  متوقف مؤقتًا"; else -> "جاهز" }
            recordStatus.setTextColor(if (isRecording) recordColor() else secondaryTextColor())
        }
        if (::wave.isInitialized) {
            wave.isActive = isRecording
            if (!isRecording) wave.setLevel(0f)
            wave.invalidate()
        }
        updateAudioIndicator()
    }

    private fun updateAudioIndicator() {
        if (!::recordStatus.isInitialized) return
        val label = when {
            isPreparingRecording -> "جارٍ تجهيز ملف التسجيل…"
            isRecording && inputLevel >= 0.035f -> "●  صوت"
            isRecording -> "●  يسجّل"
            isPaused -> "Ⅱ  متوقف مؤقتًا"
            else -> "جاهز"
        }
        if (recordStatus.text.toString() != label) recordStatus.text = label
        recordStatus.setTextColor(if (isRecording) recordColor() else secondaryTextColor())
    }

    private fun refreshLibrary() {
        if (!::library.isInitialized) return
        val request = ++libraryRequest
        val root = rootFolder()
        if (root == null) {
            recordings.clear()
            libraryLoadError = false
            countLabel.text = "0"
            renderLibrary()
            return
        }
        countLabel.text = "…"
        fileIoExecutor.execute {
            var failed = false
            val found = try {
                root.listFiles().filter {
                    it.isFile && (it.name?.endsWith(".wav", true) == true || it.name?.endsWith(".aac", true) == true)
                }.map { doc -> Triple(doc, doc.length(), doc.lastModified()) }
                    .sortedByDescending { it.third }
            } catch (_: Exception) {
                failed = true
                emptyList()
            }
            val validCategories = (prefs.getStringSet("categories", emptySet()) ?: emptySet()).toSet()
            val searchIndex = HashMap<String, String>()
            found.forEach { item ->
                val name = item.first.name ?: return@forEach
                val title = prefs.getString("title:" + name, null)?.takeIf { it.isNotBlank() }
                    ?: name.substringBeforeLast(".")
                val note = prefs.getString("note:" + name, "") ?: ""
                val stored = prefs.getStringSet("categories_for:" + name, null)
                val assigned = if (stored != null) stored.intersect(validCategories)
                    else setOfNotNull(prefs.getString("category:" + name, "")?.trim()
                        ?.takeIf { it.isNotBlank() && it in validCategories })
                searchIndex[name] = listOf(title, note, name, assigned.joinToString(" "))
                    .joinToString(" ").lowercase(Locale.getDefault())
            }
            runOnUiThread {
                if (request != libraryRequest || isFinishing || isDestroyed) return@runOnUiThread
                if (activePlaybackUri != null && !activePlaybackIsExternal && found.none { it.first.uri == activePlaybackUri }) stopPlayer()
                recordings = found.map { it.first }.toMutableList()
                categoryMembershipCache.clear()
                invalidateCategoryCounts()
                searchTextByName.clear()
                searchTextByName.putAll(searchIndex)
                recordingSizes = found.associate { it.first.uri.toString() to it.second }
                recordingDates = found.associate { it.first.uri.toString() to it.third }
                libraryLoadError = failed
                countLabel.text = recordings.size.toString()
                renderLibrary()
                if (!isRecording && !isPaused) preloadLatestRecording()
            }
        }
    }

    private fun rebuildSearchTextCache() {
        searchTextByName.clear()
        recordings.forEach { doc ->
            val name = doc.name ?: return@forEach
            val text = listOf(
                displayTitle(name),
                displayNote(name),
                name,
                recordingCategories(name).joinToString(" ")
            ).joinToString(" ").lowercase(Locale.getDefault())
            searchTextByName[name] = text
        }
    }

    private fun updateSearchTextEntry(recordingName: String) {
        val text = listOf(
            displayTitle(recordingName),
            displayNote(recordingName),
            recordingName,
            recordingCategories(recordingName).joinToString(" ")
        ).joinToString(" ").lowercase(Locale.getDefault())
        searchTextByName[recordingName] = text
    }

    private fun renderLibrary() {
        if (!::library.isInitialized) return
        library.removeAllViews()
        val q = if (::search.isInitialized) search.text.toString().trim().lowercase(Locale.getDefault()) else ""
        val searchMatches = recordings.filter { doc ->
            val name = doc.name ?: ""
            q.isBlank() || (searchTextByName[name] ?: name.lowercase(Locale.getDefault())).contains(q)
        }
        val categoryFilters = selectedCategoryFilters()
        val shown = searchMatches.filter { doc ->
            if (categoryFilters.isEmpty()) true
            else {
                val assigned = recordingCategories(doc.name ?: "")
                if (assigned.isEmpty()) uncategorizedFilter in categoryFilters
                else assigned.any { it in categoryFilters }
            }
        }
        if (::countLabel.isInitialized) countLabel.text = shown.size.toString()
        updateCategoryFilterButton()

        if (shown.isEmpty()) {
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(28), dp(12), dp(28))
            }
            val heading = when {
                libraryLoadError -> "تعذّر فتح مجلد التسجيلات"
                recordings.isEmpty() -> "لسه مفيش تسجيلات"
                categoryFilters.isNotEmpty() && searchMatches.isNotEmpty() -> "مفيش تسجيلات في التصنيفات المحددة"
                else -> "مفيش نتائج مطابقة"
            }
            val detail = when {
                libraryLoadError -> "راجع صلاحية مجلد التسجيلات من الإعدادات، وبعدها حدّث القائمة."
                treeUri == null -> "اختَر مجلد حفظ التسجيلات من الإعدادات للبدء."
                recordings.isEmpty() -> "ابدأ أول تسجيل، وهتلاقيه محفوظ هنا."
                categoryFilters.isNotEmpty() && searchMatches.isNotEmpty() -> "غيّر اختيارات التصنيفات أو فعّل «كل التسجيلات»."
                else -> "جرّب كلمة بحث مختلفة أو امسح البحث."
            }
            empty.addView(label(heading, 15f, primaryTextColor(), true).apply { gravity = Gravity.CENTER })
            empty.addView(label(detail, 12f, secondaryTextColor()).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0)
            })
            library.addView(empty)
            return
        }
        val visible = if (!showAllRecordings) shown.take(30) else shown
        visible.forEach { library.addView(recordingRow(it), topMargin(8)) }
        if (shown.size > visible.size) {
            val remainingLabel = if (q.isBlank()) "عرض باقي التسجيلات" else "عرض باقي نتائج البحث"
            library.addView(action(remainingLabel + " (" + (shown.size - visible.size) + ")", controlColor(), primaryTextColor()) {
                showAllRecordings = true
                renderLibrary()
            }, topMargin(8))
        }
    }

    private fun recordingRow(doc: DocumentFile): View {
        val name = doc.name ?: return label("—", 12f, secondaryTextColor())
        val fileKey = doc.uri.toString()
        val fileSize = recordingSizes[fileKey] ?: 0L
        val fileDate = recordingDates[fileKey] ?: 0L
        val chosen = selected?.uri == doc.uri
        val isThisPlaying = activePlaybackUri == doc.uri
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            tag = if (chosen || isThisPlaying) "rowSelected" else "row"
            background = rounded(if (chosen || isThisPlaying) selectedRowColor() else controlColor(), 17, borderColor())
            setPadding(dp(11), dp(10), dp(11), dp(10))
            setOnClickListener {
                selected = doc
                playFile(doc)
            }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val assignedCategories = recordingCategories(name)
        val fileMark = categoryIconView(assignedCategories.firstOrNull(), dp(42)).apply {
            contentDescription = if (assignedCategories.isEmpty()) "إضافة تصنيف للتسجيل" else
                "تصنيفات التسجيل: " + assignedCategories.joinToString("، ")
            isClickable = true
            isFocusable = true
            setOnClickListener { showRecordingCategoryDialog(name) }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
        }
        top.addView(fileMark)
        val titleBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(9), 0, 0, 0)
        }
        titleBlock.addView(label(displayTitle(name), 13f, primaryTextColor(), true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val fmt = if (name.endsWith(".aac", true)) "AAC" else "WAV"
        val categoryMeta = when {
            assignedCategories.isEmpty() -> "  ·  بدون تصنيف"
            assignedCategories.size <= 2 -> "  ·  " + assignedCategories.joinToString("، ")
            else -> "  ·  " + assignedCategories.size + " تصنيفات"
        }
        val metadata = fmt + "  ·  " + formatDuration(doc, fileSize) + "  ·  " + formatSize(fileSize) + categoryMeta
        titleBlock.addView(label(metadata, 10f, secondaryTextColor()).apply { setPadding(0, dp(4), 0, 0) })
        top.addView(titleBlock, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(label(formatDate(fileDate), 9f, secondaryTextColor()))
        outer.addView(top)

        val note = displayNote(name)
        if (note.isNotBlank()) outer.addView(label(note, 10f, secondaryTextColor()).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(7), 0, 0)
        })

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        actions.addView(smallAction("↻", controlColor(), primaryTextColor(), "استكمال التسجيل") {
            if (isRecording || isPaused) toast("أنهِ التسجيل الحالي أولًا")
            else { selected = doc; beginCapture(doc, true) }
        }, compactActionParams())
        actions.addView(smallAction("✎", controlColor(), primaryTextColor(), "تعديل الاسم والملحوظة") {
            editDetails(name)
        }, compactActionParams())
        actions.addView(smallAction("⌫", dangerSoftColor(), dangerColor(), "حذف") {
            confirmDelete(doc)
        }, compactActionParams())
        outer.addView(actions, LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(8) })
        return outer
    }

    private fun editDetails(name: String) {
        val doc = findRecording(name) ?: return
        if (activePlaybackUri == doc.uri) stopPlayer()
        if (activeUri == doc.uri && (isRecording || isPaused)) {
            toast("أنهِ التسجيل قبل تغيير اسم الملف"); return
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(8), dp(4), 0) }
        val title = editField("اسم التسجيل", false).apply { setText(displayTitle(name)) }
        val note = editField("اكتب ملحوظتك هنا", true).apply { setText(displayNote(name)) }
        box.addView(title, matchWrap())
        box.addView(label("لتعديل التصنيفات اضغط على صورة التصنيف في بطاقة التسجيل.", 11f, secondaryTextColor())
            .apply { setPadding(0, dp(5), 0, 0) })
        box.addView(note, LinearLayout.LayoutParams(-1, dp(100)).apply { topMargin = dp(10) })
        val dialog = dialogBuilder().setTitle("تفاصيل التسجيل").setView(box)
            .setNegativeButton("إلغاء", null).setPositiveButton("حفظ", null).create()
        dialog.setOnShowListener {
            val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            save.setOnClickListener {
                val entered = title.text.toString().trim().ifBlank { "تسجيل صوتي" }
                val noteValue = note.text.toString().trim()
                val safeBase = sanitizeFileBase(entered)
                val extension = if (name.endsWith(".aac", true)) ".aac" else ".wav"
                val newName = safeBase + extension
                val root = rootFolder()
                if (root == null) { toast("مجلد التسجيلات غير متاح"); return@setOnClickListener }
                val oldFormat = prefs.getString("format:$name", if (extension == ".aac") "aac" else "wav") ?: "wav"
                val oldBitrate = prefs.getInt("bitrate:$name", 96000)
                val oldElapsed = prefs.getLong("elapsed:$name", 0L)
                val assigned = recordingCategories(name)
                save.isEnabled = false
                save.text = "جارٍ الحفظ…"
                try {
                    fileIoExecutor.execute {
                        var failure: String? = null
                        var updated: DocumentFile? = null
                        try {
                            val collision = root.findFile(newName)
                            if (newName != name && collision != null && collision.uri != doc.uri) {
                                failure = "يوجد ملف آخر بالاسم ده، اختَر اسمًا مختلفًا"
                            } else {
                                val renamed = if (newName == name) true else doc.renameTo(newName)
                                if (!renamed) failure = "تعذّر تغيير اسم الملف في مجلد التسجيلات"
                                else {
                                    updated = root.findFile(newName) ?: doc
                                    prefs.edit()
                                        .remove("title:$name").remove("note:$name")
                                        .remove("categories_for:$name").remove("category:$name")
                                        .remove("format:$name").remove("bitrate:$name").remove("elapsed:$name")
                                        .putString("title:$newName", entered)
                                        .putString("note:$newName", noteValue)
                                        .putStringSet("categories_for:$newName", HashSet(assigned))
                                        .putString("format:$newName", oldFormat)
                                        .putInt("bitrate:$newName", oldBitrate)
                                        .putLong("elapsed:$newName", oldElapsed).apply()
                                }
                            }
                        } catch (_: Exception) {
                            failure = "تعذّر حفظ التعديلات. حاول مرة أخرى."
                        }
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            if (failure != null || updated == null) {
                                save.isEnabled = true
                                save.text = "حفظ"
                                toast(failure ?: "تعذّر حفظ التسجيل")
                            } else {
                                categoryMembershipCache.remove(name)
                                categoryMembershipCache[newName] = assigned
                                invalidateCategoryCounts()
                                selected = updated
                                refreshLibrary()
                                dialog.dismiss()
                                toast(if (newName == name) "تم حفظ الاسم والملحوظة" else "تم تغيير اسم الملف وحفظ تفاصيله")
                            }
                        }
                    }
                } catch (_: Exception) {
                    save.isEnabled = true
                    save.text = "حفظ"
                    toast("تعذّر بدء عملية الحفظ")
                }
            }
        }
        dialog.show()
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
        val dialog = dialogBuilder().setTitle("حذف التسجيل؟")
            .setMessage("سيتم حذف «${displayTitle(name)}» نهائيًا من مجلد الملفات.")
            .setNegativeButton("إلغاء", null).setPositiveButton("حذف", null).create()
        dialog.setOnShowListener {
            val delete = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            delete.setOnClickListener {
                if (activePlaybackUri == doc.uri) stopPlayer()
                delete.isEnabled = false
                delete.text = "جارٍ الحذف…"
                try {
                    fileIoExecutor.execute {
                        val removed = try { doc.delete() } catch (_: Exception) { false }
                        if (removed) {
                            prefs.edit().remove("title:$name").remove("note:$name").remove("categories_for:$name")
                                .remove("category:$name").remove("format:$name").remove("bitrate:$name")
                                .remove("elapsed:$name").apply()
                        }
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            if (removed) {
                                categoryMembershipCache.remove(name)
                                invalidateCategoryCounts()
                                if (selected?.uri == doc.uri) selected = null
                                dialog.dismiss()
                                refreshLibrary()
                                toast("تم حذف التسجيل من المجلد")
                            } else {
                                delete.isEnabled = true
                                delete.text = "حذف"
                                toast("تعذّر حذف الملف")
                            }
                        }
                    }
                } catch (_: Exception) {
                    delete.isEnabled = true
                    delete.text = "حذف"
                    toast("تعذّر بدء عملية الحذف")
                }
            }
        }
        dialog.show()
    }

    private fun savedCategories(): List<String> {
        savedCategoriesCache?.let { return it }
        val loaded = (prefs.getStringSet("categories", emptySet()) ?: emptySet())
            .map { it.trim() }.filter { it.isNotBlank() }
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
        savedCategoriesCache = loaded
        return loaded
    }

    private fun invalidateCategoryCounts() { categoryCountsDirty = true }

    private fun invalidateCategoryCaches(clearMembership: Boolean = true) {
        savedCategoriesCache = null
        if (clearMembership) categoryMembershipCache.clear()
        categoryCountsDirty = true
        rebuildSearchTextCache()
    }

    private fun defaultRecordingCategories(): Set<String> =
        (prefs.getStringSet("default_categories", emptySet()) ?: emptySet()).toSet()
            .intersect(savedCategories().toSet())

    private fun recordingCategories(recordingName: String): Set<String> {
        categoryMembershipCache[recordingName]?.let { return it }
        val valid = savedCategories().toSet()
        val stored = prefs.getStringSet("categories_for:" + recordingName, null)
        val result = if (stored != null) stored.toSet().intersect(valid) else {
            val legacy = prefs.getString("category:" + recordingName, "")?.trim().orEmpty()
            if (legacy.isBlank() || legacy !in valid) emptySet()
            else {
                prefs.edit().putStringSet("categories_for:" + recordingName, setOf(legacy))
                    .remove("category:" + recordingName).apply()
                setOf(legacy)
            }
        }
        categoryMembershipCache[recordingName] = result
        return result
    }

    private fun setRecordingCategories(recordingName: String, categories: Set<String>) {
        val normalized = categories.intersect(savedCategories().toSet()).toSet()
        prefs.edit().putStringSet(
            "categories_for:" + recordingName,
            HashSet(normalized)
        ).remove("category:" + recordingName).apply()
        categoryMembershipCache[recordingName] = normalized
        invalidateCategoryCounts()
        updateSearchTextEntry(recordingName)
    }

    private fun ensureCategoryCounts() {
        if (!categoryCountsDirty) return
        val counts = HashMap<String, Int>()
        var unassigned = 0
        recordings.forEach { doc ->
            val assigned = recordingCategories(doc.name ?: "")
            if (assigned.isEmpty()) unassigned++
            else assigned.forEach { category -> counts[category] = (counts[category] ?: 0) + 1 }
        }
        cachedCategoryCounts = counts
        cachedUnassignedCount = unassigned
        categoryCountsDirty = false
    }

    private fun categoryCount(category: String): Int {
        ensureCategoryCounts()
        return cachedCategoryCounts[category] ?: 0
    }

    private fun unassignedCount(): Int {
        ensureCategoryCounts()
        return cachedUnassignedCount
    }

    private fun scheduleLibraryRender() {
        handler.removeCallbacks(deferredLibraryRender)
        handler.postDelayed(deferredLibraryRender, 16)
    }

    private fun categoryEmoji(category: String): String =
        prefs.getString("category_icon:$category", "📁")?.takeIf { it.isNotBlank() } ?: "📁"

    private fun categoryImageUri(category: String): String? =
        prefs.getString("category_image:$category", null)?.takeIf { it.isNotBlank() }

    private fun categoryIconView(category: String?, sizePx: Int): View {
        val image = category?.let { categoryImageUri(it) }
        if (image.isNullOrBlank()) {
            return label(if (category == null) "🎙️" else categoryEmoji(category), 20f, accentColor(), true).apply {
                gravity = Gravity.CENTER
                background = rounded(accentSoftColor(), 13)
                tag = "accentTile"
                minWidth = sizePx
                minHeight = sizePx
            }
        }
        return imageIconView(image, sizePx)
    }

    private fun imageIconView(uriText: String, sizePx: Int): ImageView =
        ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(accentSoftColor(), 13)
            clipToOutline = true
            tag = uriText
            loadCategoryImage(this, uriText)
        }

    private fun loadCategoryImage(target: ImageView, uriText: String) {
        synchronized(categoryBitmapCache) {
            categoryBitmapCache[uriText]?.let { cached ->
                target.setImageBitmap(cached)
                return
            }
        }
        try {
            categoryImageExecutor.execute {
                synchronized(categoryBitmapCache) {
                    categoryBitmapCache[uriText]?.let { cached ->
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed && target.tag == uriText) target.setImageBitmap(cached)
                        }
                        return@execute
                    }
                }
                var bitmap: android.graphics.Bitmap? = null
                try {
                    val uri = Uri.parse(uriText)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    val longest = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
                    val sample = Integer.highestOneBit((longest / 256).coerceAtLeast(1)).coerceAtLeast(1)
                    val options = BitmapFactory.Options().apply { inSampleSize = sample }
                    contentResolver.openInputStream(uri)?.use { bitmap = BitmapFactory.decodeStream(it, null, options) }
                } catch (_: Exception) {}
                if (bitmap != null) synchronized(categoryBitmapCache) {
                    categoryBitmapCache[uriText] = bitmap!!
                }
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && target.tag == uriText && bitmap != null) {
                        target.setImageBitmap(bitmap)
                    }
                }
            }
        } catch (_: Exception) {}
    }

    private fun selectedCategoryFilters(): Set<String> {
        val valid = savedCategories().toSet() + uncategorizedFilter
        return (prefs.getStringSet("category_filters", emptySet()) ?: emptySet()).toSet().intersect(valid)
    }

    private fun saveCategoryFilters(filters: Set<String>) {
        prefs.edit().putStringSet("category_filters", HashSet(filters)).apply()
    }

    private fun categoryFilterSummary(): String {
        val filters = selectedCategoryFilters()
        if (filters.isEmpty()) return "☷   كل التسجيلات والتصنيفات"
        val selected = filters.filter { it != uncategorizedFilter }
        val unassigned = uncategorizedFilter in filters
        if (selected.isEmpty()) return "☷   بدون تصنيف"
        if (selected.size == 1 && !unassigned) return "☷   " + selected.first()
        return "☷   " + (selected.size + if (unassigned) 1 else 0) + " تصنيفات محددة"
    }

    private fun updateCategoryFilterButton() {
        if (::categoryFilterButton.isInitialized) categoryFilterButton.text = categoryFilterSummary()
    }

    private fun showRecordingCategoryDialog(recordingName: String) {
        if (recordingCategoryDialog?.isShowing == true) return
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(4), dp(5), dp(4), 0)
        }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val scroll = ScrollView(this).apply { addView(list, ViewGroup.LayoutParams(-1, -2)) }
        content.addView(scroll, LinearLayout.LayoutParams(-1, dp(300)))
        val selectedNow = recordingCategories(recordingName).toMutableSet()
        val checks = mutableListOf<Pair<String, CheckBox>>()
        savedCategories().forEach { category ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                background = rounded(controlColor(), 13, borderColor())
                setPadding(dp(7), dp(3), dp(7), dp(3))
            }
            val check = CheckBox(this).apply {
                text = category
                textSize = 14f
                setTextColor(primaryTextColor())
                buttonTintList = android.content.res.ColorStateList.valueOf(accentColor())
                isChecked = category in selectedNow
                minHeight = dp(46)
            }
            check.setOnCheckedChangeListener { _, checked ->
                if (checked) selectedNow.add(category) else selectedNow.remove(category)
                setRecordingCategories(recordingName, selectedNow)
                scheduleLibraryRender()
            }
            row.addView(check, LinearLayout.LayoutParams(0, dp(46), 1f))
            row.addView(categoryIconView(category, dp(38)), LinearLayout.LayoutParams(dp(38), dp(38)))
            list.addView(row, topMargin(5))
            checks.add(category to check)
        }
        if (checks.isEmpty()) {
            list.addView(label("لا توجد تصنيفات بعد", 12f, secondaryTextColor())
                .apply { setPadding(dp(3), dp(12), dp(3), dp(12)) })
        }
        content.addView(action("＋  تصنيف جديد", accentSoftColor(), accentColor()) {
            reopenAssignmentAfterEditor = recordingName
            recordingCategoryDialog?.dismiss()
            handler.postDelayed({ showCategoryEditor() }, 60)
        }, topMargin(7))
        val dialog = dialogBuilder().setTitle("تصنيفات التسجيل")
            .setView(content).create()
        recordingCategoryDialog = dialog
        dialog.setOnDismissListener {
            if (recordingCategoryDialog === dialog) recordingCategoryDialog = null
        }
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()
    }

    private fun showCategoryEditor(
        existingName: String? = null,
        draftName: String? = null,
        draftEmoji: String? = null,
        draftImage: String? = null
    ) {
        if (categoryEditorDialog?.isShowing == true) return
        val oldName = existingName
        val nameInput = editField("اسم التصنيف", false).apply {
            setText(draftName ?: oldName.orEmpty())
        }
        val emojiInput = editField("إيموجي أو رمز", false).apply {
            setText(draftEmoji ?: oldName?.let { categoryEmoji(it) } ?: "📁")
            textSize = 22f
            gravity = Gravity.CENTER
            setSingleLine(true)
        }
        var chosenImage = draftImage ?: oldName?.let { categoryImageUri(it) }.orEmpty()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(4), dp(8), dp(4), 0)
        }

        val iconFrame = FrameLayout(this).apply {
            background = rounded(accentSoftColor(), 13, borderColor())
            clipToOutline = true
            contentDescription = "اختيار صورة التصنيف"
            isClickable = true
            isFocusable = true
        }
        val iconImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
            tag = ""
        }
        val iconEmoji = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 27f
            setTextColor(accentColor())
        }
        val clearImage = TextView(this).apply {
            text = "×"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(Color.rgb(70, 78, 90), 20)
            contentDescription = "إزالة الصورة"
            visibility = View.GONE
            isClickable = true
            isFocusable = true
        }
        iconFrame.addView(iconImage, FrameLayout.LayoutParams(-1, -1))
        iconFrame.addView(iconEmoji, FrameLayout.LayoutParams(-1, -1))
        iconFrame.addView(clearImage, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.START))

        fun updateIconPreview() {
            if (chosenImage.isBlank()) {
                iconImage.visibility = View.GONE
                iconEmoji.visibility = View.VISIBLE
                iconEmoji.text = emojiInput.text.toString().ifBlank { "📁" }
                clearImage.visibility = View.GONE
            } else {
                iconEmoji.visibility = View.GONE
                iconImage.visibility = View.VISIBLE
                iconImage.tag = chosenImage
                clearImage.visibility = View.VISIBLE
                loadCategoryImage(iconImage, chosenImage)
            }
        }
        emojiInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (chosenImage.isBlank()) iconEmoji.text = s?.toString().orEmpty().ifBlank { "📁" }
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        updateIconPreview()

        var editorDialog: AlertDialog? = null
        fun launchImagePicker() {
            pendingCategoryEditorName = oldName
            pendingCategoryDraftName = nameInput.text.toString().trim()
            pendingCategoryDraftEmoji = emojiInput.text.toString().trim().ifBlank { "📁" }
            pendingCategoryDraftImage = chosenImage
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
            try {
                launchingCategoryImagePicker = true
                editorDialog?.dismiss()
                startActivityForResult(intent, PICK_CATEGORY_IMAGE)
            } catch (_: Exception) {
                launchingCategoryImagePicker = false
                toast("مفيش تطبيق متاح لاختيار الصور")
                showCategoryEditor(oldName, pendingCategoryDraftName, pendingCategoryDraftEmoji, pendingCategoryDraftImage)
            }
        }
        iconFrame.setOnClickListener { launchImagePicker() }
        clearImage.setOnClickListener {
            chosenImage = ""
            updateIconPreview()
        }

        val iconRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        iconRow.addView(emojiInput, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(9) })
        iconRow.addView(iconFrame, LinearLayout.LayoutParams(dp(62), dp(62)))
        box.addView(nameInput, matchWrap())
        box.addView(iconRow, topMargin(9))

        val dialog = dialogBuilder().setTitle(if (oldName == null) "تصنيف جديد" else "تعديل التصنيف")
            .setView(box).setNegativeButton("إلغاء", null).setPositiveButton("حفظ", null).create()
        editorDialog = dialog
        categoryEditorDialog = dialog
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val newName = nameInput.text.toString().trim().take(32)
                val emoji = emojiInput.text.toString().trim().ifBlank { "📁" }.take(8)
                if (newName.isBlank()) {
                    toast("اكتب اسم التصنيف")
                    return@setOnClickListener
                }
                if (savedCategories().any { it.equals(newName, true) && !it.equals(oldName, true) }) {
                    toast("التصنيف ده موجود بالفعل")
                    return@setOnClickListener
                }
                val categories = savedCategories().toMutableList()
                if (oldName == null) categories.add(newName)
                else if (oldName != newName) {
                    val index = categories.indexOf(oldName)
                    if (index >= 0) categories[index] = newName else categories.add(newName)
                }
                val editor = prefs.edit().putStringSet("categories", HashSet(categories))
                if (oldName != null && oldName != newName) {
                    prefs.all.forEach { (key, value) ->
                        if (key.startsWith("categories_for:") && value is Set<*>) {
                            val updated = value.filterIsInstance<String>().toMutableSet()
                            if (updated.remove(oldName)) {
                                updated.add(newName)
                                editor.putStringSet(key, HashSet(updated))
                            }
                        } else if (key.startsWith("category:") && value == oldName) editor.remove(key)
                    }
                    val filters = selectedCategoryFilters().toMutableSet()
                    if (filters.remove(oldName)) filters.add(newName)
                    editor.putStringSet("category_filters", HashSet(filters))
                    val defaults = defaultRecordingCategories().toMutableSet()
                    if (defaults.remove(oldName)) defaults.add(newName)
                    editor.putStringSet("default_categories", HashSet(defaults))
                    editor.remove("category_icon:" + oldName).remove("category_image:" + oldName)
                }
                editor.putString("category_icon:" + newName, emoji)
                if (chosenImage.isBlank()) editor.remove("category_image:" + newName)
                else editor.putString("category_image:" + newName, chosenImage)
                editor.apply()
                invalidateCategoryCaches()
                pendingCategoryEditorName = null
                pendingCategoryDraftName = null
                pendingCategoryDraftEmoji = null
                pendingCategoryDraftImage = null
                scheduleLibraryRender()
                categoryEditorSaveCompleted = true
                toast(if (oldName == null) "تم إنشاء التصنيف" else "تم حفظ التصنيف")
                dialog.dismiss()
            }
        }
        dialog.setOnDismissListener {
            if (categoryEditorDialog === dialog) categoryEditorDialog = null
            if (categoryEditorSaveCompleted) {
                categoryEditorSaveCompleted = false
                val assignmentTarget = reopenAssignmentAfterEditor
                val reopenPanel = reopenControlPanelAfterEditor
                reopenAssignmentAfterEditor = null
                reopenControlPanelAfterEditor = false
                handler.postDelayed({
                    if (!isFinishing && !isDestroyed) {
                        if (assignmentTarget != null) showRecordingCategoryDialog(assignmentTarget)
                        else if (reopenPanel) showCategoryManagerDialog()
                    }
                }, 70)
            } else if (!launchingCategoryImagePicker) {
                reopenAssignmentAfterEditor = null
                reopenControlPanelAfterEditor = false
            }
        }
        dialog.show()
    }

    private fun confirmDeleteCategory(category: String) {
        var deleted = false
        val dialog = dialogBuilder().setTitle("حذف التصنيف؟")
            .setMessage("هيتشال التصنيف من التسجيلات، من غير حذف أي ملف صوتي.")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حذف") { _, _ ->
                val editor = prefs.edit()
                prefs.all.forEach { (key, value) ->
                    if (key.startsWith("categories_for:") && value is Set<*>) {
                        val updated = value.filterIsInstance<String>().toMutableSet()
                        if (updated.remove(category)) editor.putStringSet(key, HashSet(updated))
                    } else if (key.startsWith("category:") && value == category) editor.remove(key)
                }
                val categories = savedCategories().filterNot { it == category }
                val filters = selectedCategoryFilters().toMutableSet().apply { remove(category) }
                val defaults = defaultRecordingCategories().toMutableSet().apply { remove(category) }
                editor.putStringSet("categories", HashSet(categories))
                    .putStringSet("category_filters", HashSet(filters))
                    .putStringSet("default_categories", HashSet(defaults))
                    .remove("category_icon:" + category).remove("category_image:" + category)
                    .apply()
                invalidateCategoryCaches()
                scheduleLibraryRender()
                deleted = true
                toast("تم حذف التصنيف من غير حذف أي تسجيل")
            }.create()
        dialog.setOnDismissListener {
            if (deleted) handler.postDelayed({ showCategoryManagerDialog() }, 70)
        }
        dialog.show()
    }

    private fun showCategoryManagerDialog() {
        if (categoryManagerDialog?.isShowing == true) return
        ensureCategoryCounts()

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(4), dp(5), dp(4), 0)
        }

        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val categorySearch = editField("ابحث عن تصنيف", false).apply {
            textSize = 13f
            minHeight = dp(42)
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }
        val addButton = smallAction("＋", accentSoftColor(), accentColor(), "إضافة تصنيف") {
            reopenControlPanelAfterEditor = true
            categoryManagerDialog?.dismiss()
            handler.postDelayed({ showCategoryEditor() }, 70)
        }.apply { textSize = 22f }
        val closeButton = smallAction("×", controlColor(), primaryTextColor(), "إغلاق اللوحة") {
            categoryManagerDialog?.dismiss()
        }.apply { textSize = 22f }
        searchRow.addView(categorySearch, LinearLayout.LayoutParams(0, -2, 1f))
        searchRow.addView(addButton, LinearLayout.LayoutParams(dp(40), dp(42)).apply { marginStart = dp(5) })
        searchRow.addView(closeButton, LinearLayout.LayoutParams(dp(40), dp(42)))
        content.addView(searchRow)

        val filters = selectedCategoryFilters().toMutableSet()
        val allCheck = CheckBox(this).apply {
            text = "كل التسجيلات"
            textSize = 13f
            setTextColor(primaryTextColor())
            buttonTintList = android.content.res.ColorStateList.valueOf(accentColor())
            isChecked = filters.isEmpty()
            minHeight = dp(42)
        }
        content.addView(allCheck, topMargin(5))

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            addView(list, ViewGroup.LayoutParams(-1, -2))
        }
        content.addView(scroll, LinearLayout.LayoutParams(-1, dp(320)).apply { topMargin = dp(5) })

        val filterChecks = LinkedHashMap<String, CheckBox>()
        val categoryRows = mutableListOf<Pair<String, View>>()
        var syncingAll = false
        fun updateAllCheck() {
            syncingAll = true
            allCheck.isChecked = filters.isEmpty()
            syncingAll = false
        }
        fun applyFilterChange() {
            saveCategoryFilters(filters)
            updateAllCheck()
            updateCategoryFilterButton()
            scheduleLibraryRender()
        }
        fun attachFilterListener(key: String, check: CheckBox) {
            check.setOnCheckedChangeListener { _, checked ->
                if (!syncingAll) {
                    if (checked) filters.add(key) else filters.remove(key)
                    applyFilterChange()
                }
            }
        }
        allCheck.setOnCheckedChangeListener { _, checked ->
            if (syncingAll) return@setOnCheckedChangeListener
            if (checked) {
                filters.clear()
                saveCategoryFilters(filters)
                syncingAll = true
                filterChecks.values.forEach { it.isChecked = false }
                syncingAll = false
                updateCategoryFilterButton()
                scheduleLibraryRender()
            } else if (filters.isEmpty()) {
                updateAllCheck()
            }
        }

        savedCategories().forEach { category ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                background = rounded(controlColor(), 13, borderColor())
                setPadding(dp(5), dp(3), dp(5), dp(3))
            }
            val check = CheckBox(this).apply {
                text = ""
                buttonTintList = android.content.res.ColorStateList.valueOf(accentColor())
                isChecked = category in filters
                contentDescription = "عرض " + category
                minWidth = dp(34)
                minHeight = dp(44)
            }
            attachFilterListener(category, check)
            filterChecks[category] = check
            row.addView(check, LinearLayout.LayoutParams(dp(34), dp(44)))

            row.addView(categoryIconView(category, dp(38)), LinearLayout.LayoutParams(dp(38), dp(38))
                .apply { marginStart = dp(5) })

            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPadding(dp(7), 0, dp(3), 0)
            }
            info.addView(label(category, 13f, primaryTextColor(), true))
            info.addView(label(categoryCount(category).toString() + " تسجيلات", 10f, secondaryTextColor())
                .apply { setPadding(0, dp(2), 0, 0) })
            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))

            val auto = CheckBox(this).apply {
                text = "تلقائي"
                textSize = 10f
                setTextColor(secondaryTextColor())
                buttonTintList = android.content.res.ColorStateList.valueOf(accentColor())
                isChecked = category in defaultRecordingCategories()
                contentDescription = "إضافة التسجيلات الجديدة تلقائيًا إلى " + category
            }
            auto.setOnCheckedChangeListener { _, checked ->
                val defaults = defaultRecordingCategories().toMutableSet()
                if (checked) defaults.add(category) else defaults.remove(category)
                prefs.edit().putStringSet("default_categories", HashSet(defaults)).apply()
            }
            row.addView(auto)
            row.addView(smallAction("✎", controlColor(), primaryTextColor(), "تعديل التصنيف") {
                reopenControlPanelAfterEditor = true
                categoryManagerDialog?.dismiss()
                handler.postDelayed({ showCategoryEditor(category) }, 70)
            }, LinearLayout.LayoutParams(dp(31), dp(34)).apply { marginStart = dp(2) })
            row.addView(smallAction("×", dangerSoftColor(), dangerColor(), "حذف التصنيف") {
                categoryManagerDialog?.dismiss()
                handler.postDelayed({ confirmDeleteCategory(category) }, 70)
            }, LinearLayout.LayoutParams(dp(31), dp(34)))

            list.addView(row, topMargin(5))
            categoryRows.add(category to row)
        }

        val noCategoryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = rounded(controlColor(), 13, borderColor())
            setPadding(dp(5), dp(3), dp(5), dp(3))
        }
        val noCategoryCheck = CheckBox(this).apply {
            text = "بدون تصنيف"
            textSize = 13f
            setTextColor(primaryTextColor())
            buttonTintList = android.content.res.ColorStateList.valueOf(accentColor())
            isChecked = uncategorizedFilter in filters
        }
        attachFilterListener(uncategorizedFilter, noCategoryCheck)
        filterChecks[uncategorizedFilter] = noCategoryCheck
        noCategoryRow.addView(noCategoryCheck, LinearLayout.LayoutParams(0, dp(44), 1f))
        noCategoryRow.addView(label(unassignedCount().toString() + " تسجيلات", 10f, secondaryTextColor()))
        list.addView(noCategoryRow, topMargin(5))
        categoryRows.add("بدون تصنيف" to noCategoryRow)

        categorySearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim()?.lowercase(Locale.getDefault()).orEmpty()
                categoryRows.forEach { (name, row) ->
                    val emoji = if (name == "بدون تصنيف") "" else categoryEmoji(name)
                    row.visibility = if (query.isBlank() || name.lowercase(Locale.getDefault()).contains(query) ||
                        emoji.contains(query)) View.VISIBLE else View.GONE
                }
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        content.addView(label("إعدادات التسجيل", 11f, secondaryTextColor(), true)
            .apply { setPadding(dp(2), dp(10), dp(2), dp(4)) })
        val settingsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        fun settingsButton(text: String, description: String, onClick: () -> Unit) =
            action(text, controlColor(), primaryTextColor(), onClick).apply {
                textSize = 11f
                contentDescription = description
                setPadding(dp(3), dp(8), dp(3), dp(8))
            }
        settingsRow.addView(settingsButton("المجلد", "مجلد الحفظ") {
            categoryManagerDialog?.dismiss()
            chooseSaveFolder()
        }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
        settingsRow.addView(settingsButton(if (selectedFormat() == "aac") "AAC" else "WAV", "صيغة التسجيل") {
            chooseFormat()
        }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
        if (selectedFormat() == "aac") {
            settingsRow.addView(settingsButton((selectedBitrate() / 1000).toString() + " kbps", "جودة الصوت") {
                chooseQuality()
            }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
        }
        settingsRow.addView(settingsButton(if (darkMode) "نهاري" else "ليلي", "تغيير المظهر") {
            categoryManagerDialog?.dismiss()
            toggleTheme()
            handler.postDelayed({ showCategoryManagerDialog() }, 70)
        }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
        content.addView(settingsRow)

        val dialog = dialogBuilder().setTitle("لوحة التحكم")
            .setView(content).create()
        categoryManagerDialog = dialog
        dialog.setOnDismissListener {
            if (categoryManagerDialog === dialog) categoryManagerDialog = null
        }
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()
    }

    private fun preloadLatestRecording() {
        if (isRecording || isPaused || player != null || preloadedPlayer != null) return
        val latest = recordings.firstOrNull() ?: return
        val uri = latest.uri
        val mp = MediaPlayer()
        preloadedPlayer = mp
        preloadedUri = uri
        preloadedReady = false
        configurePlaybackPlayer(mp, uri)
        try {
            playbackIoExecutor.execute {
                try {
                    mp.setDataSource(this, uri)
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed &&
                            (preloadedPlayer === mp || player === mp) &&
                            (preloadedUri == uri || activePlaybackUri == uri)) {
                            try { mp.prepareAsync() }
                            catch (_: Exception) { handlePlaybackPreparationFailure(mp, uri) }
                        } else {
                            try { mp.release() } catch (_: Exception) {}
                        }
                    }
                } catch (_: Exception) {
                    runOnUiThread { handlePlaybackPreparationFailure(mp, uri) }
                }
            }
        } catch (_: Exception) {
            handlePlaybackPreparationFailure(mp, uri)
        }
    }

    private fun handlePlaybackPreparationFailure(mp: MediaPlayer, uri: Uri) {
        when {
            preloadedPlayer === mp -> releasePreloadedPlayer()
            player === mp && activePlaybackUri == uri -> {
                stopPlayer()
                renderLibrary()
                toast("تعذّر تجهيز التسجيل للتشغيل")
            }
            else -> try { mp.release() } catch (_: Exception) {}
        }
    }

    private fun releasePreloadedPlayer() {
        val cached = preloadedPlayer
        preloadedPlayer = null
        preloadedUri = null
        preloadedReady = false
        try { cached?.release() } catch (_: Exception) {}
    }

    private fun configurePlaybackPlayer(mp: MediaPlayer, uri: Uri) {
        mp.setOnPreparedListener { prepared ->
            if (preloadedPlayer === mp) preloadedReady = true
            if (player === mp && activePlaybackUri == uri) {
                onPlaybackPrepared(prepared, uri)
            } else if (preloadedPlayer !== mp) {
                try { prepared.release() } catch (_: Exception) {}
            }
        }
        mp.setOnCompletionListener {
            if (player === mp && activePlaybackUri == uri) {
                stopPlayer()
                renderLibrary()
                preloadLatestRecording()
                recordStatus.text = "انتهى تشغيل التسجيل"
            }
        }
        mp.setOnErrorListener { failed, _, _ ->
            if (player === failed && activePlaybackUri == uri) {
                stopPlayer()
                renderLibrary()
                toast("تعذّر تشغيل هذا التسجيل")
            } else if (preloadedPlayer === failed) {
                releasePreloadedPlayer()
            }
            true
        }
    }

    private fun onPlaybackPrepared(prepared: MediaPlayer, uri: Uri) {
        if (player !== prepared || activePlaybackUri != uri || isFinishing || isDestroyed) return
        isPlayerPrepared = true
        if (::playbackSeek.isInitialized) {
            playbackSeek.max = prepared.duration
            playbackSeek.progress = prepared.currentPosition
            playbackSeek.isEnabled = true
        }
        updatePlaybackTime(prepared.currentPosition.toLong(), prepared.duration.toLong())
        if (::playbackTitle.isInitialized) playbackTitle.text = activePlaybackLabel
        if (::playbackButton.isInitialized) {
            playbackButton.text = "Ⅱ"
            playbackButton.isEnabled = true
            playbackButton.alpha = 1f
            playbackButton.contentDescription = "إيقاف التشغيل"
        }
        if (::playbackSpeedButton.isInitialized) {
            playbackSpeedIndex = 0
            playbackSpeedButton.text = "1×"
            playbackSpeedButton.isEnabled = true
            playbackSpeedButton.alpha = 1f
        }
        if (::playbackClose.isInitialized) {
            playbackClose.isEnabled = true
            playbackClose.alpha = 1f
        }
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                prepared.playbackParams = prepared.playbackParams.setSpeed(playbackSpeeds[playbackSpeedIndex])
            }
            prepared.start()
            handler.removeCallbacks(progressTask)
            handler.post(progressTask)
        } catch (_: Exception) {
            stopPlayer()
            renderLibrary()
            toast("تعذّر بدء تشغيل التسجيل")
        }
    }

    private fun playFile(doc: DocumentFile) {
        if (isRecording || isPaused) {
            toast("أنه التسجيل الحالي أولًا قبل تشغيل ملف")
            return
        }
        selected = doc
        val name = doc.name ?: "تسجيل صوتي"
        playAudioUri(doc.uri, displayTitle(name), external = false)
    }

    private fun playAudioUri(uri: Uri, title: String, external: Boolean) {
        if (isRecording || isPaused) {
            toast("أنه التسجيل الحالي أولًا قبل تشغيل ملف")
            return
        }
        if (activePlaybackUri == uri && player != null) {
            if (isPlayerPrepared) togglePlayback()
            return
        }

        stopPlayer()
        activePlaybackUri = uri
        activePlaybackIsExternal = external
        activePlaybackLabel = title
        selected = if (external) null else recordings.firstOrNull { it.uri == uri }
        playbackBox.visibility = View.VISIBLE
        playbackTitle.text = title
        playbackButton.text = "…"
        playbackButton.isEnabled = false
        playbackButton.alpha = 0.42f
        playbackSeek.progress = 0
        playbackSeek.max = 0
        playbackSeek.isEnabled = false
        playbackTimeLabel.text = "جارٍ تجهيز الملف الصوتي…"
        playbackSpeedIndex = 0
        playbackSpeedButton.text = "1×"
        playbackSpeedButton.isEnabled = false
        playbackSpeedButton.alpha = 0.42f
        playbackClose.isEnabled = true
        playbackClose.alpha = 1f

        val cached = preloadedPlayer
        val useCache = !external && cached != null && preloadedUri == uri
        if (useCache) {
            player = cached
            isPlayerPrepared = preloadedReady
            preloadedPlayer = null
            preloadedUri = null
            preloadedReady = false
            renderLibrary()
            if (isPlayerPrepared && cached != null) onPlaybackPrepared(cached, uri)
            return
        }

        releasePreloadedPlayer()
        val mp = MediaPlayer()
        player = mp
        isPlayerPrepared = false
        configurePlaybackPlayer(mp, uri)
        renderLibrary()
        try {
            playbackIoExecutor.execute {
                try {
                    mp.setDataSource(this, uri)
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed && player === mp && activePlaybackUri == uri) {
                            try { mp.prepareAsync() }
                            catch (_: Exception) { handlePlaybackPreparationFailure(mp, uri) }
                        } else {
                            try { mp.release() } catch (_: Exception) {}
                        }
                    }
                } catch (_: Exception) {
                    runOnUiThread { handlePlaybackPreparationFailure(mp, uri) }
                }
            }
        } catch (_: Exception) {
            handlePlaybackPreparationFailure(mp, uri)
        }
    }

    private fun togglePlayback() {
        val mp = player ?: return
        if (!isPlayerPrepared) return
        try {
            if (mp.isPlaying) {
                mp.pause()
                updatePlaybackTime(mp.currentPosition.toLong(), mp.duration.toLong())
                playbackButton.text = "▶"
                playbackButton.contentDescription = "استكمال التشغيل"
            } else {
                mp.start()
                playbackButton.text = "Ⅱ"
                playbackButton.contentDescription = "إيقاف التشغيل"
                handler.removeCallbacks(progressTask)
                handler.post(progressTask)
            }
        } catch (_: Exception) {
            toast("تعذّر التحكم في تشغيل الملف الصوتي")
        }
    }

    private fun seekPlaybackBy(seconds: Int) {
        if (!isPlayerPrepared) return
        val mp = player ?: return
        try {
            val target = (mp.currentPosition + seconds * 1000).coerceIn(0, mp.duration)
            mp.seekTo(target)
            playbackSeek.progress = target
            updatePlaybackTime(target.toLong(), mp.duration.toLong())
        } catch (_: Exception) {
            toast("تعذّر تحريك موضع التشغيل")
        }
    }

    private fun cyclePlaybackSpeed() {
        if (!isPlayerPrepared || player == null) return
        playbackSpeedIndex = (playbackSpeedIndex + 1) % playbackSpeeds.size
        val speed = playbackSpeeds[playbackSpeedIndex]
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                val mp = player ?: return
                mp.playbackParams = mp.playbackParams.setSpeed(speed)
                playbackSpeedButton.text = if (speed % 1f == 0f) "${speed.toInt()}×" else "${speed}×"
            }
        } catch (_: Exception) {
            toast("الجهاز لا يدعم سرعة التشغيل المطلوبة")
        }
    }

    private fun stopPlayer() {
        handler.removeCallbacks(progressTask)
        try { player?.release() } catch (_: Exception) {}
        player = null
        isPlayerPrepared = false
        activePlaybackUri = null
        activePlaybackIsExternal = false
        activePlaybackLabel = ""
        if (::playbackBox.isInitialized) playbackBox.visibility = View.VISIBLE
        if (::playbackTitle.isInitialized) playbackTitle.text = "المشغّل جاهز — اختر ملفًا صوتيًا"
        if (::playbackButton.isInitialized) {
            playbackButton.text = "▶"
            playbackButton.isEnabled = false
            playbackButton.alpha = 0.42f
            playbackButton.contentDescription = "تشغيل"
        }
        if (::playbackSeek.isInitialized) {
            playbackSeek.progress = 0
            playbackSeek.max = 0
            playbackSeek.isEnabled = false
        }
        if (::playbackTimeLabel.isInitialized) playbackTimeLabel.text = "00:00 / 00:00"
        if (::playbackSpeedButton.isInitialized) {
            playbackSpeedIndex = 0
            playbackSpeedButton.text = "1×"
            playbackSpeedButton.isEnabled = false
            playbackSpeedButton.alpha = 0.42f
        }
        if (::playbackClose.isInitialized) {
            playbackClose.isEnabled = false
            playbackClose.alpha = 0.42f
        }
    }

    private fun updatePlaybackTime(positionMs: Long, durationMs: Long) {
        if (::playbackTimeLabel.isInitialized) {
            playbackTimeLabel.text = "${formatTime(positionMs)} / ${formatTime(durationMs)}"
        }
    }

    private fun displayTitle(name: String): String = prefs.getString("title:$name", null)?.takeIf { it.isNotBlank() } ?: name.substringBeforeLast(".")
    private fun displayNote(name: String): String = prefs.getString("note:$name", "") ?: ""
    private fun formatDuration(doc: DocumentFile, fileSize: Long = doc.length()): String = formatTime(durationMs(doc, fileSize))
    private fun formatTime(ms: Long): String {
        val seconds = (ms / 1000L).coerceAtLeast(0)
        return if (seconds >= 3600L) String.format(Locale.US, "%02d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60)
        else String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
    }
    private fun formatSize(bytes: Long): String = if (bytes < 1024L * 1024L) String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    private fun formatDate(timestamp: Long): String = SimpleDateFormat("dd/MM/yyyy  HH:mm", Locale.getDefault()).format(Date(timestamp))

    private fun backgroundColor() = if (darkMode) Color.rgb(12, 17, 27) else Color.rgb(245, 247, 251)
    private fun surfaceColor() = if (darkMode) Color.rgb(23, 30, 43) else Color.WHITE
    private fun stageColor() = if (darkMode) Color.rgb(20, 29, 44) else Color.rgb(235, 241, 249)
    private fun controlColor() = if (darkMode) Color.rgb(33, 43, 59) else Color.rgb(239, 243, 249)
    private fun selectedRowColor() = if (darkMode) Color.rgb(28, 50, 58) else Color.rgb(230, 246, 240)
    private fun primaryTextColor() = if (darkMode) Color.rgb(238, 243, 250) else Color.rgb(31, 43, 62)
    private fun secondaryTextColor() = if (darkMode) Color.rgb(153, 166, 184) else Color.rgb(112, 124, 143)
    private fun borderColor() = if (darkMode) Color.rgb(45, 58, 76) else Color.rgb(226, 232, 241)
    private fun accentColor() = if (darkMode) Color.rgb(108, 221, 180) else Color.rgb(24, 139, 105)
    private fun accentSoftColor() = if (darkMode) Color.rgb(30, 66, 61) else Color.rgb(224, 243, 236)
    private fun recordColor() = if (darkMode) Color.rgb(245, 91, 103) else Color.rgb(220, 67, 78)
    private fun dangerColor() = if (darkMode) Color.rgb(255, 132, 139) else Color.rgb(188, 54, 62)
    private fun dangerSoftColor() = if (darkMode) Color.rgb(68, 37, 44) else Color.rgb(255, 235, 236)
    private fun folderShortName(): String = "▣  " + (rootFolder()?.name?.takeIf { it.isNotBlank() } ?: "اختيار مجلد التسجيلات")

    private fun applySystemBars() {
        window.statusBarColor = backgroundColor()
        window.navigationBarColor = backgroundColor()
        window.decorView.systemUiVisibility = if (darkMode) 0
            else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }

    private fun toggleTheme() {
        darkMode = !darkMode
        prefs.edit().putBoolean("dark_mode", darkMode).apply()
        applySystemBars()
        rootScroll.setBackgroundColor(backgroundColor())
        applyThemeToView(rootScroll)
        wave.setWaveColor(accentColor())
        if (::playbackSeek.isInitialized) {
            playbackSeek.progressTintList = android.content.res.ColorStateList.valueOf(accentColor())
            playbackSeek.thumbTintList = android.content.res.ColorStateList.valueOf(accentColor())
        }
        updateFormatSummary()
        updateControls()
        if (::timer.isInitialized) timer.setTextColor(if (darkMode) Color.WHITE else primaryTextColor())
    }

    private fun applyThemeToView(view: View) {
        when (view.tag as? String) {
            "surface" -> view.background = rounded(surfaceColor(), 20, borderColor())
            "stage" -> view.background = rounded(stageColor(), 25, borderColor())
            "row" -> view.background = rounded(controlColor(), 17, borderColor())
            "rowSelected" -> view.background = rounded(selectedRowColor(), 17, borderColor())
            "accentTile" -> view.background = rounded(accentSoftColor(), 14)
            "formatBadge" -> view.background = rounded(accentSoftColor(), 30)
            "inlinePlayer" -> view.background = rounded(controlColor(), 15, borderColor())
            "chip" -> view.background = rounded(controlColor(), 30)
            "input" -> view.background = rounded(controlColor(), 13, borderColor())
            "iconButton" -> view.background = rounded(controlColor(), 16)
            "recordAction" -> view.background = rounded(recordColor(), 30)
            "playbackAction" -> view.background = rounded(accentSoftColor(), 16)
            "smallAction" -> view.background = rounded(controlColor(), 11)
            "dangerAction" -> view.background = rounded(dangerSoftColor(), 11)
        }
        if (view is TextView) {
            when (view.tag as? String) {
                "textPrimary" -> view.setTextColor(primaryTextColor())
                "textSecondary" -> view.setTextColor(secondaryTextColor())
                "textAccent", "formatBadge", "accentTile" -> view.setTextColor(accentColor())
                "textRecord" -> view.setTextColor(recordColor())
                "textDanger" -> view.setTextColor(dangerColor())
                "textOnAccent", "recordAction" -> view.setTextColor(Color.WHITE)
                "iconButton", "smallAction" -> view.setTextColor(primaryTextColor())
                "playbackAction" -> view.setTextColor(accentColor())
                "dangerAction" -> view.setTextColor(dangerColor())
                "chip" -> view.setTextColor(secondaryTextColor())
                "status" -> view.setTextColor(if (isRecording) recordColor() else secondaryTextColor())
                "recordTimer" -> view.setTextColor(if (darkMode) Color.WHITE else primaryTextColor())
            }
        }
        if (view is EditText && view.tag == "input") {
            view.setTextColor(primaryTextColor())
            view.setHintTextColor(secondaryTextColor())
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) applyThemeToView(view.getChildAt(i))
        }
    }

    private fun dialogBuilder(): AlertDialog.Builder = AlertDialog.Builder(
        this,
        if (darkMode) android.R.style.Theme_Material_Dialog_Alert
        else android.R.style.Theme_Material_Light_Dialog_Alert
    )

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
        tag = "surface"
        background = rounded(surfaceColor(), 20, borderColor())
        setPadding(dp(14), dp(14), dp(14), dp(14))
    }
    private fun sectionTitle(text: String) = label(text, 16f, Color.rgb(36, 51, 76), true).apply { setPadding(0, 0, 0, dp(10)) }
    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(color); gravity = Gravity.CENTER_VERTICAL
        tag = when {
            color == accentColor() -> "textAccent"
            color == recordColor() -> "textRecord"
            color == dangerColor() -> "textDanger"
            color == Color.WHITE -> "textOnAccent"
            bold || size >= 15f -> "textPrimary"
            else -> "textSecondary"
        }
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private fun editField(hintText: String, multiline: Boolean) = EditText(this).apply {
        hint = hintText; textSize = 14f; setTextColor(primaryTextColor()); setHintTextColor(secondaryTextColor())
        tag = "input"
        background = rounded(controlColor(), 13, borderColor()); setPadding(dp(12), dp(9), dp(12), dp(9))
        layoutDirection = View.LAYOUT_DIRECTION_RTL; gravity = Gravity.RIGHT or (if (multiline) Gravity.TOP else Gravity.CENTER_VERTICAL)
        if (multiline) { minLines = 2; maxLines = 4; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        else { setSingleLine(true); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
    }
    private fun action(text: String, bg: Int, fg: Int, onClick: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 14f; typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        tag = "smallAction"
        setTextColor(fg); background = rounded(bg, 15); isClickable = true; isFocusable = true; setOnClickListener { onClick() }
    }
    private fun smallAction(symbol: String, bg: Int, fg: Int, description: String, onClick: () -> Unit) = TextView(this).apply {
        text = symbol; textSize = 17f; typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        tag = if (description == "حذف") "dangerAction" else "smallAction"
        setTextColor(fg); background = rounded(bg, 11); isClickable = true; isFocusable = true
        contentDescription = description
        if (Build.VERSION.SDK_INT >= 26) tooltipText = description
        setOnClickListener { onClick() }
    }
    private fun iconAction(symbol: String, bg: Int, fg: Int, size: Int, description: String, onClick: () -> Unit) = TextView(this).apply {
        text = symbol; textSize = if (description == "بدء تسجيل جديد") 24f else if (size >= 68) 27f else 19f
        typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        tag = when {
            description == "بدء تسجيل جديد" -> "recordAction"
            description == "إيقاف التشغيل" -> "playbackAction"
            else -> "iconButton"
        }
        setTextColor(fg); background = rounded(bg, if (description == "بدء تسجيل جديد" || size >= 68) 30 else 16)
        isClickable = true; isFocusable = true; contentDescription = description
        if (Build.VERSION.SDK_INT >= 26) tooltipText = description
        setOnClickListener { onClick() }
    }
    private fun compactActionParams() = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
        marginStart = dp(3); marginEnd = dp(3)
    }
    private fun rounded(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); if (stroke != null) setStroke(dp(1), stroke)
    }
    private fun topMargin(value: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(value) }
    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        handler.removeCallbacks(progressTask)
        handler.removeCallbacks(deferredLibraryRender)
        handler.removeCallbacks(searchRenderTask)
        stopPlayer()
        releasePreloadedPlayer()
        categoryImageExecutor.shutdownNow()
        playbackIoExecutor.shutdownNow()
        fileIoExecutor.shutdownNow()
        synchronized(categoryBitmapCache) { categoryBitmapCache.clear() }
        super.onDestroy()
    }
}

private class WaveformView(context: Context, waveColor: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = waveColor; strokeWidth = 4f; strokeCap = Paint.Cap.ROUND
    }
    private val history = FloatArray(44) { 0.02f }
    var isActive: Boolean = false

    fun setWaveColor(color: Int) {
        paint.color = color
        invalidate()
    }

    fun setLevel(level: Float) {
        val value = if (isActive) level.coerceIn(0f, 1f) else 0f
        for (i in 0 until history.lastIndex) history[i] = history[i + 1]
        history[history.lastIndex] = value
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return
        val spacing = width.toFloat() / (history.size + 1)
        val center = height / 2f
        val maxHeight = height * 0.43f
        for (i in history.indices) {
            val amplitude = (maxHeight * (history[i] * 2.8f).coerceIn(0.025f, 1f))
                .coerceAtLeast(dp(1))
            val x = spacing * (i + 1)
            canvas.drawLine(x, center - amplitude, x, center + amplitude, paint)
        }
    }

    private fun dp(value: Int): Float = value * resources.displayMetrics.density
}
