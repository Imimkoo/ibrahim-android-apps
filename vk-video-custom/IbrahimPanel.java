package com.ibrahim.vkvideo;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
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

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

public final class IbrahimPanel {
    private static final String PREFS = "ibrahim_vk_panel";
    private static final Map<View, Object> PLAYERS =
            Collections.synchronizedMap(new WeakHashMap<View, Object>());
    private static final Map<View, View> BUTTONS =
            Collections.synchronizedMap(new WeakHashMap<View, View>());
    private static final Map<Object, Long> STABLE_SINCE =
            Collections.synchronizedMap(new WeakHashMap<Object, Long>());
    private static final Map<Object, Boolean> DATA_SAVER_APPLIED =
            Collections.synchronizedMap(new WeakHashMap<Object, Boolean>());
    private static volatile Context appContext;

    private IbrahimPanel() {}

    public static void attach(final View container, final Object player) {
        if (!(container instanceof FrameLayout)) return;
        PLAYERS.put(container, player);
        DATA_SAVER_APPLIED.remove(player);
        final Context context = container.getContext();
        appContext = context.getApplicationContext();
        scheduleDataSaverTrack(container, player, 0);
        View existing = BUTTONS.get(container);
        if (existing != null && existing.getParent() == container) return;

        TextView button = new TextView(context);
        button.setText("إبراهيم");
        button.setTextColor(Color.WHITE);
        button.setTextSize(13f);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(context, 10), dp(context, 5), dp(context, 10), dp(context, 5));
        button.setBackground(roundRect(0xD91A2433, dp(context, 9)));
        button.setElevation(dp(context, 8));
        button.setTag("ibrahim_vk_panel_button");

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                dp(context, 82), dp(context, 38), Gravity.TOP | Gravity.RIGHT);
        lp.setMargins(0, dp(context, 12), dp(context, 12), 0);
        ((FrameLayout) container).addView(button, lp);
        BUTTONS.put(container, button);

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

    /** Runtime switch consumed by Morphe's OneVideoPlayer quality hook. */
    public static boolean isDataSaverEnabled() {
        Context c = appContext;
        return c == null || prefs(c).getBoolean("data_saver_search_recommendations", true);
    }

    /**
     * Returns an existing video resolution at or below 480p for automatic playback.
     * Manual quality selections are never replaced, and an unknown track list is left alone.
     */
    public static int getPreferredQualityForPlayer(Object player, int originalQuality) {
        if (player == null || originalQuality > 0 || !isDataSaverEnabled()) return originalQuality;
        try {
            Object value = callNoArgs(player, "h0");
            if (!(value instanceof List)) return originalQuality;
            int best = -1;
            int fallback = Integer.MAX_VALUE;
            for (Object track : (List<?>) value) {
                int height = heightOf(track);
                if (height <= 0) continue;
                if (height < fallback) fallback = height;
                if (height <= 480 && height > best) best = height;
            }
            if (best > 0) return best;
            if (fallback != Integer.MAX_VALUE) return fallback;
        } catch (Throwable ignored) {}
        return originalQuality;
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
        root.setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView title = text(context, "لوحة إبراهيم", 20, true);
        root.addView(title);

        final TextView status = text(context, "جاري قراءة بيانات المشغّل…", 13, false);
        status.setPadding(0, dp(context, 8), 0, dp(context, 8));
        root.addView(status);

        addDivider(context, root);

        TextView bufferTitle = text(context, "التحكم في البفر", 16, true);
        root.addView(bufferTitle);
        SharedPreferences p = prefs(context);
        final EditText target = number(context, String.valueOf(p.getInt("target_ms", 3000) / 1000f));
        final EditText resume = number(context, String.valueOf(p.getInt("resume_ms", 2000) / 1000f));
        final EditText stability = number(context,
                p.getInt("stability_ms", 0) == 0 ? "" :
                        String.valueOf(p.getInt("stability_ms", 0) / 1000f));
        addField(context, root, "Buffer Target بالثواني", target);
        addField(context, root, "Resume بالثواني", resume);
        addField(context, root, "Stability Period اختياري بالثواني", stability);

        Button save = new Button(context);
        save.setText("حفظ إعدادات البفر");
        root.addView(save);
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    float t = Float.parseFloat(target.getText().toString().trim());
                    float r = Float.parseFloat(resume.getText().toString().trim());
                    String st = stability.getText().toString().trim();
                    float s = st.isEmpty() ? 0f : Float.parseFloat(st);
                    int targetMs = Math.max(500, Math.min(30000, Math.round(t * 1000f)));
                    int resumeMs = Math.max(250, Math.min(targetMs, Math.round(r * 1000f)));
                    int stabilityMs = Math.max(0, Math.min(10000, Math.round(s * 1000f)));
                    prefs(context).edit()
                            .putInt("target_ms", targetMs)
                            .putInt("resume_ms", resumeMs)
                            .putInt("stability_ms", stabilityMs)
                            .apply();
                    Toast.makeText(context, "تم حفظ إعدادات البفر", Toast.LENGTH_SHORT).show();
                } catch (Exception ex) {
                    Toast.makeText(context, "راجع الأرقام المدخلة", Toast.LENGTH_SHORT).show();
                }
            }
        });

        addDivider(context, root);
        root.addView(text(context, "توفير الإنترنت في البحث والتوصيات", 16, true));
        CheckBox dataSaver = new CheckBox(context);
        dataSaver.setText("اختيار 480p أو أقل تلقائيًا لتوفير البيانات");
        dataSaver.setTextColor(Color.WHITE);
        dataSaver.setChecked(p.getBoolean("data_saver_search_recommendations", true));
        dataSaver.setOnCheckedChangeListener((button, checked) -> {
            prefs(context).edit()
                    .putBoolean("data_saver_search_recommendations", checked)
                    .apply();
            String message = checked
                    ? "تم تفعيل وضع توفير البيانات"
                    : "تم إيقاف وضع توفير البيانات";
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
            if (checked) {
                DATA_SAVER_APPLIED.remove(player);
                applyDataSaverTrack(container, player, status);
            }
        });
        root.addView(dataSaver);
        root.addView(text(context,
                "عند توفر مسارات الجودة، يختار التطبيق 480p أو أقل تلقائيًا للمشغل الحالي. لا يتم فرض مسار غير موجود.",
                12, false));
        root.addView(text(context,
                "هذا يخفض بيانات الفيديوهات التي تستخدم نفس مشغل الفيديو، وقد لا يشمل معاينات تستخدم مشغلًا منفصلًا.",
                12, false));

        addDivider(context, root);
        root.addView(text(context, "الترميزات المتاحة لهذا الفيديو", 16, true));
        root.addView(text(context,
                "الأزرار تختار مسارًا موجودًا بالفعل؛ لن تفرض ترميزًا غير متاح.", 12, false));

        LinearLayout codecRow = new LinearLayout(context);
        codecRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView tracks = text(context, "لم تُقرأ المسارات بعد", 12, false);
        addCodecButton(context, codecRow, "AV1", container, player, "AV1", tracks);
        addCodecButton(context, codecRow, "VP9", container, player, "VP9", tracks);
        addCodecButton(context, codecRow, "H.264", container, player, "H264", tracks);
        root.addView(codecRow);
        root.addView(tracks);

        ScrollView scroll = new ScrollView(context);
        scroll.addView(root);
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle("إبراهيم")
                .setView(scroll)
                .setNegativeButton("إغلاق", null)
                .create();
        dialog.show();

        readSnapshot(container, player, status, tracks);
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

    private static int codecPriority(String codec) {
        if ("AV1".equals(codec)) return 3;
        if ("VP9".equals(codec)) return 2;
        if ("H264".equals(codec)) return 1;
        return 0;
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

    private static void scheduleDataSaverTrack(final View container,
                                               final Object player,
                                               final int attempt) {
        if (player == null || attempt > 2) return;
        long delay = attempt == 0 ? 350L : (attempt == 1 ? 900L : 1800L);
        container.postDelayed(new Runnable() {
            @Override public void run() {
                if (!prefs(container.getContext())
                        .getBoolean("data_saver_search_recommendations", true)) return;
                applyDataSaverTrack(container, player, null);
                if (!Boolean.TRUE.equals(DATA_SAVER_APPLIED.get(player)) && attempt < 2) {
                    scheduleDataSaverTrack(container, player, attempt + 1);
                }
            }
        }, delay);
    }

    private static void applyDataSaverTrack(final View container,
                                            final Object player,
                                            final TextView result) {
        if (player == null) return;
        postToPlayer(player, new Runnable() {
            @Override public void run() {
                String message;
                try {
                    if (Boolean.TRUE.equals(DATA_SAVER_APPLIED.get(player))) {
                        message = "وضع توفير البيانات مطبق بالفعل";
                    } else {
                        Object value = callNoArgs(player, "h0");
                        List<?> list = value instanceof List ? (List<?>) value : new ArrayList<Object>();
                        Object best = null;
                        int bestHeight = -1;
                        int bestCodecRank = -1;
                        int fallbackHeight = Integer.MAX_VALUE;
                        int fallbackCodecRank = -1;
                        Object fallback = null;
                        for (Object track : list) {
                            int height = heightOf(track);
                            if (height <= 0) continue;
                            String codec = codecOf(track);
                            String mime = mimeFor(codec);
                            if (mime != null && !decoderAvailable(mime)) continue;
                            int codecRank = codecPriority(codec);
                            if (height < fallbackHeight ||
                                    (height == fallbackHeight && codecRank > fallbackCodecRank)) {
                                fallbackHeight = height;
                                fallbackCodecRank = codecRank;
                                fallback = track;
                            }
                            if (height <= 480 && (height > bestHeight ||
                                    (height == bestHeight && codecRank > bestCodecRank))) {
                                bestHeight = height;
                                bestCodecRank = codecRank;
                                best = track;
                            }
                        }
                        if (best == null) {
                            best = fallback;
                            bestHeight = best == null ? -1 : fallbackHeight;
                        }
                        if (best == null || bestHeight <= 0) {
                            message = "لم أجد مسار جودة يمكن قياس ارتفاعه؛ لم أغير الفيديو";
                        } else {
                            Method selector = findTrackSelector(player, best);
                            if (selector == null) {
                                message = "واجهة اختيار الجودة غير متاحة؛ لم أغير الفيديو";
                            } else {
                                Object accepted = selector.invoke(player, best);
                                if (Boolean.TRUE.equals(accepted)) {
                                    DATA_SAVER_APPLIED.put(player, Boolean.TRUE);
                                    message = "تم اختيار جودة " + bestHeight + "p لتوفير البيانات";
                                } else {
                                    message = "المشغل لم يقبل طلب جودة " + bestHeight + "p";
                                }
                            }
                        }
                    }
                } catch (Throwable error) {
                    message = "تعذر تطبيق توفير البيانات: " + error.getClass().getSimpleName();
                }
                final String output = message;
                container.post(new Runnable() {
                    @Override public void run() {
                        if (result != null) result.setText(output);
                    }
                });
            }
        });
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
