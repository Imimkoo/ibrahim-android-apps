package com.ibrahim.player

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import java.util.Locale
import java.util.concurrent.Executors

data class VideoItem(
    val uri: String,
    val title: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val folder: String,
    val dateAdded: Long
)

class MainActivity : AppCompatActivity() {
    private val videos = mutableListOf<VideoItem>()
    private lateinit var adapter: VideoAdapter
    private lateinit var list: RecyclerView
    private lateinit var status: TextView
    private lateinit var search: EditText
    private var favoritesOnly = false
    private val favorites = mutableSetOf<String>()
    private val prefs by lazy { getSharedPreferences("ibrahim_player", MODE_PRIVATE) }

    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val data = result.data ?: return@registerForActivityResult
            val selected = mutableListOf<Uri>()
            data.clipData?.let { clip ->
                for (i in 0 until clip.itemCount) selected.add(clip.getItemAt(i).uri)
            }
            data.data?.let { if (selected.isEmpty()) selected.add(it) }
            if (selected.isNotEmpty()) {
                selected.forEach { uri ->
                    try {
                        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (_: Exception) { }
                }
                openQueue(selected.map { it.toString() }, 0)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(16, 20, 29)
        window.navigationBarColor = Color.rgb(16, 20, 29)
        favorites.addAll(prefs.getStringSet("favorites", emptySet()) ?: emptySet())
        setContentView(buildHome())
        handleIncomingIntent(intent)
        ensureLibraryAccess()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (hasVideoPermission()) loadVideos()
    }

    private fun buildHome(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(16, 20, 29))
            setPadding(dp(20), dp(18), dp(20), dp(8))
        }

        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = TextView(this).apply {
            text = "IBRAHIM PLAYER"
            textSize = 12f
            letterSpacing = 0.16f
            setTextColor(Color.rgb(142, 184, 255))
        }
        val version = TextView(this).apply {
            text = "  •  ARM64"
            textSize = 11f
            setTextColor(Color.rgb(126, 140, 163))
        }
        brandRow.addView(brand)
        brandRow.addView(version)
        root.addView(brandRow)

        val title = TextView(this).apply {
            text = "مكتبة الفيديو"
            textSize = 27f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(0, dp(7), 0, dp(2))
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "كل ملفاتك في مكان واحد، وتشغيل بمحرك VLC"
            textSize = 13f
            setTextColor(Color.rgb(162, 174, 194))
        }
        root.addView(subtitle)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(17), 0, dp(12))
        }
        val open = MaterialButton(this).apply {
            text = "فتح ملفات"
            textSize = 13f
            setOnClickListener { chooseFiles() }
            cornerRadius = dp(16)
            insetTop = 0
            insetBottom = 0
        }
        actions.addView(open, LinearLayout.LayoutParams(0, dp(46), 1f))
        val fav = MaterialButton(this).apply {
            text = "★ المفضلة"
            textSize = 12f
            cornerRadius = dp(16)
            insetTop = 0
            insetBottom = 0
            setOnClickListener {
                favoritesOnly = !favoritesOnly
                text = if (favoritesOnly) "عرض الكل" else "★ المفضلة"
                applyFilter()
            }
        }
        actions.addView(fav, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(8) })
        val refresh = MaterialButton(this).apply {
            text = "↻"
            textSize = 20f
            minWidth = dp(48)
            cornerRadius = dp(16)
            insetTop = 0
            insetBottom = 0
            setOnClickListener { loadVideos() }
        }
        actions.addView(refresh, LinearLayout.LayoutParams(dp(52), dp(46)).apply { marginStart = dp(8) })
        root.addView(actions)

        search = EditText(this).apply {
            hint = "ابحث باسم الفيديو أو المجلد"
            setHintTextColor(Color.rgb(120, 133, 154))
            setTextColor(Color.WHITE)
            textSize = 14f
            setSingleLine(true)
            setPadding(dp(16), 0, dp(16), 0)
            background = rounded(Color.rgb(29, 36, 49), dp(15))
        }
        root.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = applyFilter()
            override fun afterTextChanged(s: Editable?) = Unit
        })

        val section = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(17), 0, dp(7))
        }
        val label = TextView(this).apply {
            text = "الفيديوهات"
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        section.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        status = TextView(this).apply {
            text = "جارٍ قراءة المكتبة…"
            textSize = 11f
            setTextColor(Color.rgb(126, 140, 163))
        }
        section.addView(status)
        root.addView(section)

        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            itemAnimator = null
            clipToPadding = false
            setPadding(0, 0, 0, dp(14))
        }
        adapter = VideoAdapter(
            onOpen = { item -> openFromLibrary(item) },
            onFavorite = { item -> toggleFavorite(item) }
        )
        list.adapter = adapter
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun ensureLibraryAccess() {
        if (hasVideoPermission()) {
            loadVideos()
            return
        }
        val permissions = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        requestPermissions(permissions, 4102)
    }

    private fun hasVideoPermission(): Boolean {
        return when {
            Build.VERSION.SDK_INT >= 34 ->
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
            Build.VERSION.SDK_INT >= 33 ->
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
            else ->
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 4102) {
            if (hasVideoPermission()) loadVideos()
            else {
                status.text = "اسمح بالوصول للمكتبة أو استخدم «فتح ملفات»"
                Toast.makeText(this, "يمكنك فتح أي فيديو يدويًا من زر فتح ملفات", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun loadVideos() {
        if (!hasVideoPermission()) {
            status.text = "لا يوجد إذن للمكتبة"
            return
        }
        Thread {
            val result = mutableListOf<VideoItem>()
            val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_ADDED,
                MediaStore.Video.Media.RELATIVE_PATH
            )
            try {
                contentResolver.query(
                    collection,
                    projection,
                    null,
                    null,
                    "${MediaStore.Video.Media.DATE_ADDED} DESC"
                )?.use { cursor: Cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                    val folderCol = cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        result.add(
                            VideoItem(
                                uri = ContentUris.withAppendedId(collection, id).toString(),
                                title = cursor.getString(nameCol) ?: "فيديو بدون اسم",
                                durationMs = cursor.getLong(durationCol),
                                sizeBytes = cursor.getLong(sizeCol),
                                folder = if (folderCol >= 0) cursor.getString(folderCol).orEmpty() else "",
                                dateAdded = cursor.getLong(dateCol)
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "تعذر قراءة بعض الملفات" }
            }
            runOnUiThread {
                videos.clear()
                videos.addAll(result)
                applyFilter()
                if (result.isEmpty()) {
                    status.text = "لم تظهر فيديوهات — استخدم فتح ملفات"
                }
            }
        }.start()
    }

    private fun applyFilter() {
        if (!::adapter.isInitialized) return
        val query = if (::search.isInitialized) search.text?.toString()?.trim()?.lowercase(Locale.getDefault()).orEmpty() else ""
        val filtered = videos.filter { item ->
            val matchesText = query.isBlank() ||
                item.title.lowercase(Locale.getDefault()).contains(query) ||
                item.folder.lowercase(Locale.getDefault()).contains(query)
            matchesText && (!favoritesOnly || favorites.contains(item.uri))
        }
        adapter.submit(filtered)
        if (::status.isInitialized) {
            status.text = when {
                favoritesOnly -> "${filtered.size} في المفضلة"
                query.isNotBlank() -> "${filtered.size} نتيجة"
                else -> "${videos.size} فيديو"
            }
        }
    }

    private fun openFromLibrary(item: VideoItem) {
        val index = videos.indexOfFirst { it.uri == item.uri }.coerceAtLeast(0)
        openQueue(videos.map { it.uri }, index)
    }

    private fun chooseFiles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        filePicker.launch(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { openQueue(listOf(it.toString()), 0) }
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                uri?.let { openQueue(listOf(it.toString()), 0) }
            }
        }
    }

    private fun openQueue(uris: List<String>, index: Int) {
        if (uris.isEmpty()) return
        val launch = Intent(this, PlayerActivity::class.java).apply {
            putStringArrayListExtra(PlayerActivity.EXTRA_QUEUE, ArrayList(uris))
            putExtra(PlayerActivity.EXTRA_INDEX, index.coerceIn(0, uris.lastIndex))
        }
        startActivity(launch)
    }

    private fun toggleFavorite(item: VideoItem) {
        if (!favorites.add(item.uri)) favorites.remove(item.uri)
        prefs.edit().putStringSet("favorites", favorites.toSet()).apply()
        applyFilter()
    }

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private inner class VideoAdapter(
        private val onOpen: (VideoItem) -> Unit,
        private val onFavorite: (VideoItem) -> Unit
    ) : RecyclerView.Adapter<VideoAdapter.Holder>() {
        private val items = mutableListOf<VideoItem>()
        private val thumbnails = Executors.newFixedThreadPool(2)

        fun submit(newItems: List<VideoItem>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val card = MaterialCardView(this@MainActivity).apply {
                radius = dp(17).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = Color.rgb(41, 51, 68)
                setCardBackgroundColor(Color.rgb(24, 30, 42))
                useCompatPadding = false
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(9) }
            }
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(10), dp(8), dp(10))
            }
            val thumbFrame = FrameLayout(this@MainActivity).apply {
                background = rounded(Color.rgb(38, 48, 65), 12)
            }
            val thumb = ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = "صورة مصغرة للفيديو"
            }
            thumbFrame.addView(thumb, FrameLayout.LayoutParams(dp(112), dp(72)))
            row.addView(thumbFrame, LinearLayout.LayoutParams(dp(112), dp(72)))
            val details = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(4), 0)
            }
            val title = TextView(this@MainActivity).apply {
                textSize = 13.5f
                maxLines = 2
                setTextColor(Color.WHITE)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            val info = TextView(this@MainActivity).apply {
                textSize = 11f
                setTextColor(Color.rgb(145, 159, 181))
                setPadding(0, dp(6), 0, 0)
            }
            val folder = TextView(this@MainActivity).apply {
                textSize = 10f
                maxLines = 1
                setTextColor(Color.rgb(112, 131, 157))
                setPadding(0, dp(3), 0, 0)
            }
            details.addView(title)
            details.addView(info)
            details.addView(folder)
            row.addView(details, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val favorite = TextView(this@MainActivity).apply {
                textSize = 21f
                gravity = Gravity.CENTER
                setPadding(dp(7), dp(5), dp(5), dp(5))
            }
            row.addView(favorite, LinearLayout.LayoutParams(dp(40), dp(48)))
            card.addView(row)
            return Holder(card, thumb, title, info, folder, favorite)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            holder.title.text = item.title
            holder.info.text = "${formatDuration(item.durationMs)}   •   ${android.text.format.Formatter.formatFileSize(this@MainActivity, item.sizeBytes)}"
            holder.folder.text = item.folder.ifBlank { "مجلد غير محدد" }
            holder.favorite.text = if (favorites.contains(item.uri)) "★" else "☆"
            holder.favorite.setTextColor(if (favorites.contains(item.uri)) Color.rgb(255, 205, 92) else Color.rgb(130, 145, 168))
            holder.favorite.setOnClickListener { onFavorite(item) }
            holder.itemView.setOnClickListener { onOpen(item) }
            holder.thumb.tag = item.uri
            holder.thumb.setImageDrawable(null)
            holder.thumb.setBackgroundColor(Color.rgb(38, 48, 65))
            thumbnails.execute {
                val bitmap = try {
                    val uri = Uri.parse(item.uri)
                    if (Build.VERSION.SDK_INT >= 29) {
                        contentResolver.loadThumbnail(uri, Size(dp(224), dp(144)), null)
                    } else {
                        val retriever = android.media.MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(this@MainActivity, uri)
                            retriever.getFrameAtTime(1_000_000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        } finally { retriever.release() }
                    }
                } catch (_: Exception) { null }
                if (bitmap != null) runOnUiThread {
                    if (holder.thumb.tag == item.uri) holder.thumb.setImageBitmap(bitmap)
                }
            }
        }

        override fun getItemCount(): Int = items.size

        inner class Holder(
            view: View,
            val thumb: ImageView,
            val title: TextView,
            val info: TextView,
            val folder: TextView,
            val favorite: TextView
        ) : RecyclerView.ViewHolder(view)
    }

    private fun formatDuration(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val seconds = total % 60
        return if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        else String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
