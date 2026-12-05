package com.ibrahim.voicerecorder

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var folder: File
    private lateinit var list: ListView
    private lateinit var status: TextView
    private var recordings = mutableListOf<File>()
    private var selected: File? = null
    private var player: MediaPlayer? = null
    private var pendingName: String? = null

    private val savedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshList()
            status.text = "تم حفظ التسجيل"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        folder = File(getExternalFilesDir(Environment.DIRECTORY_MUSIC), "VoiceRecorder")
        folder.mkdirs()
        buildScreen()
        refreshList()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter("com.ibrahim.voicerecorder.RECORDING_SAVED")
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
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 18)
            setBackgroundColor(0xFFF5F6FA.toInt())
        }
        val heading = TextView(this).apply {
            text = "مسجّل صوتي"
            textSize = 26f
            setTextColor(0xFF172033.toInt())
            gravity = Gravity.CENTER
        }
        status = TextView(this).apply {
            text = "سجّل صوتك، أو اختر تسجيلًا واضغط متابعة"
            textSize = 15f
            setPadding(4, 18, 4, 18)
            setTextColor(0xFF4B5563.toInt())
        }
        root.addView(heading, LinearLayout.LayoutParams(-1, -2))
        root.addView(status, LinearLayout.LayoutParams(-1, -2))

        val newButton = makeButton("● تسجيل جديد")
        newButton.setOnClickListener { requestAndStart(newRecordingName()) }
        root.addView(newButton)

        val stopButton = makeButton("■ إيقاف التسجيل")
        stopButton.setOnClickListener {
            sendService(RecordingService.ACTION_STOP, null)
            status.text = "جارٍ حفظ التسجيل…"
        }
        root.addView(stopButton)

        val resumeButton = makeButton("↻ متابعة التسجيل المحدد")
        resumeButton.setOnClickListener {
            val file = selected
            if (file == null || !file.exists()) toast("اختر تسجيلًا من القائمة أولًا")
            else requestAndStart(file.name)
        }
        root.addView(resumeButton)

        val playButton = makeButton("▶ تشغيل التسجيل")
        playButton.setOnClickListener { playSelected() }
        root.addView(playButton)

        val deleteButton = makeButton("حذف التسجيل المحدد")
        deleteButton.setOnClickListener { deleteSelected() }
        root.addView(deleteButton)

        val listTitle = TextView(this).apply {
            text = "التسجيلات المحفوظة — اضغط لاختيار تسجيل"
            textSize = 16f
            setPadding(2, 18, 2, 8)
            setTextColor(0xFF172033.toInt())
        }
        root.addView(listTitle)
        list = ListView(this)
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        list.setOnItemClickListener { _, _, position, _ ->
            selected = recordings.getOrNull(position)
            status.text = selected?.name ?: "لم يتم اختيار تسجيل"
        }
        setContentView(root)
    }

    private fun makeButton(label: String): Button = Button(this).apply {
        text = label
        textSize = 15f
        isAllCaps = false
        setPadding(8, 5, 8, 5)
    }

    private fun newRecordingName(): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        return "تسجيل_" + stamp + ".wav"
    }

    private fun requestAndStart(name: String) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingName = name
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 41)
            return
        }
        sendService(RecordingService.ACTION_START, name)
        status.text = if (File(folder, name).exists()) "جارٍ متابعة التسجيل وإضافة الصوت إلى نفس الملف…" else "جاري التسجيل…"
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            pendingName?.let {
                sendService(RecordingService.ACTION_START, it)
                status.text = "جاري التسجيل…"
            }
        } else if (requestCode == 41) toast("لازم تسمح باستخدام الميكروفون للتسجيل")
        pendingName = null
    }

    private fun sendService(action: String, name: String?) {
        val intent = Intent(this, RecordingService::class.java).setAction(action)
        if (name != null) intent.putExtra(RecordingService.EXTRA_NAME, name)
        if (Build.VERSION.SDK_INT >= 26 && action == RecordingService.ACTION_START) startForegroundService(intent)
        else startService(intent)
    }

    private fun refreshList() {
        if (!::list.isInitialized) return
        recordings = (folder.listFiles()?.filter { it.isFile && it.extension.equals("wav", true) } ?: emptyList())
            .sortedByDescending { it.lastModified() }.toMutableList()
        val labels = recordings.map { file ->
            file.name + "\n" + String.format(Locale.US, "%.2f MB", file.length().toDouble() / (1024.0 * 1024.0))
        }
        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        if (selected != null) selected = recordings.firstOrNull { it.name == selected?.name }
    }

    private fun playSelected() {
        val file = selected
        if (file == null || !file.exists()) { toast("اختر تسجيلًا أولًا"); return }
        try {
            player?.release()
            player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener { it.release(); player = null }
                prepare()
                start()
            }
            status.text = "جاري تشغيل " + file.name
        } catch (e: Exception) {
            toast("تعذّر تشغيل الملف: " + e.message)
        }
    }

    private fun deleteSelected() {
        val file = selected
        if (file == null) { toast("اختر تسجيلًا أولًا"); return }
        player?.release()
        player = null
        if (file.delete()) {
            selected = null
            refreshList()
            status.text = "تم حذف التسجيل"
        } else toast("لم أستطع حذف الملف")
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
