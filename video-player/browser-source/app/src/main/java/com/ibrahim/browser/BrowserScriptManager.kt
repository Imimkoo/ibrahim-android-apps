package com.ibrahim.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.mozilla.javascript.Context as RhinoContext
import java.io.File
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

class BrowserScriptManager(private val context: Context, private val api: BrowserScriptApi, private val reloadPage: () -> Unit) {
    companion object { const val IMPORT_REQUEST = 4107 }
    private val scriptsDir = File(context.filesDir, "scripts")
    private val prefs = context.getSharedPreferences("script_states", Context.MODE_PRIVATE)
    private val ink = Color.rgb(235, 240, 248)
    private val muted = Color.rgb(153, 166, 184)
    private val panel = Color.rgb(31, 41, 55)
    private val accent = Color.rgb(70, 145, 230)
    private val errors = linkedMapOf<String, String>()

    fun loadAll() {
        if (!scriptsDir.exists()) scriptsDir.mkdirs()
        seedBuiltInScripts()
        api.reset()
        scriptsDir.listFiles { file -> file.isFile && file.extension.equals("js", true) }
            ?.sortedBy { it.name }
            ?.filter { isEnabled(it) }
            ?.forEach { runScript(it) }
    }


    private fun seedBuiltInScripts() {
        val v12 = File(scriptsDir, "Universal Video Engine V12.user.js")
        if (!prefs.getBoolean("builtin_video_v12_seeded", false)) {
            runCatching {
                if (!v12.exists()) {
                    context.assets.open("ibrahim_extension/video-engine.js").use { input ->
                        v12.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                prefs.edit().putBoolean(v12.name, true).putBoolean("builtin_video_v12_seeded", true).apply()
            }.onFailure {
                android.util.Log.e("IbrahimScripts", "Could not seed bundled V12 video script", it)
            }
        }

        val v14 = File(scriptsDir, "Universal Video Engine V14 Pocket.user.js")
        if (!prefs.getBoolean("builtin_video_v14_seeded", false)) {
            runCatching {
                if (!v14.exists()) {
                    context.assets.open("ibrahim_extension/video-engine-v14-pocket.js").use { input ->
                        v14.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                // Keep the experimental second engine disabled until the user explicitly enables it.
                prefs.edit().putBoolean(v14.name, false).putBoolean("builtin_video_v14_seeded", true).apply()
            }.onFailure {
                android.util.Log.e("IbrahimScripts", "Could not seed optional V14 video script", it)
            }
        }
    }

    private fun isEnabled(file: File) = prefs.getBoolean(file.name, true)

    private fun runScript(file: File) {
        val source = file.readText()
        if (source.contains("@match") || source.contains("@include") ||
            source.contains("document.") || source.contains("window.")) return
        val cx = RhinoContext.enter()
        try {
            cx.optimizationLevel = -1
            cx.setClassShutter(org.mozilla.javascript.ClassShutter { false })
            val scope = cx.initStandardObjects()
            api.attach(cx, scope)
            cx.evaluateString(scope, source, file.name, 1, null)
            errors.remove(file.name)
        } catch (error: Exception) {
            val message = error.message ?: error.javaClass.simpleName
            errors[file.name] = message
            android.util.Log.e("IbrahimScripts", "Failed: ${file.name}", error)
        } finally { RhinoContext.exit() }
    }

    fun pageScriptsFor(url: String): JSONObject {
        val result = JSONArray()
        if (!url.startsWith("http://") && !url.startsWith("https://")) return JSONObject().put("scripts", result)
        scriptsDir.listFiles { file -> file.isFile && file.extension.equals("js", true) }
            ?.filter { isEnabled(it) }
            ?.sortedBy { it.name }
            ?.forEach { file ->
                val source = runCatching { file.readText() }.getOrNull() ?: return@forEach
                if (matchesPage(source, url)) {
                    result.put(JSONObject().put("name", scriptTitle(file)).put("code", source))
                }
            }
        return JSONObject().put("scripts", result)
    }

    private fun matchesPage(source: String, url: String): Boolean {
        val matches = Regex("^\\s*//\\s*@(match|include)\\s+(.+)$", RegexOption.MULTILINE)
            .findAll(source).map { it.groupValues[2].trim() }.toList()
        val excludes = Regex("^\\s*//\\s*@exclude(-match)?\\s+(.+)$", RegexOption.MULTILINE)
            .findAll(source).map { it.groupValues[2].trim() }.toList()
        if (excludes.any { globMatches(it, url) }) return false
        return matches.isNotEmpty() && matches.any { globMatches(it, url) }
    }

    private fun globMatches(pattern: String, url: String): Boolean {
        if (pattern == "<all_urls>") return true
        val regex = pattern.split("*").joinToString(".*") { Regex.escape(it) }
        return runCatching { Regex("^$regex$", RegexOption.IGNORE_CASE).matches(url) }.getOrDefault(false)
    }

    fun showManager(activity: Activity) {
        if (!scriptsDir.exists()) scriptsDir.mkdirs()
        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 12)
            setBackgroundColor(Color.rgb(17, 24, 39))
        }
        val heading = TextView(context).apply {
            text = "مكتبة السكربتات"
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ink)
        }
        val sub = TextView(context).apply {
            text = "أضف ملفات JavaScript وتحكم في تشغيلها بشكل مستقل"
            textSize = 12f
            setTextColor(muted)
            setPadding(0, 5, 0, 14)
        }
        var dialog: AlertDialog? = null
        val add = actionButton("＋  إضافة سكربت")
        add.setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/javascript", "application/javascript", "application/x-javascript", "text/plain"))
            }
            dialog?.dismiss()
            activity.startActivityForResult(intent, IMPORT_REQUEST)
        }
        val paste = actionButton("لصق كود سكربت جديد")
        paste.setOnClickListener { dialog?.dismiss(); pasteScript(activity) }
        val reload = actionButton("إعادة تشغيل السكربتات المفعّلة")
        reload.setOnClickListener {
            errors.clear()
            loadAll()
            Toast.makeText(context, "تمت إعادة تحميل السكربتات المفعّلة", Toast.LENGTH_SHORT).show()
            dialog?.dismiss()
            showManager(activity)
        }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply { addView(list) }
        outer.addView(heading)
        outer.addView(sub)
        outer.addView(add)
        outer.addView(paste)
        outer.addView(reload)
        outer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        dialog = AlertDialog.Builder(activity).setView(outer)
            .setNegativeButton("إغلاق", null).create()
        dialog?.window?.setBackgroundDrawableResource(android.R.color.transparent)
        renderRows(activity, list, dialog!!)
        dialog?.show()
        dialog?.window?.setLayout((activity.resources.displayMetrics.widthPixels * 0.92).toInt(), (activity.resources.displayMetrics.heightPixels * 0.78).toInt())
    }

    private fun renderRows(activity: Activity, list: LinearLayout, dialog: AlertDialog) {
        list.removeAllViews()
        val files = scriptsDir.listFiles { file -> file.isFile && file.extension.equals("js", true) }
            ?.sortedBy { it.name }.orEmpty()
        if (files.isEmpty()) {
            list.addView(TextView(context).apply {
                text = "لسه مفيش سكربتات. اضغط «إضافة سكربت» واختر ملف .js من جهازك."
                textSize = 14f
                setTextColor(muted)
                gravity = Gravity.CENTER
                setPadding(12, 34, 12, 34)
            })
            return
        }
        files.forEach { file ->
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(14, 12, 14, 12)
                setBackgroundColor(panel)
                val params = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT)
                params.setMargins(0, 0, 0, 10)
                layoutParams = params
            }
            val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            val title = TextView(context).apply {
                text = scriptTitle(file)
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ink)
            }
            val toggle = Switch(context).apply {
                isChecked = isEnabled(file)
                setTextColor(ink)
                text = if (isChecked) "يعمل" else "متوقف"
                setOnCheckedChangeListener { _, checked ->
                    prefs.edit().putBoolean(file.name, checked).apply()
                    text = if (checked) "يعمل" else "متوقف"
                    if (checked) runScript(file)
                    reloadPage()
                }
            }
            top.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            top.addView(toggle)
            card.addView(top)
            val meta = TextView(context).apply {
                text = file.name + "  ·  " + sizeLabel(file.length()) +
                    (errors[file.name]?.let { "\nخطأ: $it" } ?: "")
                textSize = 11f
                setTextColor(if (errors.containsKey(file.name)) Color.rgb(255, 145, 130) else muted)
                setPadding(0, 5, 0, 9)
            }
            card.addView(meta)
            val actions = LinearLayout(context).apply { gravity = Gravity.END }
            val edit = smallButton("تعديل")
            edit.setOnClickListener { editScript(activity, file) { showManager(activity); dialog.dismiss() } }
            val delete = smallButton("حذف")
            delete.setOnClickListener {
                AlertDialog.Builder(activity).setMessage("حذف السكربت «${scriptTitle(file)}»؟")
                    .setNegativeButton("إلغاء", null)
                    .setPositiveButton("حذف") { _, _ ->
                        file.delete()
                        prefs.edit().remove(file.name).apply()
                        reloadPage()
                        showManager(activity)
                        dialog?.dismiss()
                    }.show()
            }
            actions.addView(edit); actions.addView(delete)
            card.addView(actions)
            list.addView(card)
        }
    }


    private fun pasteScript(activity: Activity) {
        val editor = EditText(context).apply {
            hint = "// ==UserScript==\n// @name My Script\n// @match https://example.com/*\n// ==/UserScript=="
            textSize = 13f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            minLines = 14
            setPadding(16, 12, 16, 12)
        }
        AlertDialog.Builder(activity).setTitle("إضافة سكربت من الكود")
            .setView(editor)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حفظ وإضافة") { _, _ ->
                val code = editor.text.toString()
                if (code.isBlank()) {
                    Toast.makeText(context, "الصق كود السكربت أولاً", Toast.LENGTH_SHORT).show()
                } else {
                    val nameLine = Regex("^\\s*//\\s*@name\\s+(.+)$", RegexOption.MULTILINE)
                        .find(code)?.groupValues?.get(1)?.trim()
                    val base = (nameLine ?: "Script ${System.currentTimeMillis()}").replace(Regex("[^A-Za-z0-9_ -]"), "_").take(48)
                    val file = uniqueFile(base + ".js")
                    runCatching {
                        file.writeText(code)
                        prefs.edit().putBoolean(file.name, true).apply()
                        reloadPage()
                        Toast.makeText(context, "تمت إضافة ${file.name}", Toast.LENGTH_SHORT).show()
                    }.onFailure {
                        Toast.makeText(context, "فشل حفظ السكربت: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                }
                showManager(activity)
            }.show()
    }

    private fun editScript(activity: Activity, file: File, refresh: () -> Unit) {
        val editor = EditText(context).apply {
            setText(file.readText())
            textSize = 13f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            minLines = 12
            setPadding(16, 12, 16, 12)
        }
        AlertDialog.Builder(activity).setTitle("تعديل: ${file.name}")
            .setView(editor)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حفظ") { _, _ ->
                runCatching { file.writeText(editor.text.toString()) }
                    .onSuccess { errors.remove(file.name); Toast.makeText(context, "تم حفظ السكربت", Toast.LENGTH_SHORT).show(); reloadPage(); refresh() }
                    .onFailure { Toast.makeText(context, "تعذر الحفظ: ${it.message}", Toast.LENGTH_LONG).show() }
            }.show()
    }

    fun importScript(activity: Activity, uri: Uri?) {
        if (uri == null) return
        runCatching {
            val displayName = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "script.js"
            val safeName = displayName.substringBeforeLast('.', displayName)
                .replace(Regex("[^A-Za-z0-9_ -]"), "_").trim().take(48).ifBlank { "script" } + ".js"
            val destination = uniqueFile(safeName)
            context.contentResolver.openInputStream(uri)!!.use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
            prefs.edit().putBoolean(destination.name, true).apply()
            runScript(destination)
            reloadPage()
            Toast.makeText(context, "تمت إضافة ${destination.name}", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, "فشل استيراد السكربت: ${it.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun uniqueFile(name: String): File {
        var file = File(scriptsDir, name)
        var index = 2
        while (file.exists()) {
            val base = name.removeSuffix(".js")
            file = File(scriptsDir, "${base}_$index.js")
            index++
        }
        return file
    }

    private fun scriptTitle(file: File): String {
        val header = runCatching { file.useLines { lines -> lines.take(20).firstOrNull { it.contains("@name") } } }.getOrNull()
        return header?.substringAfter("@name")?.trim()?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
    }

    private fun sizeLabel(bytes: Long): String = if (bytes < 1024) "$bytes B" else String.format(Locale.US, "%.1f KB", bytes / 1024.0)

    private fun actionButton(label: String) = Button(context).apply {
        text = label; isAllCaps = false; textSize = 14f
        setTextColor(Color.WHITE); setBackgroundColor(accent)
        layoutParams = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
    }

    private fun smallButton(label: String) = Button(context).apply {
        text = label; isAllCaps = false; textSize = 12f; minHeight = 38
    }
}
