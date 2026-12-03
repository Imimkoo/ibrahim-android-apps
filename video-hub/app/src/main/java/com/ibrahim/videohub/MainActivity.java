package com.ibrahim.videohub;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {
    private static final String PREFS = "ibrahim_video_hub";
    private static final String KEY_SOURCES = "peertube_sources";
    private static final String KEY_AGE = "age_confirmed";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService networkPool = Executors.newFixedThreadPool(6);
    private final List<String> sources = new ArrayList<>();
    private final List<Video> results = new ArrayList<>();

    private LinearLayout root;
    private LinearLayout sourcesBox;
    private LinearLayout resultsBox;
    private EditText sourceInput;
    private EditText searchInput;
    private TextView status;
    private ProgressBar progress;
    private boolean uiReady = false;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(14, 16, 22));
        getWindow().setNavigationBarColor(Color.rgb(14, 16, 22));
        if (getPreferencesStore().getBoolean(KEY_AGE, false)) {
            buildUi();
        } else {
            showAgeGate();
        }
    }

    private SharedPreferences getPreferencesStore() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private void showAgeGate() {
        new AlertDialog.Builder(this)
                .setTitle("بوابة المحتوى")
                .setMessage("هذا التطبيق مخصص للبالغين فقط. بالمتابعة تؤكد أنك تبلغ 18 عاماً أو أكثر، وأنك ستستخدم مصادر ومحتوى قانونياً وبموافقة أصحاب الحقوق.")
                .setCancelable(false)
                .setPositiveButton("أؤكد أن عمري 18+ وأتابع", (d, w) -> {
                    getPreferencesStore().edit().putBoolean(KEY_AGE, true).apply();
                    buildUi();
                })
                .setNegativeButton("خروج", (d, w) -> finish())
                .show();
    }

    private void buildUi() {
        if (uiReady) return;
        uiReady = true;
        sources.clear();
        JSONArray saved = null;
        try { saved = new JSONArray(getPreferencesStore().getString(KEY_SOURCES, "[]")); }
        catch (Exception ignored) {}
        if (saved != null) {
            for (int i = 0; i < saved.length(); i++) {
                String item = saved.optString(i, "");
                if (!item.isEmpty() && !sources.contains(item)) sources.add(item);
            }
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(26));
        root.setBackgroundColor(Color.rgb(14, 16, 22));
        scroll.addView(root);
        setContentView(scroll);

        TextView title = text("IBRAHIM VIDEO HUB", 22, true, Color.WHITE);
        title.setLetterSpacing(0.04f);
        root.addView(title);

        TextView subtitle = text("فهرس فيديوهات متعدد المصادر · مشغل مدمج · 18+", 13, false, 0xFFB6BEC9);
        subtitle.setPadding(0, dp(5), 0, dp(18));
        root.addView(subtitle);

        section("مصادر الفيديو");
        TextView sourceHelp = text("أضف عناوين خوادم PeerTube التي تسمح بالبحث العام. التطبيق لا يفحص مواقع عشوائية ولا يتجاوز تسجيل الدخول أو حماية المحتوى.", 13, false, 0xFFB6BEC9);
        root.addView(sourceHelp);

        LinearLayout sourceRow = new LinearLayout(this);
        sourceRow.setOrientation(LinearLayout.HORIZONTAL);
        sourceRow.setGravity(Gravity.CENTER_VERTICAL);
        sourceInput = input("https://server.example");
        sourceRow.addView(sourceInput, new LinearLayout.LayoutParams(0, dp(48), 1));
        Button addSource = button("إضافة");
        addSource.setOnClickListener(v -> addSource());
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(dp(82), dp(48));
        addLp.setMargins(dp(8), 0, 0, 0);
        sourceRow.addView(addSource, addLp);
        root.addView(sourceRow);

        sourcesBox = new LinearLayout(this);
        sourcesBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sourcesLp = new LinearLayout.LayoutParams(-1, -2);
        sourcesLp.topMargin = dp(8);
        root.addView(sourcesBox, sourcesLp);
        renderSources();

        section("اكتشاف الفيديوهات");
        searchInput = input("اكتب كلمة بحث أو وسم");
        root.addView(searchInput, new LinearLayout.LayoutParams(-1, dp(48)));

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        Button search = button("بحث في كل المصادر");
        search.setOnClickListener(v -> {
            hideKeyboard();
            searchVideos(searchInput.getText().toString().trim());
        });
        actionRow.addView(search, new LinearLayout.LayoutParams(0, dp(48), 1));
        Button discover = button("ترشيحات");
        discover.setOnClickListener(v -> {
            hideKeyboard();
            searchVideos("");
        });
        LinearLayout.LayoutParams discoverLp = new LinearLayout.LayoutParams(dp(104), dp(48));
        discoverLp.setMargins(dp(8), 0, 0, 0);
        actionRow.addView(discover, discoverLp);
        root.addView(actionRow);

        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams progressLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        progressLp.gravity = Gravity.CENTER_HORIZONTAL;
        progressLp.topMargin = dp(12);
        root.addView(progress, progressLp);

        status = text("أضف مصدراً ثم ابدأ البحث. النتائج تعرض فقط الفيديوهات التي يصنّفها المصدر صراحةً كمحتوى جنسي للبالغين.", 13, false, 0xFFB6BEC9);
        status.setPadding(0, dp(12), 0, dp(8));
        root.addView(status);

        section("النتائج والاقتراحات");
        resultsBox = new LinearLayout(this);
        resultsBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(resultsBox);

        TextView footer = text("المصادر الخارجية تتحكم في إتاحة الفيديو والتضمين. لا يضمن التطبيق وجود نتائج على كل خادم.", 11, false, 0xFF7D8794);
        footer.setPadding(0, dp(22), 0, 0);
        root.addView(footer);
    }

    private void addSource() {
        String raw = sourceInput.getText().toString().trim();
        String normalized = normalizeServer(raw);
        if (normalized == null) {
            toast("اكتب عنوان خادم صحيح يبدأ بـ https://");
            return;
        }
        if (sources.contains(normalized)) {
            toast("هذا المصدر مضاف بالفعل");
            return;
        }
        sources.add(normalized);
        saveSources();
        renderSources();
        sourceInput.setText("");
        toast("تمت إضافة المصدر. سيُختبر عند أول بحث.");
    }

    private String normalizeServer(String raw) {
        try {
            URL url = new URL(raw);
            if (!"https".equalsIgnoreCase(url.getProtocol())) return null;
            if (url.getHost() == null || url.getHost().isEmpty()) return null;
            if (url.getUserInfo() != null || url.getQuery() != null || url.getRef() != null) return null;
            String path = url.getPath();
            if (path != null && !path.isEmpty() && !"/".equals(path)) return null;
            int port = url.getPort();
            return "https://" + url.getHost().toLowerCase(Locale.US) + (port > 0 && port != 443 ? ":" + port : "");
        } catch (Exception e) {
            return null;
        }
    }

    private void saveSources() {
        JSONArray array = new JSONArray();
        for (String source : sources) array.put(source);
        getPreferencesStore().edit().putString(KEY_SOURCES, array.toString()).apply();
    }

    private void renderSources() {
        if (sourcesBox == null) return;
        sourcesBox.removeAllViews();
        if (sources.isEmpty()) {
            TextView empty = text("لم تتم إضافة أي خادم بعد.", 12, false, 0xFF8993A0);
            empty.setPadding(dp(2), dp(8), 0, dp(4));
            sourcesBox.addView(empty);
            return;
        }
        for (String host : new ArrayList<>(sources)) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = text(host, 12, false, 0xFFE0E5EB);
            row.addView(label, new LinearLayout.LayoutParams(0, dp(38), 1));
            Button remove = button("×");
            remove.setOnClickListener(v -> {
                sources.remove(host);
                saveSources();
                renderSources();
            });
            row.addView(remove, new LinearLayout.LayoutParams(dp(42), dp(36)));
            sourcesBox.addView(row);
        }
    }

    private void searchVideos(String query) {
        if (sources.isEmpty()) {
            status.setText("لا توجد مصادر. أضف خادم PeerTube أولاً.");
            return;
        }
        if (query.isEmpty()) {
            status.setText("نجمع الترشيحات العامة من المصادر التي أضفتها…");
        } else {
            status.setText("نبحث في " + sources.size() + " مصدر بالتوازي…");
        }
        progress.setVisibility(View.VISIBLE);
        resultsBox.removeAllViews();
        results.clear();

        final List<String> selectedSources = new ArrayList<>(sources);
        networkPool.execute(() -> {
            List<Future<List<Video>>> futures = new ArrayList<>();
            for (String host : selectedSources) {
                futures.add(networkPool.submit(() -> fetchVideos(host, query)));
            }

            List<Video> combined = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (Future<List<Video>> future : futures) {
                try {
                    for (Video video : future.get(22, TimeUnit.SECONDS)) {
                        String key = video.host + "|" + video.uuid;
                        if (seen.add(key)) combined.add(video);
                    }
                } catch (Exception ignored) {}
            }
            Collections.sort(combined, Comparator.comparingLong((Video v) -> v.views).reversed());
            if (combined.size() > 70) combined = new ArrayList<>(combined.subList(0, 70));
            final List<Video> finalResults = combined;
            mainHandler.post(() -> {
                progress.setVisibility(View.GONE);
                results.clear();
                results.addAll(finalResults);
                if (results.isEmpty()) {
                    status.setText("لم تصل نتائج مصنّفة صراحةً EXPLICIT_SEX من المصادر الحالية. قد لا يدعم الخادم هذه العلامة أو لا توجد نتائج مطابقة.");
                    return;
                }
                status.setText("تم العثور على " + results.size() + " فيديو من " + selectedSources.size() + " مصدر. اضغط على فيديو للتشغيل.");
                renderResults(resultsBox, results);
            });
        });
    }

    private List<Video> fetchVideos(String host, String query) {
        List<Video> out = new ArrayList<>();
        try {
            Uri.Builder builder;
            if (query == null || query.trim().isEmpty()) {
                builder = Uri.parse(host + "/api/v1/recommendations/videos").buildUpon()
                        .appendQueryParameter("count", "25")
                        .appendQueryParameter("nsfw", "true")
                        .appendQueryParameter("nsfwFlagsIncluded", "2");
            } else {
                builder = Uri.parse(host + "/api/v1/search/videos").buildUpon()
                        .appendQueryParameter("search", query)
                        .appendQueryParameter("count", "25")
                        .appendQueryParameter("sort", "trending")
                        .appendQueryParameter("nsfw", "true");
            }
            JSONObject response = getJson(builder.build().toString());
            JSONArray data = response.optJSONArray("data");
            if (data == null) return out;
            for (int i = 0; i < data.length(); i++) {
                JSONObject item = data.optJSONObject(i);
                if (item == null || !isExplicitAdult(item)) continue;
                String uuid = item.optString("uuid", "");
                String name = item.optString("name", "").trim();
                if (uuid.isEmpty() || name.isEmpty()) continue;
                Video video = new Video();
                video.host = host;
                video.uuid = uuid;
                video.title = name;
                video.description = item.optString("truncatedDescription", "");
                video.watchUrl = host + "/videos/watch/" + Uri.encode(uuid);
                String embedPath = item.optString("embedPath", "");
                video.embedUrl = embedPath.startsWith("https://") ? embedPath : (embedPath.startsWith("/") ? host + embedPath : host + "/videos/embed/" + Uri.encode(uuid));
                video.thumbnail = absoluteUrl(host, item.optString("thumbnailPath", ""));
                JSONArray thumbs = item.optJSONArray("thumbnails");
                if (thumbs != null && thumbs.length() > 0) {
                    String fileUrl = thumbs.optJSONObject(0) == null ? "" : thumbs.optJSONObject(0).optString("fileUrl", "");
                    if (!fileUrl.isEmpty()) video.thumbnail = absoluteUrl(host, fileUrl);
                }
                JSONObject account = item.optJSONObject("account");
                JSONObject channel = item.optJSONObject("channel");
                String creator = account == null ? "" : account.optString("displayName", account.optString("name", ""));
                String channelName = channel == null ? "" : channel.optString("displayName", channel.optString("name", ""));
                video.creator = creator;
                video.channel = channelName;
                video.views = item.optLong("views", 0);
                video.duration = item.optLong("duration", 0);
                video.nsfw = true;
                out.add(video);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private boolean isExplicitAdult(JSONObject item) {
        if (!item.optBoolean("nsfw", false)) return false;
        // PeerTube NSFW flag 2 is EXPLICIT_SEX; ignore violent/other NSFW flags.
        return (item.optInt("nsfwFlags", 0) & 2) != 0;
    }

    private JSONObject getJson(String address) throws Exception {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(address);
            if (!"https".equalsIgnoreCase(url.getProtocol())) throw new SecurityException("HTTPS required");
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "IbrahimVideoHub/1.0 Android");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
            try (InputStream in = connection.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int n;
                int total = 0;
                while ((n = in.read(buffer)) != -1) {
                    total += n;
                    if (total > 3_000_000) throw new IllegalStateException("Response too large");
                    out.write(buffer, 0, n);
                }
                return new JSONObject(out.toString("UTF-8"));
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static String absoluteUrl(String host, String path) {
        if (path == null || path.isEmpty()) return "";
        if (path.startsWith("https://")) return path;
        if (path.startsWith("/")) return host + path;
        return host + "/" + path;
    }

    private void renderResults(LinearLayout target, List<Video> videos) {
        target.removeAllViews();
        for (Video video : videos) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(10), dp(9), dp(10), dp(9));
            card.setBackgroundColor(Color.rgb(27, 31, 40));
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
            cardLp.bottomMargin = dp(8);
            target.addView(card, cardLp);

            ImageView image = new ImageView(this);
            image.setBackgroundColor(Color.rgb(44, 50, 63));
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(image, new LinearLayout.LayoutParams(dp(116), dp(76)));
            loadThumbnail(video.thumbnail, image);

            LinearLayout details = new LinearLayout(this);
            details.setOrientation(LinearLayout.VERTICAL);
            details.setPadding(dp(10), 0, 0, 0);
            card.addView(details, new LinearLayout.LayoutParams(0, -2, 1));

            TextView name = text(video.title, 14, true, Color.WHITE);
            details.addView(name);
            String creator = video.creator.isEmpty() ? video.host : video.creator;
            if (!video.channel.isEmpty()) creator += " · " + video.channel;
            TextView meta = text(creator, 11, false, 0xFFB0B9C5);
            meta.setPadding(0, dp(4), 0, 0);
            details.addView(meta);
            TextView counts = text(formatNumber(video.views) + " مشاهدة · " + formatDuration(video.duration), 11, false, 0xFF8793A2);
            counts.setPadding(0, dp(3), 0, 0);
            details.addView(counts);
            card.setOnClickListener(v -> openVideo(video));
        }
    }

    private void loadThumbnail(String address, ImageView target) {
        if (address == null || address.isEmpty() || !address.startsWith("https://")) return;
        networkPool.execute(() -> {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(address).openConnection();
                connection.setConnectTimeout(7000);
                connection.setReadTimeout(9000);
                connection.setRequestProperty("User-Agent", "IbrahimVideoHub/1.0");
                try (InputStream in = connection.getInputStream()) {
                    Bitmap bitmap = BitmapFactory.decodeStream(in);
                    if (bitmap != null) mainHandler.post(() -> target.setImageBitmap(bitmap));
                }
            } catch (Exception ignored) {
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }

    private void openVideo(Video video) {
        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putExtra("host", video.host);
        intent.putExtra("uuid", video.uuid);
        intent.putExtra("title", video.title);
        intent.putExtra("watch_url", video.watchUrl);
        intent.putExtra("embed_url", video.embedUrl);
        startActivity(intent);
    }

    private TextView text(String value, int size, boolean bold, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private void section(String label) {
        TextView heading = text(label, 16, true, 0xFFF1F3F6);
        heading.setPadding(0, dp(18), 0, dp(8));
        root.addView(heading);
    }

    private EditText input(String hint) {
        EditText edit = new EditText(this);
        edit.setSingleLine(true);
        edit.setTextSize(14);
        edit.setTextColor(Color.WHITE);
        edit.setHintTextColor(0xFF8490A0);
        edit.setHint(hint);
        edit.setPadding(dp(12), 0, dp(12), 0);
        edit.setBackgroundColor(Color.rgb(31, 36, 46));
        return edit;
    }

    private Button button(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(12);
        button.setTextColor(Color.WHITE);
        button.setAllCaps(false);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(52, 85, 126)));
        return button;
    }

    private String formatNumber(long value) {
        return NumberFormat.getIntegerInstance(Locale.getDefault()).format(value);
    }

    private String formatDuration(long seconds) {
        if (seconds <= 0) return "مدة غير معروفة";
        long minutes = seconds / 60;
        return minutes + " دقيقة";
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        } catch (Exception ignored) {}
    }

    private void toast(String message) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        networkPool.shutdownNow();
    }

    static class Video {
        String host = "";
        String uuid = "";
        String title = "";
        String description = "";
        String creator = "";
        String channel = "";
        String thumbnail = "";
        String watchUrl = "";
        String embedUrl = "";
        long views = 0;
        long duration = 0;
        boolean nsfw = false;
    }
}
