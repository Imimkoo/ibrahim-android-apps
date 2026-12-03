package com.ibrahim.videohub;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    static final String INDEX_ORIGIN = "https://sepiasearch.org";
    static final String PREFS = "ibrahim_video_hub_global";
    static final String KEY_AGE = "age_confirmed";
    static final int PAGE_SIZE = 30;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService networkPool = Executors.newFixedThreadPool(5);
    private final List<Video> results = new ArrayList<>();
    private final Set<String> seen = new HashSet<>();

    private LinearLayout resultsBox;
    private EditText searchInput;
    private TextView status;
    private ProgressBar progress;
    private Button moreButton;
    private boolean loading = false;
    private boolean uiReady = false;
    private int generation = 0;
    private int nextOffset = 0;
    private String currentQuery = "";

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(14, 16, 22));
        getWindow().setNavigationBarColor(Color.rgb(14, 16, 22));
        if (getPreferencesStore().getBoolean(KEY_AGE, false)) buildUi();
        else showAgeGate();
    }

    private android.content.SharedPreferences getPreferencesStore() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private void showAgeGate() {
        new AlertDialog.Builder(this)
                .setTitle("بوابة المحتوى")
                .setMessage("هذا التطبيق مخصص للبالغين فقط. بالمتابعة تؤكد أنك تبلغ 18 عاماً أو أكثر، وأنك ستستخدم المحتوى القانوني المنشور بموافقة أصحابه ومشاركة بالغين.")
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

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(18), dp(16), dp(26));
        root.setBackgroundColor(Color.rgb(14, 16, 22));
        scroll.addView(root);
        setContentView(scroll);

        TextView title = text("IBRAHIM VIDEO HUB", 22, true, Color.WHITE);
        title.setLetterSpacing(0.04f);
        root.addView(title);

        TextView subtitle = text("فهرس عالمي موحد · مصادر متعددة · مشغل داخلي · 18+", 13, false, 0xFFB6BEC9);
        subtitle.setPadding(0, dp(5), 0, dp(14));
        root.addView(subtitle);

        LinearLayout engineCard = new LinearLayout(this);
        engineCard.setOrientation(LinearLayout.VERTICAL);
        engineCard.setPadding(dp(12), dp(11), dp(12), dp(11));
        engineCard.setBackgroundColor(Color.rgb(27, 38, 52));
        root.addView(engineCard);
        engineCard.addView(text("محرك البحث العالمي: SepiaSearch", 14, true, 0xFFF3F6FA));
        engineCard.addView(text("يبحث في فهرس PeerTube الموحّد ويكتشف خادم كل فيديو تلقائياً. لا تحتاج لإضافة أي عنوان أو تسجيل الدخول إلى خادم.", 12, false, 0xFFB7C4D2));

        searchInput = input("اكتب كلمة أو وسم للبحث في كل المصادر");
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, dp(48));
        searchLp.topMargin = dp(15);
        root.addView(searchInput, searchLp);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams buttonsLp = new LinearLayout.LayoutParams(-1, dp(48));
        buttonsLp.topMargin = dp(8);
        root.addView(buttons, buttonsLp);

        Button search = button("بحث عالمي");
        search.setOnClickListener(v -> {
            hideKeyboard();
            searchVideos(searchInput.getText().toString().trim(), false);
        });
        buttons.addView(search, new LinearLayout.LayoutParams(0, -1, 1));

        Button explore = button("اكتشف الجديد");
        explore.setOnClickListener(v -> {
            searchInput.setText("");
            hideKeyboard();
            searchVideos("", false);
        });
        LinearLayout.LayoutParams exploreLp = new LinearLayout.LayoutParams(0, -1, 1);
        exploreLp.setMargins(dp(8), 0, 0, 0);
        buttons.addView(explore, exploreLp);

        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams progressLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        progressLp.gravity = Gravity.CENTER_HORIZONTAL;
        progressLp.topMargin = dp(12);
        root.addView(progress, progressLp);

        status = text("جارٍ الاتصال بالفهرس العالمي وتجهيز أول مجموعة فيديوهات…", 12, false, 0xFFB6BEC9);
        status.setPadding(0, dp(12), 0, dp(9));
        root.addView(status);

        TextView resultsTitle = text("الفيديوهات المقترحة من خوادم مختلفة", 16, true, 0xFFF1F3F6);
        resultsTitle.setPadding(0, dp(10), 0, dp(8));
        root.addView(resultsTitle);

        resultsBox = new LinearLayout(this);
        resultsBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(resultsBox);

        moreButton = button("تحميل فيديوهات إضافية");
        moreButton.setVisibility(View.GONE);
        moreButton.setOnClickListener(v -> searchVideos(currentQuery, true));
        LinearLayout.LayoutParams moreLp = new LinearLayout.LayoutParams(-1, dp(46));
        moreLp.topMargin = dp(8);
        root.addView(moreButton, moreLp);

        TextView footer = text("الفهرس لا يستضيف الفيديوهات بنفسه. يتم تشغيل كل فيديو من خادمه الأصلي؛ وقد تختلف الإتاحة حسب الخادم وبلدك وسياساته.", 11, false, 0xFF7D8794);
        footer.setPadding(0, dp(22), 0, 0);
        root.addView(footer);

        searchVideos("", false);
    }

    private void searchVideos(String query, boolean append) {
        if (loading && append) return;
        if (!append) {
            generation++;
            currentQuery = query == null ? "" : query;
            nextOffset = 0;
            seen.clear();
            results.clear();
            resultsBox.removeAllViews();
            moreButton.setVisibility(View.GONE);
        }
        final int requestGeneration = generation;
        final String requestQuery = currentQuery;
        final int offset = nextOffset;
        loading = true;
        progress.setVisibility(View.VISIBLE);
        status.setText(requestQuery.isEmpty()
                ? "نستكشف أحدث النتائج من الفهرس العالمي…"
                : "نبحث عن النتائج المطابقة عبر خوادم PeerTube المختلفة…");

        networkPool.execute(() -> {
            Page page;
            String error = null;
            try {
                page = fetchGlobalPage(requestQuery, offset);
            } catch (Exception e) {
                page = new Page();
                error = e.getMessage();
            }
            final Page loaded = page;
            final String failure = error;
            mainHandler.post(() -> {
                if (requestGeneration != generation || isFinishing()) return;
                loading = false;
                progress.setVisibility(View.GONE);

                if (failure != null && results.isEmpty()) {
                    status.setText("تعذّر الوصول إلى الفهرس العالمي حالياً. تأكد من اتصال الإنترنت ثم اضغط «اكتشف الجديد».\n" + shortError(failure));
                    moreButton.setVisibility(View.GONE);
                    return;
                }

                List<Video> added = new ArrayList<>();
                for (Video video : loaded.videos) {
                    String key = video.host + "|" + video.uuid;
                    if (seen.add(key)) {
                        results.add(video);
                        added.add(video);
                    }
                }
                renderResults(added);
                nextOffset = offset + loaded.rawCount;
                if (results.isEmpty()) {
                    status.setText("لم يرجع الفهرس نتائج عامة مصنفة صراحةً EXPLICIT_SEX في هذه الصفحة. جرّب كلمة بحث أخرى أو أعد المحاولة لاحقاً.");
                } else {
                    Set<String> origins = new HashSet<>();
                    for (Video video : results) origins.add(video.host);
                    status.setText("تم العثور على " + formatNumber(results.size()) + " فيديو من " + formatNumber(origins.size())
                            + " خادماً مختلفاً. اضغط على أي فيديو لفتحه داخل التطبيق.");
                }
                moreButton.setVisibility(loaded.hasMore ? View.VISIBLE : View.GONE);
            });
        });
    }

    private Page fetchGlobalPage(String query, int offset) throws Exception {
        Uri.Builder builder = Uri.parse(INDEX_ORIGIN + "/api/v1/search/videos").buildUpon()
                .appendQueryParameter("start", String.valueOf(offset))
                .appendQueryParameter("count", String.valueOf(PAGE_SIZE))
                .appendQueryParameter("sort", query == null || query.isEmpty() ? "-publishedAt" : "-trending")
                .appendQueryParameter("nsfw", "true")
                .appendQueryParameter("nsfwFlagsIncluded", "2");
        if (query != null && !query.trim().isEmpty()) {
            builder.appendQueryParameter("search", query.trim());
        }

        JSONObject response = getJson(builder.build().toString(), INDEX_ORIGIN);
        JSONArray data = response.optJSONArray("data");
        if (data == null) throw new IllegalStateException("فهرس البحث لم يرجع قائمة فيديوهات مفهومة");
        Page page = new Page();
        page.rawCount = data.length();
        page.hasMore = data.length() >= PAGE_SIZE;
        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.optJSONObject(i);
            Video video = parseIndexedVideo(item);
            if (video != null) page.videos.add(video);
        }
        return page;
    }

    static Video parseIndexedVideo(JSONObject item) {
        if (item == null || !isExplicitAdult(item)) return null;

        JSONObject privacy = item.optJSONObject("privacy");
        if (privacy == null || privacy.optInt("id", -1) != 1) return null;
        JSONObject state = item.optJSONObject("state");
        if (state == null || state.optInt("id", -1) != 1) return null;

        String uuid = item.optString("uuid", "").trim();
        String name = item.optString("name", "").trim();
        String canonicalUrl = item.optString("url", "").trim();
        if (uuid.isEmpty() || name.isEmpty() || canonicalUrl.isEmpty()) return null;

        try {
            URL watch = new URL(canonicalUrl);
            if (!"https".equalsIgnoreCase(watch.getProtocol())) return null;
            if (watch.getUserInfo() != null || watch.getRef() != null) return null;
            String path = watch.getPath();
            if (path == null || !path.contains("/videos/watch/")) return null;
            String hostname = watch.getHost();
            if (hostname == null || hostname.isEmpty() || hostname.equalsIgnoreCase("localhost")
                    || hostname.endsWith(".local") || hostname.endsWith(".internal")) return null;
            String host = "https://" + hostname.toLowerCase(Locale.US)
                    + (watch.getPort() > 0 && watch.getPort() != 443 ? ":" + watch.getPort() : "");

            Video video = new Video();
            video.host = host;
            video.uuid = uuid;
            video.title = name.length() > 180 ? name.substring(0, 180) : name;
            video.description = item.optString("truncatedDescription", "");
            video.watchUrl = canonicalUrl;
            video.embedUrl = safeAssetUrl(host, item.optString("embedPath", ""), true);
            video.thumbnail = safeAssetUrl(host, item.optString("thumbnailPath", ""), false);
            JSONArray thumbs = item.optJSONArray("thumbnails");
            if (thumbs != null && thumbs.length() > 0) {
                JSONObject thumb = thumbs.optJSONObject(0);
                if (thumb != null) {
                    String thumbUrl = safeAssetUrl(host, thumb.optString("fileUrl", ""), false);
                    if (!thumbUrl.isEmpty()) video.thumbnail = thumbUrl;
                }
            }
            JSONObject account = item.optJSONObject("account");
            JSONObject channel = item.optJSONObject("channel");
            video.creator = account == null ? "" : account.optString("displayName", account.optString("name", ""));
            video.channel = channel == null ? "" : channel.optString("displayName", channel.optString("name", ""));
            video.views = item.optLong("views", 0);
            video.duration = item.optLong("duration", 0);
            video.nsfw = true;
            video.publishedAt = item.optString("publishedAt", "");
            JSONArray tags = item.optJSONArray("tags");
            if (tags != null) {
                for (int i = 0; i < tags.length() && i < 5; i++) {
                    String tag = tags.optString(i, "").trim();
                    if (!tag.isEmpty()) video.tags.add(tag);
                }
            }
            return video;
        } catch (Exception ignored) {
            return null;
        }
    }

    static boolean isExplicitAdult(JSONObject item) {
        if (item == null || !item.optBoolean("nsfw", false)) return false;
        return (item.optInt("nsfwFlags", 0) & 2) != 0;
    }

    static String safeAssetUrl(String origin, String value, boolean sameOriginOnly) {
        if (value == null || value.trim().isEmpty()) return "";
        String raw = value.trim();
        try {
            URL resolved = raw.startsWith("https://") ? new URL(raw)
                    : raw.startsWith("/") ? new URL(origin + raw) : new URL(origin + "/" + raw);
            if (!"https".equalsIgnoreCase(resolved.getProtocol())) return "";
            if (sameOriginOnly) {
                URL expected = new URL(origin);
                if (!expected.getHost().equalsIgnoreCase(resolved.getHost())) return "";
            }
            return resolved.toString();
        } catch (Exception ignored) {
            return "";
        }
    }

    private JSONObject getJson(String address, String expectedOrigin) throws Exception {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(address);
            URL expected = new URL(expectedOrigin);
            if (!"https".equalsIgnoreCase(url.getProtocol())
                    || !expected.getHost().equalsIgnoreCase(url.getHost())) {
                throw new SecurityException("رفض عنوان خارج نطاق المصدر المحدد");
            }
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(18000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "IbrahimVideoHub/2.0 Android");
            int code = connection.getResponseCode();
            if (code >= 300 && code < 400) throw new IllegalStateException("المصدر أعاد تحويلًا غير متوقع");
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
            try (InputStream in = connection.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int n;
                int total = 0;
                while ((n = in.read(buffer)) != -1) {
                    total += n;
                    if (total > 4_000_000) throw new IllegalStateException("استجابة أكبر من الحد المسموح");
                    out.write(buffer, 0, n);
                }
                return new JSONObject(out.toString("UTF-8"));
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private void renderResults(List<Video> videos) {
        for (Video video : videos) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(9), dp(9), dp(9), dp(9));
            card.setBackgroundColor(Color.rgb(27, 31, 40));
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
            cardLp.bottomMargin = dp(8);
            resultsBox.addView(card, cardLp);

            ImageView image = new ImageView(this);
            image.setBackgroundColor(Color.rgb(44, 50, 63));
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(image, new LinearLayout.LayoutParams(dp(118), dp(78)));
            loadThumbnail(video.thumbnail, image);

            LinearLayout details = new LinearLayout(this);
            details.setOrientation(LinearLayout.VERTICAL);
            details.setPadding(dp(10), 0, 0, 0);
            card.addView(details, new LinearLayout.LayoutParams(0, -2, 1));

            details.addView(text(video.title, 14, true, Color.WHITE));
            String creator = video.creator.isEmpty() ? video.host.replace("https://", "") : video.creator;
            if (!video.channel.isEmpty()) creator += " · " + video.channel;
            details.addView(text(creator, 11, false, 0xFFB0B9C5));
            details.addView(text(formatNumber(video.views) + " مشاهدة · " + formatDuration(video.duration), 11, false, 0xFF8793A2));
            details.addView(text(video.host.replace("https://", ""), 10, false, 0xFF6C9BCB));

            card.setOnClickListener(v -> openVideo(video));
        }
    }

    private void loadThumbnail(String address, ImageView target) {
        if (address == null || !address.startsWith("https://")) return;
        networkPool.execute(() -> {
            HttpURLConnection connection = null;
            try {
                URL url = new URL(address);
                if (!"https".equalsIgnoreCase(url.getProtocol())) return;
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(7000);
                connection.setReadTimeout(9000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent", "IbrahimVideoHub/2.0");
                int code = connection.getResponseCode();
                if (code < 200 || code >= 300) return;
                try (InputStream in = connection.getInputStream()) {
                    Bitmap bitmap = BitmapFactory.decodeStream(in);
                    if (bitmap != null) mainHandler.post(() -> {
                        if (!isFinishing()) target.setImageBitmap(bitmap);
                    });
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
        view.setText(value == null ? "" : value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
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
        edit.setImeOptions(3);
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
        return NumberFormat.getIntegerInstance(Locale.getDefault()).format(Math.max(0, value));
    }

    private String formatDuration(long seconds) {
        if (seconds <= 0) return "مدة غير معروفة";
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        if (hours > 0) return hours + " س " + minutes + " د";
        return minutes + " دقيقة";
    }

    private String shortError(String message) {
        if (message == null || message.isEmpty()) return "خطأ اتصال";
        return message.length() > 100 ? message.substring(0, 100) : message;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && searchInput != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        } catch (Exception ignored) {}
    }

    @Override
    protected void onDestroy() {
        generation++;
        networkPool.shutdownNow();
        super.onDestroy();
    }

    static class Page {
        final List<Video> videos = new ArrayList<>();
        int rawCount = 0;
        boolean hasMore = false;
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
        String publishedAt = "";
        long views = 0;
        long duration = 0;
        boolean nsfw = false;
        final List<String> tags = new ArrayList<>();
    }
}
