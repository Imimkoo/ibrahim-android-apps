package `is`.xyz.mpv

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import java.util.Locale
import java.util.concurrent.Executors

private data class IbrahimVideo(val uri: Uri, val title: String, val duration: Long, val size: Long, val folder: String, val added: Long, val width: Int, val height: Int, val mime: String)

class IbrahimLibrary(private val fragment: Fragment, private val root: View) {
    private val context get() = fragment.requireContext()
    private val all = mutableListOf<IbrahimVideo>()
    private val favorites = mutableSetOf<String>()
    private val prefs by lazy { context.getSharedPreferences("ibrahim_library", 0) }
    private val grid = root.findViewById<RecyclerView>(R.id.video_grid)
    private val search = root.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.video_search)
    private val sort = root.findViewById<Spinner>(R.id.video_sort)
    private val count = root.findViewById<TextView>(R.id.video_count)
    private val summary = root.findViewById<TextView>(R.id.video_library_summary)
    private val empty = root.findViewById<TextView>(R.id.video_empty_state)
    private val filters = root.findViewById<ChipGroup>(R.id.video_filter_group)
    private val activeFilters = mutableSetOf<Int>()
    private var sortMode = 0
    private val adapter = VideoGridAdapter()
    private val thumbPool = Executors.newFixedThreadPool(2)
    fun start() {
        favorites.addAll(prefs.getStringSet("favorites", emptySet()) ?: emptySet())
        activeFilters.addAll(prefs.getStringSet("smart_filters", emptySet())?.mapNotNull { it.toIntOrNull() } ?: emptySet())
        grid.layoutManager = GridLayoutManager(context, 2)
        grid.adapter = adapter
        grid.setHasFixedSize(true)
        grid.itemAnimator = null
        sort.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, listOf("الأحدث أولًا", "الأقدم أولًا", "الأكبر مساحة", "الأقل مساحة", "الأطول مدة", "الأقصر مدة", "الاسم: أ - ي", "الاسم: ي - أ"))
        sort.setSelection(0)
        sort.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) { sortMode = position; applyFilters() }
        }
        search.doAfterTextChanged { applyFilters() }
        filters.removeAllViews()
        addFilter("الكل", 0, true); addSmartFilterChip()
        root.findViewById<View>(R.id.refresh_library).setOnClickListener { loadVideos() }
        showEmpty("جارٍ فحص ملفات الفيديو على الجهاز...")
        if (hasPermission()) loadVideos() else requestPermission()
    }

    private fun addFilter(label: String, mode: Int, checked: Boolean = false) {
        val chip = Chip(context).apply {
            text = label; isCheckable = true; isChecked = checked
            setTextColor(Color.WHITE)
            chipBackgroundColor = android.content.res.ColorStateList.valueOf(Color.rgb(29, 48, 72))
            chipStrokeColor = android.content.res.ColorStateList.valueOf(Color.rgb(52, 70, 95))
            chipStrokeWidth = dp(1).toFloat(); textSize = 11f
            setOnClickListener { activeFilters.clear(); persistFilters(); applyFilters() }
        }
        filters.addView(chip)
    }

    private fun addSmartFilterChip() {
        val chip = Chip(context).apply {
            text = "تصفية ذكية"; isCheckable = false
            setTextColor(Color.WHITE)
            chipBackgroundColor = android.content.res.ColorStateList.valueOf(Color.rgb(29, 48, 72))
            chipStrokeColor = android.content.res.ColorStateList.valueOf(Color.rgb(52, 70, 95))
            chipStrokeWidth = dp(1).toFloat()
            setOnClickListener { showSmartFilters() }
        }
        filters.addView(chip)
    }

    private fun showSmartFilters() {
        val labels = arrayOf("المفضلة فقط", "أكبر من 500 ميجابايت", "أقل من 100 ميجابايت", "أطول من 30 دقيقة", "أقصر من 5 دقائق", "دقة 720p فأعلى", "دقة 1080p فأعلى", "دقة 4K")
        val checked = BooleanArray(labels.size) { activeFilters.contains(it) }
        AlertDialog.Builder(context).setTitle("التصفية الذكية")
            .setMultiChoiceItems(labels, checked) { _, which, selected ->
                if (selected) activeFilters.add(which) else activeFilters.remove(which)
            }
            .setNeutralButton("مسح الكل") { _, _ -> activeFilters.clear(); persistFilters(); applyFilters() }
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("تطبيق") { _, _ -> persistFilters(); applyFilters() }
            .show()
    }

    private fun persistFilters() {
        prefs.edit().putStringSet("smart_filters", activeFilters.map { it.toString() }.toSet()).apply()
    }

    private fun requestPermission() {
        val p = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        fragment.requestPermissions(p, 4173)
    }

    private fun hasPermission() = when {
        Build.VERSION.SDK_INT >= 34 -> ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        Build.VERSION.SDK_INT >= 33 -> ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
        else -> ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    fun onResume() { if (hasPermission()) loadVideos() }
    fun onPermissionResult() { if (hasPermission()) loadVideos() else showEmpty("اسمح بالوصول إلى الفيديوهات لعرض مكتبتك تلقائيًا") }

    private fun loadVideos() {
        if (!hasPermission()) return
        showEmpty("جارٍ تحديث المكتبة...")
        Thread {
            val found = mutableListOf<IbrahimVideo>()
            val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val cols = if (Build.VERSION.SDK_INT >= 29) arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.RELATIVE_PATH, MediaStore.Video.Media.WIDTH, MediaStore.Video.Media.HEIGHT, MediaStore.Video.Media.MIME_TYPE) else arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.MIME_TYPE)
            try {
                context.contentResolver.query(collection, cols, null, null, null)?.use { c: Cursor ->
                    val id = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val name = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val duration = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val size = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val date = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                    val folder = if (Build.VERSION.SDK_INT >= 29) c.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH) else -1
                    val width = if (Build.VERSION.SDK_INT >= 29) c.getColumnIndex(MediaStore.Video.Media.WIDTH) else -1
                    val height = if (Build.VERSION.SDK_INT >= 29) c.getColumnIndex(MediaStore.Video.Media.HEIGHT) else -1
                    val mime = c.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
                    while (c.moveToNext()) {
                        val mediaId = c.getLong(id)
                        found.add(IbrahimVideo(Uri.withAppendedPath(collection, mediaId.toString()), c.getString(name) ?: "فيديو بدون اسم", c.getLong(duration), c.getLong(size), if (folder >= 0) c.getString(folder).orEmpty() else "", c.getLong(date), if (width >= 0) c.getInt(width) else 0, if (height >= 0) c.getInt(height) else 0, if (mime >= 0) c.getString(mime).orEmpty() else ""))
                    }
                }
            } catch (_: Exception) { }
            fragment.activity?.runOnUiThread { all.clear(); all.addAll(found); applyFilters() }
        }.start()
    }

    private fun applyFilters() {
        if (!fragment.isAdded) return
        val q = search.text?.toString()?.trim()?.lowercase(Locale.getDefault()).orEmpty()
        val result = all.filter { v ->
            val textMatch = q.isBlank() || v.title.lowercase(Locale.getDefault()).contains(q) || v.folder.lowercase(Locale.getDefault()).contains(q)
            val filterMatch = (0 !in activeFilters || favorites.contains(v.uri.toString())) &&
                (1 !in activeFilters || v.size >= 500L * 1024 * 1024) &&
                (2 !in activeFilters || v.size <= 100L * 1024 * 1024) &&
                (3 !in activeFilters || v.duration >= 30L * 60 * 1000) &&
                (4 !in activeFilters || v.duration in 1L..(5L * 60 * 1000)) &&
                (5 !in activeFilters || maxOf(v.width, v.height) >= 720) &&
                (6 !in activeFilters || maxOf(v.width, v.height) >= 1080) &&
                (7 !in activeFilters || maxOf(v.width, v.height) >= 2160)
            textMatch && filterMatch
        }.let { list -> when (sortMode) {
            1 -> list.sortedBy { it.added }
            2 -> list.sortedByDescending { it.size }
            3 -> list.sortedBy { it.size }
            4 -> list.sortedByDescending { it.duration }
            5 -> list.sortedBy { it.duration }
            6 -> list.sortedBy { it.title.lowercase(Locale.getDefault()) }
            7 -> list.sortedByDescending { it.title.lowercase(Locale.getDefault()) }
            else -> list.sortedByDescending { it.added }
        } }
        adapter.submit(result)
        count.text = "${all.size} فيديو"
        summary.text = "${result.size} ظاهر • ${android.text.format.Formatter.formatFileSize(context, result.sumOf { it.size })}"
        if (result.isEmpty()) showEmpty(if (all.isEmpty()) "لم يتم العثور على فيديوهات. استخدم تصفح الملفات أو اختر مجلدًا." else "لا توجد نتائج مطابقة للفلاتر الحالية") else empty.visibility = View.GONE
    }

    private fun showEmpty(message: String) { empty.text = message; empty.visibility = View.VISIBLE }
    private fun open(v: IbrahimVideo) {
        val i = Intent(Intent.ACTION_VIEW, v.uri).apply { setClass(context, MPVActivity::class.java); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        fragment.startActivity(i)
    }
    private fun favorite(v: IbrahimVideo) {
        val key = v.uri.toString()
        if (!favorites.add(key)) favorites.remove(key)
        prefs.edit().putStringSet("favorites", favorites.toSet()).apply()
        applyFilters()
    }
    private fun duration(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0); val h = s / 3600; val m = (s % 3600) / 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s % 60) else String.format(Locale.US, "%02d:%02d", m, s % 60)
    }
    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    private inner class VideoGridAdapter : RecyclerView.Adapter<VideoGridAdapter.Holder>() {
        private val items = mutableListOf<IbrahimVideo>()
        fun submit(values: List<IbrahimVideo>) { items.clear(); items.addAll(values); notifyDataSetChanged() }
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val card = com.google.android.material.card.MaterialCardView(context).apply {
                radius = dp(15).toFloat(); cardElevation = 0f; strokeWidth = dp(1)
                strokeColor = Color.rgb(40, 55, 75); setCardBackgroundColor(Color.rgb(20, 30, 45))
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(4); marginEnd = dp(4); bottomMargin = dp(9) }
            }
            val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val frame = FrameLayout(context).apply { background = GradientDrawable().apply { setColor(Color.rgb(32, 47, 67)); cornerRadius = dp(12).toFloat() } }
            val image = ImageView(context).apply { layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(112)); scaleType = ImageView.ScaleType.CENTER_CROP; contentDescription = "صورة مصغرة للفيديو" }
            frame.addView(image)
            val dur = TextView(context).apply {
                textSize = 10f; setTextColor(Color.WHITE); setPadding(dp(6), dp(3), dp(6), dp(3))
                background = GradientDrawable().apply { setColor(0xCC080D15.toInt()); cornerRadius = dp(7).toFloat() }
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(6), dp(6)) }
            }
            frame.addView(dur); body.addView(frame)
            val title = TextView(context).apply { textSize = 12f; maxLines = 2; minLines = 2; setTextColor(Color.rgb(243, 246, 252)); setPadding(dp(8), dp(7), dp(8), 0); typeface = android.graphics.Typeface.DEFAULT_BOLD }
            val meta = TextView(context).apply { textSize = 10f; setTextColor(Color.rgb(146, 164, 188)); setPadding(dp(8), dp(3), dp(8), dp(9)) }
            body.addView(title); body.addView(meta); card.addView(body)
            return Holder(card, image, dur, title, meta)
        }
        override fun onBindViewHolder(h: Holder, pos: Int) {
            val v = items[pos]; h.title.text = v.title; h.duration.text = duration(v.duration)
            val resolution = if (v.width > 0 && v.height > 0) " • ${v.width}×${v.height}" else ""
            val format = v.mime.substringAfter("/", "").takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT)?.let { " • $it" } ?: ""
            h.meta.text = android.text.format.Formatter.formatFileSize(context, v.size) + resolution + format + if (favorites.contains(v.uri.toString())) "  ★" else ""
            h.itemView.setOnClickListener { open(v) }; h.itemView.setOnLongClickListener { favorite(v); true }
            h.image.tag = v.uri.toString(); h.image.setImageDrawable(null)
            thumbPool.execute {
                val bitmap: Bitmap? = try { if (Build.VERSION.SDK_INT >= 29) context.contentResolver.loadThumbnail(v.uri, Size(dp(320), dp(180)), null) else null } catch (_: Exception) { null }
                if (bitmap != null && fragment.isAdded) fragment.activity?.runOnUiThread { if (h.image.tag == v.uri.toString()) h.image.setImageBitmap(bitmap) }
            }
        }
        override fun getItemCount() = items.size
        inner class Holder(view: View, val image: ImageView, val duration: TextView, val title: TextView, val meta: TextView) : RecyclerView.ViewHolder(view)
    }
}