package com.ibrahim.videohub;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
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
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PlayerActivity extends Activity {
    private static final String PREFS = "ibrahim_video_hub";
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
        host = getIntent().getStringExtra("host");
        uuid = getIntent().getStringExtra("uuid");
        title = getIntent().getStringExtra("title");
        watchUrl = getIntent().getStringExtra("watch_url");
        embedUrl = getIntent().getStringExtra("embed_url");
        if (host == null || uuid == null || !host.startsWith("https://")) {
            finish();
            return;
        }
        buildUi();
        loadPlayerAndRelated();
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

        playbackStatus = text("جارٍ فحص طرق التشغيل المتاحة من المصدر…", 12, false, 0xFFABB5C2);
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

        Button original = button("فتح صفحة المصدر داخل التطبيق");
        original.setOnClickListener(v -> showOriginalPage());
        LinearLayout.LayoutParams originalLp = new LinearLayout.LayoutParams(-1, dp(44));
        originalLp.topMargin = dp(10);
        root.addView(original, originalLp);

        TextView relatedTitle = text("فيديوهات مشابهة من مصادر أخرى", 16, true, 0xFFF0F2F5);
        relatedTitle.setPadding(0, dp(20), 0, dp(8));
        root.addView(relatedTitle);
        relatedBox = new LinearLayout(this);
        relatedBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(relatedBox);
    }

    private void loadPlayerAndRelated() {
        playbackStatus.setText("جارٍ جلب ملف التشغيل والتوصيات من المصدر…");
        executor.execute(() -> {
            JSONObject details = null;
            try {
                details = getJson(host + "/api/v1/videos/" + Uri.encode(uuid));
            } catch (Exception ignored) {}

            String stream = null;
            List<MainActivity.Video> related = new ArrayList<>();
            String term = "";
            if (details != null) {
                stream = chooseStream(details);
                JSONArray tags = details.optJSONArray("tags");
                if (tags != null && tags.length() > 0) term = tags.optString(0, "");
            }
            if (term.isEmpty()) term = firstUsefulWords(title);

            try {
                JSONObject recommendations = getJson(host + "/api/v1/recommendations/videos"
                        + "?videoId=" + Uri.encode(uuid) + "&count=15&nsfw=true&nsfwFlagsIncluded=2");
                addNsfwVideos(related, recommendations, host, uuid);
            } catch (Exception ignored) {}

            if (!term.isEmpty()) {
                for (String source : loadSources()) {
                    if (source.equals(host) || related.size() >= 30) continue;
                    try {
                        String address = Uri.parse(source + "/api/v1/search/videos").buildUpon()
                                .appendQueryParameter("search", term)
                                .appendQueryParameter("count", "12")
                                .appendQueryParameter("sort", "trending")
                                .appendQueryParameter("nsfw", "true")
                                .appendQueryParameter("nsfwFlagsIncluded", "2")
                                .build().toString();
                        JSONObject response = getJson(address);
                        addNsfwVideos(related, response, source, uuid);
                    } catch (Exception ignored) {}
                }
            }

            final String selectedStream = stream;
            final List<MainActivity.Video> finalRelated = related;
            handler.post(() -> {
                if (isFinishing()) return;
                if (selectedStream != null) {
                    startNativePlayback(selectedStream);
                } else {
                    playbackStatus.setText("المصدر لم يعرض رابط تشغيل مباشر. سنستخدم مشغل الموقع الأصلي داخل التطبيق.");
                    showOriginalPage();
                }
                renderRelated(finalRelated);
            });
        });
    }

    private String chooseStream(JSONObject video) {
        JSONArray playlists = video.optJSONArray("streamingPlaylists");
        if (playlists != null) {
            for (int i = 0; i < playlists.length(); i++) {
                JSONObject playlist = playlists.optJSONObject(i);
                if (playlist == null) continue;
                String url = playlist.optString("playlistUrl", "");
                if (url.startsWith("https://")) return url;
            }
        }
        JSONArray files = video.optJSONArray("files");
        if (files != null && files.length() > 0) {
            String best = "";
            int bestHeight = -1;
            for (int i = 0; i < files.length(); i++) {
                JSONObject file = files.optJSONObject(i);
                if (file == null) continue;
                String url = file.optString("fileUrl", "");
                JSONObject resolution = file.optJSONObject("resolution");
                int height = resolution == null ? 0 : resolution.optInt("id", 0);
                if (url.startsWith("https://") && height >= bestHeight) {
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
            String lower = address.toLowerCase();
            MediaItem.Builder item = new MediaItem.Builder().setUri(address);
            if (lower.contains(".m3u8")) item.setMimeType(MimeTypes.APPLICATION_M3U8);
            else if (lower.contains(".mpd")) item.setMimeType(MimeTypes.APPLICATION_MPD);
            player.addListener(new Player.Listener() {
                @Override
                public void onPlayerError(PlaybackException error) {
                    playbackStatus.setText("تعذّر التشغيل المباشر؛ سنحوّل إلى مشغل الموقع.");
                    showOriginalPage();
                }
            });
            player.setMediaItem(item.build());
            player.prepare();
            player.play();
            playbackStatus.setText("التشغيل عبر مشغل التطبيق · Media3");
        } catch (Exception e) {
            playbackStatus.setText("تعذّر إعداد المشغل؛ تم التحويل إلى صفحة المصدر.");
            showOriginalPage();
        }
    }

    private void showOriginalPage() {
        if (browserVisible) return;
        browserVisible = true;
        if (player != null) player.pause();
        playerView.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
        String address = (embedUrl == null || !embedUrl.startsWith("https://")) ? watchUrl : embedUrl;
        if (address == null || !address.startsWith("https://")) address = host + "/videos/watch/" + Uri.encode(uuid);
        webView.loadUrl(address);
        playbackStatus.setText("مشغل المصدر الأصلي داخل التطبيق. بعض المواقع قد تتطلب تسجيل دخول أو ترفض التضمين.");
    }

    private void renderRelated(List<MainActivity.Video> videos) {
        relatedBox.removeAllViews();
        Set<String> seen = new HashSet<>();
        int shown = 0;
        for (MainActivity.Video video : videos) {
            if (video == null || !video.nsfw) continue;
            String key = video.host + "|" + video.uuid;
            if (!seen.add(key)) continue;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setBackgroundColor(Color.rgb(27, 31, 40));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(7);
            relatedBox.addView(row, lp);
            row.addView(text(video.title, 14, true, Color.WHITE));
            String source = video.creator.isEmpty() ? video.host : video.creator + " · " + video.host;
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
            relatedBox.addView(text("لم يرجع المصدر اقتراحات إضافية. جرّب إضافة خوادم أخرى من الشاشة الرئيسية.", 12, false, 0xFF9EA9B7));
        }
    }

    private boolean isExplicitAdult(JSONObject item) {
        if (!item.optBoolean("nsfw", false)) return false;
        // PeerTube flag 2 denotes EXPLICIT_SEX, not generic NSFW or violence.
        return (item.optInt("nsfwFlags", 0) & 2) != 0;
    }

    private void addNsfwVideos(List<MainActivity.Video> out, JSONObject response, String source, String excludeUuid) {
        JSONArray data = response.optJSONArray("data");
        if (data == null) return;
        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.optJSONObject(i);
            if (item == null || !isExplicitAdult(item)) continue;
            String id = item.optString("uuid", "");
            String name = item.optString("name", "");
            if (id.isEmpty() || id.equals(excludeUuid) || name.isEmpty()) continue;

            MainActivity.Video v = new MainActivity.Video();
            v.host = source;
            v.uuid = id;
            v.title = name;
            v.nsfw = true;
            v.watchUrl = source + "/videos/watch/" + Uri.encode(id);
            String embed = item.optString("embedPath", "");
            v.embedUrl = embed.startsWith("https://") ? embed : (embed.startsWith("/") ? source + embed : source + "/videos/embed/" + Uri.encode(id));
            JSONObject account = item.optJSONObject("account");
            v.creator = account == null ? "" : account.optString("displayName", account.optString("name", ""));
            v.views = item.optLong("views", 0);
            v.duration = item.optLong("duration", 0);
            out.add(v);
        }
    }

    private List<String> loadSources() {
        List<String> out = new ArrayList<>();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        try {
            JSONArray array = new JSONArray(prefs.getString("peertube_sources", "[]"));
            for (int i = 0; i < array.length(); i++) {
                String source = array.optString(i, "");
                if (source.startsWith("https://")) out.add(source);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private String firstUsefulWords(String value) {
        if (value == null) return "";
        String[] parts = value.toLowerCase().split("[^\\p{L}\\p{N}]+");
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part.length() < 3) continue;
            if (out.length() > 0) out.append(' ');
            out.append(part);
            if (out.length() > 55) break;
        }
        return out.toString();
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
