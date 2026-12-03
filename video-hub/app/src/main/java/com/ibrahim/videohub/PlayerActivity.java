package com.ibrahim.videohub;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PlayerActivity extends Activity {
    private static final String INDEX_ORIGIN = MainActivity.INDEX_ORIGIN;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(4);

    private String host;
    private String uuid;
    private String title;
    private String watchUrl;
    private String embedUrl;
    private ExoPlayer player;
    private PlayerView playerView;
    private WebView webView;
    private TextView playbackStatus;
    private LinearLayout relatedBox;
    private boolean browserVisible = false;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        host = normalizeOrigin(getIntent().getStringExtra("host"));
        uuid = getIntent().getStringExtra("uuid");
        title = getIntent().getStringExtra("title");
        watchUrl = getIntent().getStringExtra("watch_url");
        embedUrl = getIntent().getStringExtra("embed_url");
        if (host == null || uuid == null || uuid.isEmpty() || !isSafeWatchUrl(watchUrl, host)) {
            finish();
            return;
        }
        buildUi();
        loadPlayerAndRelated();
    }

    private String normalizeOrigin(String value) {
        try {
            if (value == null) return null;
            URL url = new URL(value);
            if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getUserInfo() != null
                    || url.getQuery() != null || url.getRef() != null) return null;
            if (url.getPath() != null && !url.getPath().isEmpty() && !"/".equals(url.getPath())) return null;
            String h = url.getHost();
            if (h == null || h.isEmpty() || h.equalsIgnoreCase("localhost")
                    || h.endsWith(".local") || h.endsWith(".internal")) return null;
            return "https://" + h.toLowerCase(Locale.US) + (url.getPort() > 0 && url.getPort() != 443 ? ":" + url.getPort() : "");
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isSafeWatchUrl(String address, String origin) {
        try {
            URL url = new URL(address);
            URL base = new URL(origin);
            return "https".equalsIgnoreCase(url.getProtocol())
                    && base.getHost().equalsIgnoreCase(url.getHost())
                    && url.getPath() != null && url.getPath().contains("/videos/watch/")
                    && url.getUserInfo() == null;
        } catch (Exception e) {
            return false;
        }
    }

    private void buildUi() {
        getWindow().setStatusBarColor(Color.rgb(14, 16, 22));
        getWindow().setNavigationBarColor(Color.rgb(14, 16, 22));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(12), dp(14), dp(22));
        root.setBackgroundColor(Color.rgb(14, 16, 22));
        scroll.addView(root);
        setContentView(scroll);

        Button back = button("رجوع");
        back.setOnClickListener(v -> finish());
        root.addView(back, new LinearLayout.LayoutParams(dp(88), dp(42)));

        TextView heading = text(title == null ? "تشغيل الفيديو" : title, 17, true, Color.WHITE);
        heading.setPadding(0, dp(12), 0, dp(8));
        root.addView(heading);

        playbackStatus = text("جارٍ فحص رابط الفيديو الأصلي…", 12, false, 0xFFABB5C2);
        root.addView(playbackStatus);

        playerView = new PlayerView(this);
        playerView.setUseController(true);
        playerView.setBackgroundColor(Color.BLACK);
        LinearLayout.LayoutParams playerLp = new LinearLayout.LayoutParams(-1, dp(220));
        playerLp.topMargin = dp(10);
        root.addView(playerView, playerLp);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.BLACK);
        webView.setVisibility(View.GONE);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setSupportMultipleWindows(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String address) {
                return !address.startsWith("https://");
            }
        });
        LinearLayout.LayoutParams webLp = new LinearLayout.LayoutParams(-1, dp(390));
        webLp.topMargin = dp(8);
        root.addView(webView, webLp);

        Button original = button("فتح مشغل المصدر داخل التطبيق");
        original.setOnClickListener(v -> showOriginalPage());
        LinearLayout.LayoutParams originalLp = new LinearLayout.LayoutParams(-1, dp(44));
        originalLp.topMargin = dp(10);
        root.addView(original, originalLp);

        TextView relatedTitle = text("اقتراحات مشابهة من خوادم أخرى", 16, true, 0xFFF0F2F5);
        relatedTitle.setPadding(0, dp(20), 0, dp(8));
        root.addView(relatedTitle);
        relatedBox = new LinearLayout(this);
        relatedBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(relatedBox);
    }

    private void loadPlayerAndRelated() {
        playbackStatus.setText("جارٍ جلب بيانات الفيديو من خادمه الأصلي والبحث عالمياً عن المشابه…");
        executor.execute(() -> {
            JSONObject details = null;
            String detailError = null;
            try {
                details = getJson(host + "/api/v1/videos/" + Uri.encode(uuid), host);
                if (!isPublicExplicit(details)) {
                    details = null;
                    detailError = "الخادم لم يؤكد أن الفيديو عام ومصنّف للمحتوى الجنسي للبالغين.";
                }
            } catch (Exception e) {
                detailError = e.getMessage();
            }

            String stream = details == null ? null : chooseStream(details);
            String selectedEmbed = embedUrl;
            if (details != null) {
                String candidate = MainActivity.safeAssetUrl(host, details.optString("embedPath", ""), true);
                if (!candidate.isEmpty()) selectedEmbed = candidate;
            }

            List<MainActivity.Video> related = new ArrayList<>();
            Set<String> relatedKeys = new HashSet<>();
            List<String> terms = new ArrayList<>();
            if (details != null) {
                JSONArray tags = details.optJSONArray("tags");
                if (tags != null) {
                    for (int i = 0; i < tags.length() && terms.size() < 3; i++) {
                        String tag = tags.optString(i, "").trim();
                        if (tag.length() >= 2 && !terms.contains(tag)) terms.add(tag);
                    }
                }
            }
            if (terms.isEmpty()) {
                String titleTerm = firstUsefulWords(title);
                if (!titleTerm.isEmpty()) terms.add(titleTerm);
            }

            for (String term : terms) {
                if (related.size() >= 30) break;
                try {
                    JSONObject response = searchGlobal(term);
                    JSONArray data = response.optJSONArray("data");
                    if (data == null) continue;
                    for (int i = 0; i < data.length(); i++) {
                        MainActivity.Video candidate = MainActivity.parseIndexedVideo(data.optJSONObject(i));
                        if (candidate == null) continue;
                        String key = candidate.host + "|" + candidate.uuid;
                        if (key.equals(host + "|" + uuid) || !relatedKeys.add(key)) continue;
                        related.add(candidate);
                        if (related.size() >= 30) break;
                    }
                } catch (Exception ignored) {}
            }

            final String selectedStream = stream;
            final String selectedEmbedFinal = selectedEmbed;
            final List<MainActivity.Video> finalRelated = related;
            final String finalError = detailError;
            handler.post(() -> {
                if (isFinishing()) return;
                embedUrl = selectedEmbedFinal;
                if (selectedStream != null) {
                    startNativePlayback(selectedStream);
                } else {
                    playbackStatus.setText(finalError == null
                            ? "لا يوجد ملف تشغيل مباشر معلن. سنفتح مشغل الخادم الأصلي داخل التطبيق."
                            : "تعذّر قراءة ملف التشغيل من المصدر. سنحاول فتح صفحة المصدر داخل التطبيق.");
                    showOriginalPage();
                }
                renderRelated(finalRelated);
            });
        });
    }

    private JSONObject searchGlobal(String term) throws Exception {
        Uri.Builder builder = Uri.parse(INDEX_ORIGIN + "/api/v1/search/videos").buildUpon()
                .appendQueryParameter("search", term)
                .appendQueryParameter("start", "0")
                .appendQueryParameter("count", "20")
                .appendQueryParameter("sort", "-trending")
                .appendQueryParameter("nsfw", "true")
                .appendQueryParameter("nsfwFlagsIncluded", "2");
        return getJson(builder.build().toString(), INDEX_ORIGIN);
    }

    private boolean isPublicExplicit(JSONObject video) {
        if (video == null || !MainActivity.isExplicitAdult(video)) return false;
        JSONObject privacy = video.optJSONObject("privacy");
        JSONObject state = video.optJSONObject("state");
        return privacy != null && privacy.optInt("id", -1) == 1
                && state != null && state.optInt("id", -1) == 1;
    }

    private String chooseStream(JSONObject video) {
        JSONArray playlists = video.optJSONArray("streamingPlaylists");
        if (playlists != null) {
            for (int i = 0; i < playlists.length(); i++) {
                JSONObject playlist = playlists.optJSONObject(i);
                if (playlist == null) continue;
                String url = MainActivity.safeAssetUrl(host, playlist.optString("playlistUrl", ""), false);
                if (!url.isEmpty()) return url;
            }
        }
        JSONArray files = video.optJSONArray("files");
        if (files != null && files.length() > 0) {
            String best = "";
            int bestHeight = -1;
            for (int i = 0; i < files.length(); i++) {
                JSONObject file = files.optJSONObject(i);
                if (file == null) continue;
                String url = MainActivity.safeAssetUrl(host, file.optString("fileUrl", ""), false);
                JSONObject resolution = file.optJSONObject("resolution");
                int height = resolution == null ? 0 : resolution.optInt("id", 0);
                if (!url.isEmpty() && height >= bestHeight) {
                    best = url;
                    bestHeight = height;
                }
            }
            if (!best.isEmpty()) return best;
        }
        return null;
    }

    private void startNativePlayback(String address) {
        try {
            if (player != null) {
                player.release();
                player = null;
            }
            player = new ExoPlayer.Builder(this).build();
            playerView.setPlayer(player);
            String lower = address.toLowerCase(Locale.US);
            MediaItem.Builder item = new MediaItem.Builder().setUri(address);
            if (lower.contains(".m3u8")) item.setMimeType(MimeTypes.APPLICATION_M3U8);
            else if (lower.contains(".mpd")) item.setMimeType(MimeTypes.APPLICATION_MPD);
            player.addListener(new Player.Listener() {
                @Override
                public void onPlayerError(PlaybackException error) {
                    playbackStatus.setText("تعذّر التشغيل المباشر؛ سنحوّل إلى مشغل الخادم.");
                    showOriginalPage();
                }
            });
            player.setMediaItem(item.build());
            player.prepare();
            player.play();
            playbackStatus.setText("التشغيل عبر مشغل التطبيق · Media3 · " + host.replace("https://", ""));
        } catch (Exception e) {
            playbackStatus.setText("تعذّر إعداد المشغل؛ سنحوّل إلى مشغل الخادم.");
            showOriginalPage();
        }
    }

    private void showOriginalPage() {
        if (browserVisible) return;
        browserVisible = true;
        if (player != null) player.pause();
        playerView.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
        String address = (embedUrl != null && isSafeHttps(embedUrl)) ? embedUrl : watchUrl;
        if (!isSafeHttps(address)) {
            playbackStatus.setText("رابط تشغيل المصدر غير صالح أو غير آمن.");
            return;
        }
        webView.loadUrl(address);
        playbackStatus.setText("مشغل الخادم الأصلي داخل التطبيق. قد يفرض الخادم شروطه الخاصة بالتضمين.");
    }

    private boolean isSafeHttps(String address) {
        try {
            return address != null && "https".equalsIgnoreCase(new URL(address).getProtocol());
        } catch (Exception e) {
            return false;
        }
    }

    private void renderRelated(List<MainActivity.Video> videos) {
        relatedBox.removeAllViews();
        int shown = 0;
        for (MainActivity.Video video : videos) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setBackgroundColor(Color.rgb(27, 31, 40));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(7);
            relatedBox.addView(row, lp);
            row.addView(text(video.title, 14, true, Color.WHITE));
            String source = video.creator.isEmpty() ? video.host.replace("https://", "") : video.creator + " · " + video.host.replace("https://", "");
            row.addView(text(source, 11, false, 0xFF9EA9B7));
            row.setOnClickListener(v -> {
                Intent intent = new Intent(this, PlayerActivity.class);
                intent.putExtra("host", video.host);
                intent.putExtra("uuid", video.uuid);
                intent.putExtra("title", video.title);
                intent.putExtra("watch_url", video.watchUrl);
                intent.putExtra("embed_url", video.embedUrl);
                startActivity(intent);
            });
            shown++;
            if (shown >= 25) break;
        }
        if (shown == 0) {
            relatedBox.addView(text("لا توجد اقتراحات إضافية مرتبطة بالوسوم المتاحة لهذا الفيديو حالياً.", 12, false, 0xFF9EA9B7));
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
            if (code >= 300 && code < 400) throw new IllegalStateException("المصدر أعاد تحويلاً غير متوقع");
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

    private String firstUsefulWords(String value) {
        if (value == null) return "";
        String[] parts = value.toLowerCase(Locale.US).split("[^\\p{L}\\p{N}]+");
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part.length() < 3) continue;
            if (out.length() > 0) out.append(' ');
            out.append(part);
            if (out.length() > 70) break;
        }
        return out.toString();
    }

    private TextView text(String value, int size, boolean bold, int color) {
        TextView view = new TextView(this);
        view.setText(value == null ? "" : value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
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

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null) player.pause();
        if (webView != null) webView.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
    }

    @Override
    protected void onDestroy() {
        if (player != null) {
            player.release();
            player = null;
        }
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        executor.shutdownNow();
        super.onDestroy();
    }
}
