package com.ibrahim.vkvideo;

import android.app.AlertDialog;
import android.content.Context;
import android.content.ClipboardManager;
import android.content.ClipData;
import android.content.SharedPreferences;
import android.content.Intent;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.WebViewClient;
import android.webkit.WebView;
import android.webkit.WebSettings;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

public final class IbrahimPanel {
    private static final String PREFS = "ibrahim_vk_panel";
    private static final Map<View, Object> PLAYERS =
            Collections.synchronizedMap(new WeakHashMap<View, Object>());
    private static final Map<View, View> BUTTONS =
            Collections.synchronizedMap(new WeakHashMap<View, View>());
    private static final Map<Object, Long> STABLE_SINCE =
            Collections.synchronizedMap(new WeakHashMap<Object, Long>());
    private static volatile Context appContext;

    private IbrahimPanel() {}

    public static void attach(final View container, final Object player) {
        if (!(container instanceof FrameLayout)) return;
        PLAYERS.put(container, player);
        final Context context = container.getContext();
        appContext = context.getApplicationContext();
        View existing = BUTTONS.get(container);
        if (existing != null && existing.getParent() == container) return;

        TextView button = new TextView(context);
        button.setTextColor(Color.WHITE);
        button.setTextSize(10.5f);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        button.setMaxLines(2);
        button.setLineSpacing(0f, 0.92f);
        button.setPadding(dp(context, 7), dp(context, 4), dp(context, 7), dp(context, 4));
        button.setBackground(roundRect(0xE61A2433, dp(context, 9)));
        button.setElevation(dp(context, 8));
        button.setTag("ibrahim_vk_panel_button");

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                dp(context, 116), dp(context, 44), Gravity.TOP | Gravity.RIGHT);
        lp.setMargins(0, dp(context, 10), dp(context, 10), 0);
        ((FrameLayout) container).addView(button, lp);
        BUTTONS.put(container, button);
        updateButtonText(button, player);
        button.postDelayed(new Runnable() {
            @Override public void run() {
                if (!button.isAttachedToWindow()) return;
                updateButtonText(button, PLAYERS.get(container));
                button.postDelayed(this, 1000L);
            }
        }, 1000L);

        button.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showPanel(container);
            }
        });
    }

    public static int getTargetMs(Context context) {
        return Math.max(500, Math.min(30000,
                prefs(context).getInt("target_ms", 3000)));
    }

    public static int getResumeMs(Context context) {
        return Math.max(250, Math.min(getTargetMs(context),
                prefs(context).getInt("resume_ms", 2000)));
    }

    public static int getStabilityMs(Context context) {
        return Math.max(0, Math.min(10000,
                prefs(context).getInt("stability_ms", 0)));
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static long getTargetBufferUs() {
        Context c = appContext;
        int ms = c == null ? 3000 : getTargetMs(c);
        return (long) Math.max(500, Math.min(30000, ms)) * 1000L;
    }

    public static long getResumeBufferUs() {
        Context c = appContext;
        int ms = c == null ? 2000 : getResumeMs(c);
        return (long) Math.max(250, Math.min(30000, ms)) * 1000L;
    }

    public static boolean shouldStartAfterBufferStable(Object loadControl, long bufferedDurationUs) {
        Context c = appContext;
        int resumeMs = c == null ? 2000 : getResumeMs(c);
        int stabilityMs = c == null ? 0 : getStabilityMs(c);
        long requiredUs = (long) resumeMs * 1000L;
        if (bufferedDurationUs < requiredUs) {
            STABLE_SINCE.remove(loadControl);
            return true;
        }
        if (stabilityMs <= 0) {
            STABLE_SINCE.remove(loadControl);
            return true;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        Long started = STABLE_SINCE.get(loadControl);
        if (started == null) {
            STABLE_SINCE.put(loadControl, now);
            return false;
        }
        if (started.longValue() < 0L) return true;
        if (now - started < stabilityMs) return false;
        STABLE_SINCE.put(loadControl, -1L);
        return true;
    }

    private static void showPanel(final View container) {
        final Context context = container.getContext();
        final Object player = PLAYERS.get(container);
        final LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 8));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView title = text(context, "إبراهيم", 17, true);
        root.addView(title);

        final TextView status = text(context, "البفر الأمامي: —", 12, false);
        status.setPadding(0, dp(context, 3), 0, dp(context, 7));
        root.addView(status);
        addDivider(context, root);

        TextView heading = text(context, "التحكم في البفر", 14, true);
        root.addView(heading);
        SharedPreferences p = prefs(context);
        final EditText target = number(context,
                String.valueOf(p.getInt("target_ms", 3000) / 1000f));
        final EditText resume = number(context,
                String.valueOf(p.getInt("resume_ms", 2000) / 1000f));

        LinearLayout fields = new LinearLayout(context);
        fields.setOrientation(LinearLayout.HORIZONTAL);
        fields.setGravity(Gravity.CENTER_VERTICAL);
        addCompactField(context, fields, "البفر الأمامي (ث)", target);
        addCompactField(context, fields, "بفر الاستئناف (ث)", resume);
        root.addView(fields);

        final LinearLayout advanced = new LinearLayout(context);
        advanced.setOrientation(LinearLayout.VERTICAL);
        final EditText stability = number(context,
                p.getInt("stability_ms", 0) == 0 ? "" :
                        String.valueOf(p.getInt("stability_ms", 0) / 1000f));
        addCompactField(context, advanced, "ثبات البفر (اختياري، ث)", stability);
        advanced.setVisibility(View.GONE);
        root.addView(advanced);

        TextView more = text(context, "إعداد اختياري ▾", 11, false);
        more.setPadding(0, dp(context, 7), 0, dp(context, 5));
        root.addView(more);
        more.setOnClickListener(v -> advanced.setVisibility(
                advanced.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));

        Button save = new Button(context);
        save.setText("حفظ");
        save.setAllCaps(false);
        save.setTextSize(13f);
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 42));
        saveLp.topMargin = dp(context, 5);
        root.addView(save, saveLp);
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    float t = Float.parseFloat(target.getText().toString().trim());
                    float r = Float.parseFloat(resume.getText().toString().trim());
                    String st = stability.getText().toString().trim();
                    float stable = st.isEmpty() ? 0f : Float.parseFloat(st);
                    int targetMs = Math.max(500, Math.min(30000, Math.round(t * 1000f)));
                    int resumeMs = Math.max(250, Math.min(targetMs, Math.round(r * 1000f)));
                    int stabilityMs = Math.max(0, Math.min(10000, Math.round(stable * 1000f)));
                    prefs(context).edit()
                            .putInt("target_ms", targetMs)
                            .putInt("resume_ms", resumeMs)
                            .putInt("stability_ms", stabilityMs)
                            .apply();
                    Toast.makeText(context, "تم حفظ إعدادات البفر", Toast.LENGTH_SHORT).show();
                    updateButtonText((TextView) BUTTONS.get(container), player);
                } catch (Exception ex) {
                    Toast.makeText(context, "راجع الأرقام المدخلة", Toast.LENGTH_SHORT).show();
                }
            }
        });

        TextView discoveryToggle = text(context, "البحث والتحميل ▾", 12, true);
        discoveryToggle.setPadding(0, dp(context, 8), 0, dp(context, 4));
        root.addView(discoveryToggle);
        final LinearLayout discovery = new LinearLayout(context);
        discovery.setOrientation(LinearLayout.VERTICAL);
        discovery.setVisibility(View.GONE);
        final EditText searchQuery = new EditText(context);
        searchQuery.setSingleLine(true);
        searchQuery.setTextSize(13f);
        searchQuery.setHint("اكتب اسم الفيديو أو موضوع البحث");
        discovery.addView(searchQuery);
        LinearLayout discoveryButtons = new LinearLayout(context);
        discoveryButtons.setOrientation(LinearLayout.HORIZONTAL);
        Button searchButton = new Button(context);
        searchButton.setText("بحث داخل VK");
        searchButton.setAllCaps(false);
        searchButton.setTextSize(11f);
        discoveryButtons.addView(searchButton, new LinearLayout.LayoutParams(0, dp(context, 40), 1f));
        Button similarButton = new Button(context);
        similarButton.setText("مشابه للفيديو");
        similarButton.setAllCaps(false);
        similarButton.setTextSize(11f);
        discoveryButtons.addView(similarButton, new LinearLayout.LayoutParams(0, dp(context, 40), 1f));
        discovery.addView(discoveryButtons);
        Button downloadButton = new Button(context);
        downloadButton.setText("فحص روابط التحميل");
        downloadButton.setAllCaps(false);
        downloadButton.setTextSize(11f);
        discovery.addView(downloadButton);
        root.addView(discovery);
        discoveryToggle.setOnClickListener(v -> {
            boolean open = discovery.getVisibility() != View.VISIBLE;
            discovery.setVisibility(open ? View.VISIBLE : View.GONE);
            discoveryToggle.setText(open ? "البحث والتحميل ▴" : "البحث والتحميل ▾");
        });
        searchButton.setOnClickListener(v -> showVkSearch(context,
                searchQuery.getText().toString(), "بحث فيديوهات VK"));
        similarButton.setOnClickListener(v -> {
            String videoTitle = extractVideoTitle(player);
            if (videoTitle.trim().isEmpty()) videoTitle = searchQuery.getText().toString();
            if (videoTitle.trim().isEmpty()) {
                Toast.makeText(context, "لا يوجد عنوان للفيديو الحالي", Toast.LENGTH_SHORT).show();
            } else {
                showVkSearch(context, videoTitle, "فيديوهات مشابهة");
            }
        });
        downloadButton.setOnClickListener(v -> showDownloadLinks(container, player));

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(false);
        scroll.addView(root);
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setView(scroll)
                .setNegativeButton("إغلاق", null)
                .create();
        dialog.show();
        readSnapshot(container, player, status, null);
        if (dialog.getWindow() != null) {
            int width = Math.min(context.getResources().getDisplayMetrics().widthPixels - dp(context, 28),
                    dp(context, 360));
            dialog.getWindow().setLayout(width, LinearLayout.LayoutParams.WRAP_CONTENT);
        }
    }

    private static void addCompactField(Context context, LinearLayout row,
                                        String label, EditText input) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 2));
        TextView caption = text(context, label, 11, false);
        column.addView(caption);
        input.setTextSize(14f);
        input.setSingleLine(true);
        input.setSelectAllOnFocus(true);
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 42));
        inputLp.topMargin = dp(context, 3);
        column.addView(input, inputLp);
        row.addView(column, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
    }

    private static void updateButtonText(TextView button, Object player) {
        if (button == null) return;
        String ahead = "—";
        try {
            long position = numberResult(callNoArgs(player, "getCurrentPosition"));
            long buffered = numberResult(callNoArgs(player, "m"));
            ahead = seconds(Math.max(0L, buffered - position));
        } catch (Throwable ignored) {}
        button.setText("إبراهيم\nبفر أمامي: " + ahead + " ث");
    }

    private static void showVkSearch(Context context, String rawQuery, String title) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (query.isEmpty()) {
            Toast.makeText(context, "اكتب كلمة للبحث أولًا", Toast.LENGTH_SHORT).show();
            return;
        }
        final WebView web = new WebView(context);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return false;
            }
        });
        android.webkit.CookieManager.getInstance().setAcceptCookie(true);
        web.loadUrl("https://vkvideo.ru/?q=" + Uri.encode(query));
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(title)
                .setView(web)
                .setNegativeButton("إغلاق", null)
                .create();
        dialog.setOnDismissListener(d -> web.destroy());
        dialog.show();
        if (dialog.getWindow() != null) {
            int height = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.84f);
            dialog.getWindow().setLayout(
                    LinearLayout.LayoutParams.MATCH_PARENT, height);
        }
    }

    private static void showDownloadLinks(final View container, final Object player) {
        if (player == null) {
            Toast.makeText(container.getContext(), "لا يوجد فيديو نشط", Toast.LENGTH_SHORT).show();
            return;
        }
        postToPlayer(player, new Runnable() {
            @Override public void run() {
                final Map<String, String> links = new LinkedHashMap<String, String>();
                String message = "";
                try {
                    Object playlist = callNoArgs(player, "U");
                    Object video = findVideoFile(playlist, 7,
                            new IdentityHashMap<Object, Boolean>(), new int[] {0});
                    if (video == null) {
                        message = "VK لم يمرر بيانات ملف الفيديو إلى المشغّل الحالي؛ لم أختلق روابط من مسارات الترميز.";
                    } else {
                        Object permission = callNoArgs(video, "Q3");
                        String allowed = permission == null ? "" :
                                permission.toString().toUpperCase(Locale.ROOT);
                        if (!allowed.contains("FILE")) {
                            message = "بيانات VK لا تسمح برابط ملف مباشر لهذا الفيديو.";
                        } else {
                            collectUrlStorage(video, "e", links);
                            collectUrlStorage(video, "f", links);
                            if (links.isEmpty()) {
                                message = "الفيديو يسمح بالتنزيل، لكن روابط الملفات غير موجودة في بيانات التشغيل الحالية.";
                            }
                        }
                    }
                } catch (Throwable error) {
                    message = "تعذر قراءة روابط التنزيل: " + error.getClass().getSimpleName();
                }
                final String result = message;
                container.post(new Runnable() {
                    @Override public void run() {
                        if (links.isEmpty()) {
                            new AlertDialog.Builder(container.getContext())
                                    .setTitle("روابط التحميل")
                                    .setMessage(result)
                                    .setPositiveButton("حسنًا", null)
                                    .show();
                        } else {
                            showDownloadLinksDialog(container.getContext(), links);
                        }
                    }
                });
            }
        });
    }

    private static Object findVideoFile(Object value, int depth,
                                        IdentityHashMap<Object, Boolean> seen, int[] visited) {
        if (value == null || depth < 0 || visited[0]++ > 500 || seen.containsKey(value)) return null;
        seen.put(value, Boolean.TRUE);
        if ("com.vk.dto.common.VideoFileOld".equals(value.getClass().getName())) return value;
        if (value instanceof Iterable) {
            for (Object item : (Iterable<?>) value) {
                Object found = findVideoFile(item, depth - 1, seen, visited);
                if (found != null) return found;
            }
            return null;
        }
        if (value instanceof Map) {
            for (Object item : ((Map<?, ?>) value).values()) {
                Object found = findVideoFile(item, depth - 1, seen, visited);
                if (found != null) return found;
            }
            return null;
        }
        Class<?> type = value.getClass();
        String name = type.getName();
        if (name.startsWith("java.") || name.startsWith("android.") ||
                name.startsWith("kotlin.") || type.isPrimitive()) return null;
        for (Field field : type.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers()) ||
                    field.getType().isPrimitive() || field.getType() == String.class) continue;
            try {
                field.setAccessible(true);
                Object nested = field.get(value);
                Object found = findVideoFile(nested, depth - 1, seen, visited);
                if (found != null) return found;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static void collectUrlStorage(Object video, String fieldName,
                                          Map<String, String> output) {
        try {
            Field storageField = findField(video.getClass(), fieldName);
            if (storageField == null) return;
            storageField.setAccessible(true);
            Object storage = storageField.get(video);
            if (storage == null) return;
            Field mapField = findField(storage.getClass(), "a");
            if (mapField == null) return;
            mapField.setAccessible(true);
            Object value = mapField.get(storage);
            if (!(value instanceof Map)) return;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                String key = safeString(entry.getKey(), 80);
                String raw = deepStrings(entry.getValue(), 3);
                if (entry.getValue() instanceof CharSequence) raw += " " + entry.getValue();
                Matcher matcher = Pattern.compile("https?://[^\\s\\\"<>]+").matcher(raw);
                if (matcher.find()) {
                    String url = matcher.group();
                    if (!output.containsValue(url)) {
                        String label = (key.isEmpty() ? "جودة متاحة" : key) +
                                " · " + codecLabel(key + " " + url);
                        output.put(label, url);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static String codecLabel(String value) {
        String s = value == null ? "" : value.toLowerCase(Locale.ROOT);
        if (s.contains("av01") || s.contains("av1")) return "AV1";
        if (s.contains("vp09") || s.contains("vp9")) return "VP9";
        if (s.contains("avc1") || s.contains("h264") || s.contains("avc")) return "H.264";
        return "ترميز غير محدد";
    }

    private static void showDownloadLinksDialog(Context context, Map<String, String> links) {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8));
        for (Map.Entry<String, String> entry : links.entrySet()) {
            TextView label = text(context, entry.getKey(), 12, true);
            root.addView(label);
            TextView url = text(context, entry.getValue(), 9, false);
            url.setTextIsSelectable(true);
            root.addView(url);
            Button copy = new Button(context);
            copy.setText("نسخ الرابط");
            copy.setAllCaps(false);
            copy.setTextSize(11f);
            root.addView(copy, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 38)));
            copy.setOnClickListener(v -> {
                ClipboardManager clipboard = (ClipboardManager)
                        context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("VK Video URL", entry.getValue()));
                    Toast.makeText(context, "تم نسخ الرابط", Toast.LENGTH_SHORT).show();
                }
            });
            addDivider(context, root);
        }
        ScrollView scroll = new ScrollView(context);
        scroll.addView(root);
        new AlertDialog.Builder(context)
                .setTitle("روابط الفيديو المتاحة")
                .setView(scroll)
                .setNegativeButton("إغلاق", null)
                .show();
    }

    private static void addCodecButton(Context c, LinearLayout row, String label,
                                       final View container, final Object player,
                                       final String codec, final TextView trackText) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                dp(c, 46), 1f);
        lp.setMargins(dp(c, 3), dp(c, 5), dp(c, 3), dp(c, 5));
        row.addView(b, lp);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                selectCodec(container, player, codec, trackText);
            }
        });
    }

    private static void selectCodec(final View container, final Object player,
                                    final String codec, final TextView result) {
        if (player == null) {
            result.setText("لا يوجد فيديو نشط حاليًا");
            return;
        }
        String mime = mimeFor(codec);
        if (mime != null && !decoderAvailable(mime)) {
            result.setText("المشفّر " + codec + " غير مدعوم على الجهاز؛ لم أغيّر المسار");
            return;
        }
        postToPlayer(player, new Runnable() {
            @Override public void run() {
                String message;
                try {
                    Object value = callNoArgs(player, "h0");
                    List<?> list = value instanceof List ? (List<?>) value : new ArrayList<Object>();
                    Object match = null;
                    for (Object track : list) {
                        if (codec.equals(codecOf(track))) { match = track; break; }
                    }
                    if (match == null) {
                        message = "لا يوجد مسار " + codec + " لهذا الفيديو";
                    } else {
                        Method select = findTrackSelector(player, match);
                        if (select == null) {
                            message = "واجهة اختيار المسار غير متاحة";
                        } else {
                            Object applied = select.invoke(player, match);
                            message = Boolean.TRUE.equals(applied)
                                    ? "تم طلب اختيار " + codec
                                    : "المشغّل لم يقبل مسار " + codec;
                        }
                    }
                } catch (Throwable e) {
                    message = "تعذر اختيار المسار: " + e.getClass().getSimpleName();
                }
                final String finalMessage = message;
                container.post(new Runnable() {
                    @Override public void run() {
                        result.setText(finalMessage);
                        Toast.makeText(container.getContext(), finalMessage, Toast.LENGTH_SHORT).show();
                        readSnapshot(container, player, null, result);
                    }
                });
            }
        });
    }

    private static void readSnapshot(final View container, final Object player,
                                     final TextView status, final TextView tracksText) {
        if (player == null) {
            if (status != null) status.setText("لا يوجد مشغّل فيديو نشط");
            return;
        }
        postToPlayer(player, new Runnable() {
            @Override public void run() {
                String snapshot;
                String trackSummary;
                try {
                    long position = numberResult(callNoArgs(player, "getCurrentPosition"));
                    long bufferedPosition = numberResult(callNoArgs(player, "m"));
                    long bufferedDuration = numberResult(callNoArgs(player, "d"));
                    long ahead = Math.max(0L, bufferedPosition - position);
                    Object current = callNoArgs(player, "E");
                    String currentCodec = codecOf(current);
                    Object available = callNoArgs(player, "h0");
                    List<?> list = available instanceof List ? (List<?>) available : new ArrayList<Object>();
                    int av1 = 0, vp9 = 0, h264 = 0, other = 0;
                    StringBuilder names = new StringBuilder();
                    for (Object t : list) {
                        String c = codecOf(t);
                        int h = heightOf(t);
                        if ("AV1".equals(c)) av1++;
                        else if ("VP9".equals(c)) vp9++;
                        else if ("H264".equals(c)) h264++;
                        else other++;
                        if (names.length() > 0) names.append("\n");
                        names.append(c);
                        if (h > 0) names.append(" · ").append(h).append("p");
                        names.append(" — ").append(safeString(t, 160));
                    }
                    snapshot = "ترميز المسار الحالي: " + currentCodec +
                            "\nالمخزن أمام موضع التشغيل: " + seconds(ahead) + " ث" +
                            "\nإجمالي البفر: " + seconds(bufferedDuration) + " ث" +
                            "\nموضع التشغيل: " + seconds(position) + " ث" +
                            "\nالمسارات المتاحة: " + list.size() +
                            " | AV1: " + av1 + " | VP9: " + vp9 +
                            " | H.264: " + h264 + " | أخرى: " + other +
                            "\nفك AV1 على الجهاز: " + decoderAvailable("video/av01") +
                            " | VP9: " + decoderAvailable("video/x-vnd.on2.vp9") +
                            " | H.264: " + decoderAvailable("video/avc");
                    trackSummary = names.length() == 0 ? "لا توجد قائمة مسارات متاحة" :
                            "قائمة المسارات:\n" + names;
                } catch (Throwable e) {
                    snapshot = "بيانات المشغّل غير متاحة الآن: " + e.getClass().getSimpleName();
                    trackSummary = "تعذر قراءة قائمة الترميزات";
                }
                final String a = snapshot;
                final String b = trackSummary;
                container.post(new Runnable() {
                    @Override public void run() {
                        if (status != null) status.setText(a);
                        if (tracksText != null && (tracksText.getText().toString().startsWith("قائمة") ||
                                tracksText.getText().toString().startsWith("تعذر") ||
                                tracksText.getText().toString().startsWith("لا توجد") ||
                                tracksText.getText().toString().startsWith("لم تُقرأ"))) {
                            tracksText.setText(b);
                        }
                    }
                });
            }
        });
    }

    private static Method findTrackSelector(Object player, Object track) {
        if (player == null || track == null) return null;
        for (Method m : player.getClass().getMethods()) {
            if ("O".equals(m.getName()) && m.getParameterTypes().length == 1
                    && m.getParameterTypes()[0].isInstance(track)) {
                return m;
            }
        }
        return null;
    }

    /** Track c stores its Media3 format in field c; xu7/c.f is the video height. */
    private static int heightOf(Object track) {
        if (track == null) return -1;
        try {
            Field formatField = findField(track.getClass(), "c");
            if (formatField == null) return -1;
            formatField.setAccessible(true);
            Object format = formatField.get(track);
            if (format == null) return -1;
            Field heightField = findField(format.getClass(), "f");
            if (heightField == null) return -1;
            heightField.setAccessible(true);
            Object value = heightField.get(format);
            return value instanceof Number ? ((Number) value).intValue() : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static void openPublicSearch(Context context, String rawQuery, boolean similar) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (query.isEmpty()) {
            Toast.makeText(context, "اكتب كلمة للبحث أولًا", Toast.LENGTH_SHORT).show();
            return;
        }
        String scoped = "site:vk.com/video " + query + (similar ? " فيديو مشابه" : "");
        String url = "https://www.google.com/search?q=" + Uri.encode(scoped) + "&safe=off";
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable error) {
            Toast.makeText(context, "تعذر فتح البحث الخارجي", Toast.LENGTH_SHORT).show();
        }
    }

    private static String extractVideoTitle(Object player) {
        if (player == null) return "";
        String[] accessors = {"getCurrentMediaItem", "getMediaMetadata", "getCurrentItem"};
        for (String accessor : accessors) {
            try {
                Object value = callNoArgs(player, accessor);
                String title = metadataTitle(value, 3);
                if (!title.isEmpty()) return title;
            } catch (Throwable ignored) {}
        }
        return "";
    }

    private static String metadataTitle(Object value, int depth) {
        if (value == null || depth < 0) return "";
        String[] fields = {"mediaMetadata", "title", "displayTitle", "description"};
        for (String name : fields) {
            try {
                Field field = findField(value.getClass(), name);
                if (field == null) continue;
                field.setAccessible(true);
                Object nested = field.get(value);
                if (nested instanceof CharSequence) {
                    String title = nested.toString().trim();
                    if (title.length() >= 3 && title.length() <= 240) return title;
                }
                if (nested != null && nested != value) {
                    String title = metadataTitle(nested, depth - 1);
                    if (!title.isEmpty()) return title;
                }
            } catch (Throwable ignored) {}
        }
        String[] methods = {"getMediaMetadata", "getTitle", "getDisplayTitle"};
        for (String name : methods) {
            try {
                Object nested = callNoArgs(value, name);
                if (nested instanceof CharSequence) {
                    String title = nested.toString().trim();
                    if (title.length() >= 3 && title.length() <= 240) return title;
                }
                if (nested != null && nested != value) {
                    String title = metadataTitle(nested, depth - 1);
                    if (!title.isEmpty()) return title;
                }
            } catch (Throwable ignored) {}
        }
        return "";
    }

    private static String codecOf(Object track) {
        if (track == null) return "غير معروف";
        String data = safeString(track, 1000) + " " + deepStrings(track, 3);
        String s = data.toLowerCase(Locale.ROOT);
        if (s.contains("av01") || s.contains("video/av01")) return "AV1";
        if (s.contains("vp09") || s.contains("vp9") || s.contains("x-vnd.on2.vp9")) return "VP9";
        if (s.contains("avc1") || s.contains("video/avc")) return "H264";
        return "غير معروف";
    }

    private static String deepStrings(Object value, int depth) {
        if (value == null || depth <= 0) return "";
        StringBuilder out = new StringBuilder();
        IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<Object, Boolean>();
        collectStrings(value, depth, seen, out);
        return out.toString();
    }

    private static void collectStrings(Object value, int depth,
                                       IdentityHashMap<Object, Boolean> seen,
                                       StringBuilder out) {
        if (value == null || depth < 0 || seen.containsKey(value) || out.length() > 3000) return;
        seen.put(value, Boolean.TRUE);
        if (value instanceof CharSequence) {
            out.append(' ').append(value);
            return;
        }
        if (value instanceof Number || value instanceof Boolean || value.getClass().isPrimitive()) return;
        if (value instanceof Iterable) {
            int n = 0;
            for (Object item : (Iterable<?>) value) {
                collectStrings(item, depth - 1, seen, out);
                if (++n >= 12) break;
            }
            return;
        }
        Class<?> type = value.getClass();
        for (Field f : type.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            try {
                f.setAccessible(true);
                Object v = f.get(value);
                if (v instanceof CharSequence) out.append(' ').append(v);
                else if (depth > 0) collectStrings(v, depth - 1, seen, out);
            } catch (Throwable ignored) {}
        }
        Class<?> parent = type.getSuperclass();
        if (parent != null && parent != Object.class) {
            for (Field f : parent.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(value);
                    if (v instanceof CharSequence) out.append(' ').append(v);
                    else if (depth > 0) collectStrings(v, depth - 1, seen, out);
                } catch (Throwable ignored) {}
            }
        }
    }

    private static String mimeFor(String codec) {
        if ("AV1".equals(codec)) return "video/av01";
        if ("VP9".equals(codec)) return "video/x-vnd.on2.vp9";
        if ("H264".equals(codec)) return "video/avc";
        return null;
    }

    private static boolean decoderAvailable(String mime) {
        try {
            MediaCodecInfo[] infos = new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos();
            for (MediaCodecInfo info : infos) {
                if (info.isEncoder()) continue;
                for (String type : info.getSupportedTypes()) {
                    if (mime.equalsIgnoreCase(type)) return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static void postToPlayer(Object player, Runnable task) {
        Looper looper = playerLooper(player);
        if (looper == null || Looper.myLooper() == looper) {
            task.run();
        } else {
            new Handler(looper).post(task);
        }
    }

    private static Looper playerLooper(Object player) {
        try {
            Field f = findField(player.getClass(), "k0");
            if (f == null) return null;
            f.setAccessible(true);
            Object exo = f.get(player);
            if (exo == null) return null;
            Field l = findField(exo.getClass(), "u");
            if (l == null) return null;
            l.setAccessible(true);
            Object value = l.get(exo);
            return value instanceof Looper ? (Looper) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Field findField(Class<?> type, String name) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            try { return c.getDeclaredField(name); }
            catch (NoSuchFieldException ignored) {}
        }
        return null;
    }

    private static Object callNoArgs(Object target, String name) throws Exception {
        Method m = target.getClass().getMethod(name);
        return m.invoke(target);
    }

    private static long numberResult(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    private static String seconds(long millis) {
        return String.format(Locale.US, "%.2f", millis / 1000.0);
    }

    private static String safeString(Object value, int max) {
        try {
            String s = String.valueOf(value);
            return s.length() > max ? s.substring(0, max) + "…" : s;
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static TextView text(Context c, String value, int size, boolean bold) {
        TextView t = new TextView(c);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setPadding(0, dp(c, 4), 0, dp(c, 4));
        return t;
    }

    private static EditText number(Context c, String value) {
        EditText e = new EditText(c);
        e.setSingleLine(true);
        e.setTextSize(14);
        e.setText(value);
        e.setInputType(8194);
        return e;
    }

    private static void addField(Context c, LinearLayout root, String label, EditText edit) {
        root.addView(text(c, label, 13, false));
        root.addView(edit);
    }

    private static void addDivider(Context c, LinearLayout root) {
        View line = new View(c);
        line.setBackgroundColor(0x55777777);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(c, 1));
        lp.setMargins(0, dp(c, 9), 0, dp(c, 9));
        root.addView(line, lp);
    }

    private static GradientDrawable roundRect(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private static int dp(Context c, int value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }
}
