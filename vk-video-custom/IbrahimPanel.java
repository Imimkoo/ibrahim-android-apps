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
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.WebViewClient;
import android.webkit.WebView;
import android.webkit.WebSettings;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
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
    private static final Map<View, View> CATALOG_BUTTONS =
            Collections.synchronizedMap(new WeakHashMap<View, View>());
    private static final Map<View, View> CATALOG_PAGES =
            Collections.synchronizedMap(new WeakHashMap<View, View>());
    private static final Map<View, Map<View, Integer>> CATALOG_HIDDEN_VIEWS =
            Collections.synchronizedMap(new WeakHashMap<View, Map<View, Integer>>());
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
        root.setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 10));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView title = text(context, "إبراهيم", 17, true);
        root.addView(title);
        TextView subtitle = text(context, "تحكم مباشر في البفر ومعلومات التشغيل", 10, false);
        subtitle.setTextColor(0xFFB8C4D3);
        root.addView(subtitle);
        addDivider(context, root);

        SharedPreferences p = prefs(context);
        final TextView targetValue = text(context, "", 12, true);
        final TextView resumeValue = text(context, "", 12, true);
        final TextView stabilityValue = text(context, "", 12, true);
        final SeekBar targetBar = new SeekBar(context);
        final SeekBar resumeBar = new SeekBar(context);
        final SeekBar stabilityBar = new SeekBar(context);
        targetBar.setMax(59);
        resumeBar.setMax(59);
        stabilityBar.setMax(20);
        targetBar.setProgress(Math.max(0, Math.min(59, getTargetMs(context) / 500 - 1)));
        resumeBar.setMax(targetBar.getProgress());
        resumeBar.setProgress(Math.max(0, Math.min(targetBar.getProgress(),
                getResumeMs(context) / 500 - 1)));
        stabilityBar.setProgress(Math.max(0, Math.min(20, getStabilityMs(context) / 500)));

        addBufferSlider(context, root, "البفر الأمامي", targetValue, targetBar);
        addBufferSlider(context, root, "بفر الاستئناف", resumeValue, resumeBar);
        addBufferSlider(context, root, "مدة الثبات الاختيارية (صفر = إيقاف)", stabilityValue, stabilityBar);

        final Runnable updateLabels = new Runnable() {
            @Override public void run() {
                int targetMs = (targetBar.getProgress() + 1) * 500;
                int resumeMs = (resumeBar.getProgress() + 1) * 500;
                int stabilityMs = stabilityBar.getProgress() * 500;
                targetValue.setText(String.format(Locale.US, "%.1f ثانية", targetMs / 1000f));
                resumeValue.setText(String.format(Locale.US, "%.1f ثانية", resumeMs / 1000f));
                stabilityValue.setText(stabilityMs == 0 ? "متوقف" :
                        String.format(Locale.US, "%.1f ثانية", stabilityMs / 1000f));
            }
        };
        updateLabels.run();

        targetBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                resumeBar.setMax(progress);
                if (resumeBar.getProgress() > progress) resumeBar.setProgress(progress);
                int targetMs = (progress + 1) * 500;
                prefs(context).edit().putInt("target_ms", targetMs).apply();
                updateLabels.run();
                updateButtonText((TextView) BUTTONS.get(container), player);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        resumeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int resumeMs = (progress + 1) * 500;
                prefs(context).edit().putInt("resume_ms", resumeMs).apply();
                updateLabels.run();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        stabilityBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                prefs(context).edit().putInt("stability_ms", progress * 500).apply();
                updateLabels.run();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });

        addDivider(context, root);
        TextView infoHeading = text(context, "معلومات الفيديو الحالي", 13, true);
        root.addView(infoHeading);
        final TextView status = text(context, "جارٍ قراءة بيانات المشغّل…", 11, false);
        status.setTextColor(0xFFE1E7EF);
        status.setPadding(0, dp(context, 5), 0, dp(context, 3));
        root.addView(status);

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(false);
        scroll.addView(root);
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setView(scroll)
                .setNegativeButton("إغلاق", null)
                .create();
        dialog.show();
        if (dialog.getWindow() != null) {
            int width = Math.min(context.getResources().getDisplayMetrics().widthPixels - dp(context, 28),
                    dp(context, 360));
            dialog.getWindow().setLayout(width, LinearLayout.LayoutParams.WRAP_CONTENT);
        }

        final Handler handler = new Handler(Looper.getMainLooper());
        final Runnable refresh = new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing()) return;
                readSnapshot(container, player, status, null);
                handler.postDelayed(this, 1500L);
            }
        };
        dialog.setOnDismissListener(d -> handler.removeCallbacks(refresh));
        refresh.run();
    }

    private static void addBufferSlider(Context context, LinearLayout root, String label,
                                        TextView value, SeekBar slider) {
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView caption = text(context, label, 12, true);
        header.addView(caption, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(value);
        root.addView(header);
        root.addView(slider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 38)));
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

    /**
     * Adds a real in-flow catalog tab. It is inserted into the existing native tab row
     * when available; otherwise a full-width tab strip is placed in the fragment layout.
     */
    public static void attachCatalogDiscovery(final View screen) {
        if (!(screen instanceof android.view.ViewGroup)) return;
        if (CATALOG_BUTTONS.containsKey(screen)) return;
        screen.post(new Runnable() {
            @Override public void run() {
                if (CATALOG_BUTTONS.containsKey(screen)) return;
                View nativeTabs = findNativeTabLayout(screen, 0);
                if (nativeTabs != null && addMaterialTab(screen, nativeTabs)) return;

                LinearLayout row = findHorizontalTabRow(screen, 0);
                if (row == null) {
                    row = new LinearLayout(screen.getContext());
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(screen.getContext(), 12), dp(screen.getContext(), 4),
                            dp(screen.getContext(), 12), dp(screen.getContext(), 4));
                    row.setBackgroundColor(0xFF171B22);
                    android.view.ViewGroup.LayoutParams lp;
                    if (screen instanceof FrameLayout) {
                        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT, dp(screen.getContext(), 48),
                                Gravity.TOP);
                        lp = fp;
                    } else if (screen instanceof LinearLayout) {
                        lp = new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT, dp(screen.getContext(), 48));
                        ((LinearLayout) screen).addView(row, 0, lp);
                        addCatalogTabChip(screen, row);
                        return;
                    } else {
                        lp = new android.view.ViewGroup.LayoutParams(
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                dp(screen.getContext(), 48));
                    }
                    ((android.view.ViewGroup) screen).addView(row, lp);
                    row.bringToFront();
                    row.setElevation(dp(screen.getContext(), 5));
                }
                addCatalogTabChip(screen, row);
            }
        });
    }

    private static View findNativeTabLayout(View view, int depth) {
        if (view == null || depth > 9) return null;
        String name = view.getClass().getName();
        if (name.endsWith(".TabLayout") || name.contains("TabLayout")) return view;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findNativeTabLayout(group.getChildAt(i), depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean addMaterialTab(final View screen, View tabs) {
        try {
            Method newTab = tabs.getClass().getMethod("newTab");
            final Object tab = newTab.invoke(tabs);
            tab.getClass().getMethod("setText", CharSequence.class)
                    .invoke(tab, "فهرس الفيديوهات");
            tab.getClass().getMethod("setTag", Object.class)
                    .invoke(tab, "ibrahim_video_index");
            Method addTab = null;
            for (Method method : tabs.getClass().getMethods()) {
                if ("addTab".equals(method.getName()) && method.getParameterTypes().length >= 1
                        && method.getParameterTypes()[0].isAssignableFrom(tab.getClass())) {
                    addTab = method;
                    break;
                }
            }
            if (addTab == null) return false;
            if (addTab.getParameterTypes().length == 1) addTab.invoke(tabs, tab);
            else addTab.invoke(tabs, tab, true);

            for (Method method : tabs.getClass().getMethods()) {
                if (!"addOnTabSelectedListener".equals(method.getName())
                        || method.getParameterTypes().length != 1) continue;
                final Class<?> listenerType = method.getParameterTypes()[0];
                Object listener = java.lang.reflect.Proxy.newProxyInstance(
                        listenerType.getClassLoader(), new Class<?>[] { listenerType },
                        (proxy, called, args) -> {
                            if ("onTabSelected".equals(called.getName()) && args != null
                                    && args.length > 0 && args[0] != null) {
                                Object selected = args[0];
                                Object tag = selected.getClass().getMethod("getTag").invoke(selected);
                                if ("ibrahim_video_index".equals(tag)) showCatalogPage(screen);
                            }
                            return null;
                        });
                method.invoke(tabs, listener);
                CATALOG_BUTTONS.put(screen, (View) tabs);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static LinearLayout findHorizontalTabRow(View view, int depth) {
        if (view == null || depth > 8 || !(view instanceof android.view.ViewGroup)) return null;
        if (view instanceof LinearLayout) {
            LinearLayout row = (LinearLayout) view;
            if (row.getOrientation() == LinearLayout.HORIZONTAL
                    && row.getChildCount() >= 2 && row.getChildCount() <= 8) {
                int textChildren = 0;
                for (int i = 0; i < row.getChildCount(); i++) {
                    View child = row.getChildAt(i);
                    if (child instanceof TextView) textChildren++;
                }
                int top = row.getTop();
                int h = row.getHeight();
                int limit = dp(view.getContext(), 260);
                if (textChildren >= 2 && (top <= limit || top == 0)
                        && (h == 0 || h <= dp(view.getContext(), 88))) return row;
            }
        }
        android.view.ViewGroup group = (android.view.ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            LinearLayout found = findHorizontalTabRow(group.getChildAt(i), depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    private static void addCatalogTabChip(final View screen, LinearLayout row) {
        final Context context = screen.getContext();
        TextView tab = new TextView(context);
        tab.setText("فهرس الفيديوهات");
        tab.setTextColor(Color.WHITE);
        tab.setTextSize(12f);
        tab.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        tab.setGravity(Gravity.CENTER);
        tab.setSingleLine(true);
        tab.setPadding(dp(context, 15), 0, dp(context, 15), 0);
        tab.setMinHeight(dp(context, 38));
        tab.setBackground(roundRect(0xFFDF303A, dp(context, 19)));
        tab.setTag("ibrahim_video_index_tab");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, 38));
        lp.setMargins(dp(context, 5), 0, dp(context, 5), 0);
        row.addView(tab, lp);
        CATALOG_BUTTONS.put(screen, tab);
        tab.setOnClickListener(v -> showCatalogPage(screen));
    }

    private static void showCatalogPage(final View screen) {
        if (!(screen instanceof android.view.ViewGroup)) return;
        if (CATALOG_PAGES.containsKey(screen)) {
            View old = CATALOG_PAGES.get(screen);
            if (old != null && old.getParent() != null) return;
        }

        final Context context = screen.getContext();
        final android.view.ViewGroup host = (android.view.ViewGroup) screen;
        final Map<View, Integer> hidden = new IdentityHashMap<View, Integer>();
        for (int i = 0; i < host.getChildCount(); i++) {
            View child = host.getChildAt(i);
            hidden.put(child, child.getVisibility());
            child.setVisibility(View.GONE);
        }
        CATALOG_HIDDEN_VIEWS.put(screen, hidden);

        FrameLayout page = new FrameLayout(context);
        page.setBackgroundColor(0xFF10141B);
        page.setTag("ibrahim_video_index_full_page");
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        page.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout toolbar = new LinearLayout(context);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(context, 10), dp(context, 7), dp(context, 12), dp(context, 7));
        toolbar.setBackgroundColor(0xFF171D26);
        TextView back = text(context, "‹", 30, true);
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(context, 8), 0, dp(context, 8), 0);
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(context, 42),
                LinearLayout.LayoutParams.MATCH_PARENT));
        LinearLayout heading = new LinearLayout(context);
        heading.setOrientation(LinearLayout.VERTICAL);
        TextView title = text(context, "فيديوهات", 17, true);
        TextView subtitle = text(context, "اكتشف وابحث داخل التطبيق", 10, false);
        subtitle.setTextColor(0xFFB8C4D3);
        heading.addView(title);
        heading.addView(subtitle);
        toolbar.addView(heading, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        content.addView(toolbar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 58)));

        LinearLayout searchRow = new LinearLayout(context);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 6));
        final EditText query = new EditText(context);
        query.setSingleLine(true);
        query.setTextSize(14f);
        query.setTextColor(Color.WHITE);
        query.setHintTextColor(0xFF9099A6);
        query.setHint("ابحث باسم الفيديو أو القناة أو الموضوع");
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        query.setPadding(dp(context, 12), 0, dp(context, 12), 0);
        query.setBackground(roundRect(0xFF252C37, dp(context, 10)));
        searchRow.addView(query, new LinearLayout.LayoutParams(0, dp(context, 46), 1f));
        Button search = discoveryButton(context, "بحث");
        search.setTextColor(Color.WHITE);
        search.setBackground(roundRect(0xFFDF303A, dp(context, 10)));
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                dp(context, 66), dp(context, 46));
        searchLp.setMargins(dp(context, 7), 0, 0, 0);
        searchRow.addView(search, searchLp);
        content.addView(searchRow);

        LinearLayout sourceRow = new LinearLayout(context);
        sourceRow.setOrientation(LinearLayout.HORIZONTAL);
        sourceRow.setPadding(dp(context, 10), dp(context, 2), dp(context, 10), dp(context, 7));
        TextView allSources = discoveryTab(context, "كل الفيديوهات", true);
        TextView vkOnly = discoveryTab(context, "فيديوهات VK", false);
        sourceRow.addView(allSources, new LinearLayout.LayoutParams(0,
                dp(context, 38), 1f));
        sourceRow.addView(vkOnly, new LinearLayout.LayoutParams(0,
                dp(context, 38), 1f));
        content.addView(sourceRow);

        final TextView sourceStatus = text(context,
                "نتائج فيديوهات عامة — روابط VK يمكن أن تفتح في مشغّل التطبيق",
                10, false);
        sourceStatus.setTextColor(0xFFB8C4D3);
        sourceStatus.setPadding(dp(context, 14), dp(context, 2), dp(context, 14), dp(context, 5));
        content.addView(sourceStatus);

        final WebView web = new WebView(context);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        web.setBackgroundColor(0xFF10141B);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleIndexedUrl(context, url);
            }
            @Override public boolean shouldOverrideUrlLoading(
                    WebView view, android.webkit.WebResourceRequest request) {
                return handleIndexedUrl(context, request == null ? null : request.getUrl().toString());
            }
        });
        android.webkit.CookieManager cookies = android.webkit.CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            cookies.setAcceptThirdPartyCookies(web, true);
        }
        LinearLayout.LayoutParams webLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        content.addView(web, webLp);

        final String[] activeSource = new String[] { "all" };
        final Runnable loadSearch = new Runnable() {
            @Override public void run() {
                String term = query.getText() == null ? "" : query.getText().toString().trim();
                if (term.isEmpty()) term = "فيديوهات رائجة";
                rememberDiscoveryQuery(context, term);
                String scoped = "vk".equals(activeSource[0])
                        ? "site:vkvideo.ru OR site:vk.com/video " + term : term;
                sourceStatus.setText("المصدر: " + ("vk".equals(activeSource[0])
                        ? "فهرس فيديوهات VK العامة" : "بحث فيديوهات عام")
                        + " · افتح أي نتيجة متاحة من بطاقتها");
                web.loadUrl("https://yandex.com/video/search?text=" + Uri.encode(scoped));
            }
        };
        search.setOnClickListener(v -> loadSearch.run());
        query.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                loadSearch.run();
                return true;
            }
            return false;
        });
        allSources.setOnClickListener(v -> {
            activeSource[0] = "all";
            allSources.setBackground(roundRect(0xFFDF303A, dp(context, 9)));
            vkOnly.setBackground(roundRect(0xFF252C37, dp(context, 9)));
            loadSearch.run();
        });
        vkOnly.setOnClickListener(v -> {
            activeSource[0] = "vk";
            vkOnly.setBackground(roundRect(0xFFDF303A, dp(context, 9)));
            allSources.setBackground(roundRect(0xFF252C37, dp(context, 9)));
            loadSearch.run();
        });

        back.setOnClickListener(v -> {
            if (web.canGoBack()) web.goBack();
            else closeCatalogPage(screen, page, web);
        });

        android.view.ViewGroup.LayoutParams pageLp;
        if (host instanceof LinearLayout) {
            LinearLayout.LayoutParams linear = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            pageLp = linear;
        } else {
            pageLp = new android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT);
        }
        host.addView(page, pageLp);
        CATALOG_PAGES.put(screen, page);
        loadSearch.run();
    }

    private static TextView discoveryTab(Context context, String label, boolean selected) {
        TextView tab = text(context, label, 12, true);
        tab.setGravity(Gravity.CENTER);
        tab.setTextColor(Color.WHITE);
        tab.setBackground(roundRect(selected ? 0xFFDF303A : 0xFF252C37, dp(context, 9)));
        return tab;
    }

    private static void closeCatalogPage(View screen, View page, WebView web) {
        try { web.stopLoading(); web.setWebViewClient(null); web.destroy(); }
        catch (Throwable ignored) {}
        android.view.ViewParent parent = page.getParent();
        if (parent instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) parent).removeView(page);
        }
        CATALOG_PAGES.remove(screen);
        Map<View, Integer> hidden = CATALOG_HIDDEN_VIEWS.remove(screen);
        if (hidden != null) {
            for (Map.Entry<View, Integer> entry : hidden.entrySet()) {
                View child = entry.getKey();
                if (child != null) child.setVisibility(entry.getValue());
            }
        }
    }

    private static void showVkSearch(Context context, String rawQuery, String title) {
        openDiscoveryDialog(context, rawQuery, "vk");
    }

    private static Button discoveryButton(Context context, String label) {
        Button button = new Button(context);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(11f);
        return button;
    }

    private static void openDiscoveryDialog(final Context context, String rawQuery,
                                            String initialSource) {
        final String initial = rawQuery == null ? "" : rawQuery.trim();

        final LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(context, 10), dp(context, 6), dp(context, 10), dp(context, 6));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        final EditText query = new EditText(context);
        query.setSingleLine(true);
        query.setText(initial);
        query.setTextSize(14f);
        query.setHint("ابحث عن فيديو داخل فهرس VK العام");
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        root.addView(query, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 48)));

        final TextView sourceLabel = text(context, "", 10, false);
        sourceLabel.setTextColor(0xFFB8C4D3);
        root.addView(sourceLabel);

        final WebView web = new WebView(context);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        web.setBackgroundColor(Color.BLACK);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleIndexedUrl(context, url);
            }
            @Override public boolean shouldOverrideUrlLoading(
                    WebView view, android.webkit.WebResourceRequest request) {
                return handleIndexedUrl(context, request == null ? null : request.getUrl().toString());
            }
        });
        android.webkit.CookieManager cookies = android.webkit.CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            cookies.setAcceptThirdPartyCookies(web, true);
        }
        root.addView(web, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        final AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle("فهرس الفيديوهات داخل VK")
                .setView(root)
                .setNegativeButton("إغلاق", null)
                .create();

        final String[] activeSource = new String[] { initialSource };
        final Runnable[] loader = new Runnable[1];
        loader[0] = () -> {
            String q = query.getText() == null ? "" : query.getText().toString().trim();
            if (q.isEmpty()) {
                Toast.makeText(context, "اكتب كلمة للبحث أولًا", Toast.LENGTH_SHORT).show();
                return;
            }
            rememberDiscoveryQuery(context, q);
            String url;
            if ("vk".equals(activeSource[0])) {
                sourceLabel.setText("المصدر: بحث VK Video الأصلي · نتائج VK فقط");
                url = "https://vkvideo.ru/?q=" + Uri.encode(q);
            } else {
                sourceLabel.setText("المصدر: فهرس فيديوهات عام داخل التطبيق · روابط VK تفتح في مشغّل VK");
                String scopedQuery = "site:vkvideo.ru OR site:vk.com/video " + q;
                url = "https://yandex.com/video/search?text=" + Uri.encode(scopedQuery);
            }
            web.loadUrl(url);
        };

        LinearLayout providerRow = new LinearLayout(context);
        providerRow.setOrientation(LinearLayout.HORIZONTAL);
        Button vkProvider = discoveryButton(context, "VK الأصلي");
        Button publicProvider = discoveryButton(context, "الفهرس العام");
        providerRow.addView(vkProvider, new LinearLayout.LayoutParams(0,
                dp(context, 42), 1f));
        providerRow.addView(publicProvider, new LinearLayout.LayoutParams(0,
                dp(context, 42), 1f));
        root.addView(providerRow, 1);

        LinearLayout filterRow = new LinearLayout(context);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        Button adultSettings = discoveryButton(context, "إعدادات ظهور 18+");
        Button backToResults = discoveryButton(context, "العودة للنتائج");
        filterRow.addView(adultSettings, new LinearLayout.LayoutParams(0,
                dp(context, 42), 1f));
        filterRow.addView(backToResults, new LinearLayout.LayoutParams(0,
                dp(context, 42), 1f));
        root.addView(filterRow);

        adultSettings.setOnClickListener(v -> {
            sourceLabel.setText("إعدادات Yandex: اختر No filter ثم اضغط Save. سيظل تسجيل الدخول وقيود العمر والمنطقة لدى المصدر سارية.");
            web.loadUrl("https://yandex.com/tune/search");
        });
        backToResults.setOnClickListener(v -> {
            if (web.canGoBack()) {
                web.goBack();
            } else {
                loader[0].run();
            }
        });

        vkProvider.setOnClickListener(v -> { activeSource[0] = "vk"; loader[0].run(); });
        publicProvider.setOnClickListener(v -> { activeSource[0] = "public"; loader[0].run(); });
        query.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                loader[0].run();
                return true;
            }
            return false;
        });

        dialog.setOnDismissListener(d -> {
            web.stopLoading();
            web.setWebViewClient(null);
            web.destroy();
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            int width = Math.min(context.getResources().getDisplayMetrics().widthPixels - dp(context, 18),
                    dp(context, 520));
            int height = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.88f);
            dialog.getWindow().setLayout(width, height);
        }
        activeSource[0] = "vk".equals(initialSource) ? "vk" : "public";
        if (!initial.isEmpty()) loader[0].run();
    }

    private static boolean handleIndexedUrl(Context context, String rawUrl) {
        if (rawUrl == null) return true;
        Uri uri;
        try { uri = Uri.parse(rawUrl); }
        catch (Throwable ignored) { return true; }
        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            return true;
        }

        String host = uri.getHost();
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        if (host == null) return false;
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        boolean vkHost = normalizedHost.equals("vk.com") || normalizedHost.endsWith(".vk.com")
                || normalizedHost.equals("vkvideo.ru") || normalizedHost.endsWith(".vkvideo.ru");
        String fullUrl = rawUrl.toLowerCase(Locale.ROOT);
        boolean videoUrl = path.startsWith("/video") || path.startsWith("/clip")
                || path.contains("video_ext.php") || fullUrl.contains("video-")
                || fullUrl.contains("clip-") || fullUrl.contains("z=video");
        if (vkHost && videoUrl) {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            intent.setPackage(context.getPackageName());
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            try {
                context.startActivity(intent);
                return true;
            } catch (Throwable ignored) {
                Toast.makeText(context,
                        "الرابط لم يُفتح كمقطع داخل مشغّل VK؛ سيظل داخل نافذة الفهرس",
                        Toast.LENGTH_LONG).show();
            }
        }
        // All ordinary web pages stay inside this embedded WebView. No external browser is launched.
        return false;
    }

    private static void rememberDiscoveryQuery(Context context, String query) {
        if (query == null) return;
        String clean = query.trim().replace('\n', ' ');
        if (clean.isEmpty()) return;
        SharedPreferences p = prefs(context);
        String stored = p.getString("discovery_recent_queries", "");
        List<String> recent = new ArrayList<String>();
        if (!stored.isEmpty()) {
            for (String item : stored.split("\n")) {
                if (!item.trim().isEmpty() && !item.equalsIgnoreCase(clean)) recent.add(item);
            }
        }
        recent.add(0, clean);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < recent.size() && i < 8; i++) {
            if (i > 0) out.append('\n');
            out.append(recent.get(i));
        }
        p.edit().putString("discovery_recent_queries", out.toString()).apply();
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
                try {
                    long position = numberResult(callNoArgs(player, "getCurrentPosition"));
                    long bufferedPosition = numberResult(callNoArgs(player, "m"));
                    long ahead = Math.max(0L, bufferedPosition - position);
                    Object current = callNoArgs(player, "E");
                    String currentCodec = codecOf(current);
                    int height = heightOf(current);
                    Object available = callNoArgs(player, "h0");
                    List<?> list = available instanceof List ? (List<?>) available : new ArrayList<Object>();
                    snapshot = "البفر الأمامي: " + seconds(ahead) + " ثانية" +
                            "\nالترميز الحالي: " + currentCodec +
                            "\nالدقة الحالية: " + (height > 0 ? height + "p" : "غير متاحة") +
                            "\nالمسارات المتاحة: " + list.size() +
                            "\nاستهلاك البيانات: غير متاح بدقة من واجهة المشغّل";
                } catch (Throwable e) {
                    snapshot = "بيانات التشغيل غير متاحة الآن: " + e.getClass().getSimpleName();
                }
                final String result = snapshot;
                container.post(new Runnable() {
                    @Override public void run() {
                        if (status != null) status.setText(result);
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
        if (similar && !query.isEmpty()) query = query + " فيديوهات مرتبطة";
        openDiscoveryDialog(context, query, "public");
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
