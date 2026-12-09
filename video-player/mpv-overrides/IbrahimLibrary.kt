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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import java.util.Locale
import java.util.concurrent.Executors

private data class IbrahimVideo(val uri: Uri, val title: String, val duration: Long, val size: Long, val folder: String, val added: Long)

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
    private var filterMode = 0
    private var sortMode = 0
    private val adapter = VideoGridAdapter()
    private val thumbPool = Executors.newFixedThreadPool(2)
    private val permissionLauncher = fragment.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasPermission()) loadVideos() else showEmpty("اسمح بالوصول إلى الفيديوهات لعرض مكتبتك تلقائيًا")
    }

    fun start() {
        favorites.addAll(prefs.getStringSet("favorites", emptySet()) ?: emptySet())
        grid.layoutManager = GridLayoutManager(context, 2)
        grid.adapter = adapter
        grid.setHasFixedSize(true)
        grid.itemAnimator = null
        sort.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, listOf("الأحدث أولًا", "الأكبر مساحة", "الأطول مدة", "الاسم: أ - ي", "الأقدم أولًا"))
        sort.setSelection(0)
        sort.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) { sortMode = position; applyFilters() }
        }
        search.doAfterTextChanged { applyFilters() }
        filters.removeAllViews()
        addFilter("الكل", 0, true); addFilter("المفضلة", 1); addFilter("أكبر من 500 MB", 2); addFilter("أطول من 30 دقيقة", 3)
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
            setOnClickListener { filterMode = mode; applyFilters() }
        }
        filters.addView(chip)
    }

    private fun requestPermission() {
        val p = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(p)
    }

    private fun hasPermission() = when {
        Build.VERSION.SDK_INT >= 34 -> ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        Build.VERSION.SDK_INT >= 33 -> ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
        else -> ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    fun onResume() { if (hasPermission()) loadVideos() }

    private fun loadVideos() {
        if (!hasPermission()) return
        showEmpty("جارٍ تحديث المكتبة...")
        Thread {
            val found = mutableListOf<IbrahimVideo>()
            val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val cols = if (Build.VERSION.SDK_INT >= 29) arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.RELATIVE_PATH) else arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DATE_ADDED)
            try {
                context.contentResolver.query(collection, cols, null, null, null)?.use { c: Cursor ->
                    val id = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val name = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val duration = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val size = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val date = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                    val folder = if (Build.VERSION.SDK_INT >= 29) c.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH) else -1
                    while (c.moveToNext()) {
                        val mediaId = c.getLong(id)
                        found.add(IbrahimVideo(Uri.withAppendedPath(collection, mediaId.toString()), c.getString(name) ?: "فيديو بدون اسم", c.getLong(duration), c.getLong(size), if (folder >= 0) c.getString(folder).orEmpty() else "", c.getLong(date)))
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
            val filterMatch = when (filterMode) { 1 -> favorites.contains(v.uri.toString()); 2 -> v.size >= 500L * 1024 * 1024; 3 -> v.duration >= 30L * 60 * 1000; else -> true }
            textMatch && filterMatch
        }.let { list -> when (sortMode) { 1 -> list.sortedByDescending { it.size }; 2 -> list.sortedByDescending { it.duration }; 3 -> list.sortedBy { it.title.lowercase(Locale.getDefault()) }; 4 -> list.sortedBy { it.added }; else -> list.sortedByDescending { it.added } } }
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
            h.meta.text = android.text.format.Formatter.formatFileSize(context, v.size) + if (favorites.contains(v.uri.toString())) "  ★" else ""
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