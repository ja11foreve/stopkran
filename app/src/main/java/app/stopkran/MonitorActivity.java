package app.stopkran;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Lightweight read-only monitor: RAM, swap, PSS by app, short battery status. */
public class MonitorActivity extends Activity {

    private static final long REFRESH_MS = 5000L;
    private static final String PREFS = "stopkran";
    private static final String KEY_EXC = "exceptions";
    private static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";

    private TextView monitorStatus;
    private TextView freeMemText;
    private TextView memSubText;
    private TextView swapText;
    private TextView batteryLine;
    private ProgressBar ramBar;
    private LinearLayout appsList;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private StopEngine engine;
    private final Set<String> exceptions = new HashSet<>();
    private Set<String> protectedPkgs = Collections.emptySet();
    private Set<String> stopTargets = Collections.emptySet();
    private MonitorData currentData;
    private boolean resumed;
    private boolean snapshotInFlight;
    private String lastAppsSig;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            requestSnapshot();
        }
    };

    private static final class AppRow {
        final String pkg;
        final String label;
        final Drawable icon;
        final long kb;

        AppRow(String pkg, String label, Drawable icon, long kb) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
            this.kb = kb;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_monitor);
        applyWindowStyle();

        monitorStatus = findViewById(R.id.monitorStatus);
        freeMemText = findViewById(R.id.freeMemText);
        memSubText = findViewById(R.id.memSubText);
        swapText = findViewById(R.id.swapText);
        batteryLine = findViewById(R.id.batteryLine);
        ramBar = findViewById(R.id.ramBar);
        appsList = findViewById(R.id.appsList);

        engine = StopEngine.get(this);
        protectedPkgs = TargetBuilder.protectedPackages(this);
        stopTargets = new HashSet<>(Arrays.asList(
                TargetBuilder.targets(this, Collections.<String>emptySet())));
        renderBattery();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        lastAppsSig = null;
        loadExceptions();
        renderBattery();
        if (currentData == null) renderLocalMemory();
        engine.beginMonitor();
        requestSnapshot();
    }

    @Override
    protected void onPause() {
        resumed = false;
        handler.removeCallbacks(tick);
        engine.endMonitor();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(tick);
        super.onDestroy();
    }

    private void applyWindowStyle() {
        Window window = getWindow();
        window.setStatusBarColor(getColor(R.color.bg));
        window.setNavigationBarColor(getColor(R.color.bg));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = window.getInsetsController();
            if (c != null) {
                c.setSystemBarsAppearance(0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        }
    }

    private boolean isShizukuInstalled() {
        try {
            getPackageManager().getPackageInfo(SHIZUKU_PKG, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void loadExceptions() {
        exceptions.clear();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        exceptions.addAll(prefs.getStringSet(KEY_EXC, Collections.<String>emptySet()));
    }

    private void requestSnapshot() {
        handler.removeCallbacks(tick);
        if (!resumed) return;
        renderBattery();

        if (!isShizukuInstalled() || !engine.isAlive()) {
            monitorStatus.setText(R.string.monitor_offline);
            renderLocalMemoryIfNeeded();
            scheduleNext(REFRESH_MS);
            return;
        }
        if (!engine.hasPermission()) {
            monitorStatus.setText(R.string.monitor_no_permission);
            renderLocalMemoryIfNeeded();
            scheduleNext(REFRESH_MS);
            return;
        }
        if (snapshotInFlight) {
            scheduleNext(1000L);
            return;
        }

        snapshotInFlight = true;
        engine.snapshot((ok, raw) -> {
            snapshotInFlight = false;
            if (!resumed) return;
            if (ok) {
                MonitorData d = MonitorData.parse(raw);
                if (d != null) {
                    currentData = d;
                    renderMemory(d);
                    renderApps(d);
                    monitorStatus.setText(getString(R.string.monitor_updated, timeNow()));
                } else {
                    monitorStatus.setText(getString(R.string.error_shizuku,
                            getString(R.string.monitor_bad_data)));
                }
            } else if (raw != null && raw.equals(getString(R.string.snapshot_busy))) {
                scheduleNext(800L);
                return;
            } else {
                monitorStatus.setText(raw != null && !raw.isEmpty()
                        ? raw : getString(R.string.error_shizuku_not_running));
            }
            scheduleNext(REFRESH_MS);
        }, true);
    }

    private void scheduleNext(long delayMs) {
        handler.removeCallbacks(tick);
        if (resumed) handler.postDelayed(tick, delayMs);
    }

    private void renderLocalMemoryIfNeeded() {
        if (currentData == null) {
            renderLocalMemory();
            if (appsList.getChildCount() == 0) {
                showListMessage(R.string.monitor_list_unavailable);
            }
        }
    }

    private void renderLocalMemory() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (am == null) return;
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        renderMemoryValues(mi.totalMem / 1024.0, mi.availMem / 1024.0, -1, -1);
    }

    private void renderMemory(MonitorData d) {
        renderMemoryValues(d.memTotalKb, d.memAvailKb, d.swapTotalKb, d.swapFreeKb);
    }

    private void renderMemoryValues(double totalKb, double availKb, long swapTotalKb, long swapFreeKb) {
        if (totalKb <= 0) return;
        double usedKb = Math.max(0.0, totalKb - availKb);
        double gb = 1048576.0;
        freeMemText.setText(getString(R.string.monitor_free, availKb / gb));
        memSubText.setText(getString(R.string.monitor_mem_sub, totalKb / gb, usedKb / gb));
        int pct = (int) Math.round(usedKb * 100.0 / totalKb);
        ramBar.setProgress(Math.max(0, Math.min(100, pct)));

        if (swapTotalKb < 0) {
            swapText.setVisibility(View.GONE);
        } else if (swapTotalKb == 0) {
            swapText.setVisibility(View.VISIBLE);
            swapText.setText(R.string.monitor_swap_none);
        } else {
            long swapUsedKb = Math.max(0L, Math.min(swapTotalKb, swapTotalKb - swapFreeKb));
            swapText.setVisibility(View.VISIBLE);
            swapText.setText(getString(R.string.monitor_swap,
                    swapUsedKb / gb, swapTotalKb / gb));
        }
    }

    private void renderBattery() {
        Intent intent = null;
        try {
            intent = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        } catch (Throwable ignored) {}
        if (intent == null) {
            batteryLine.setText(R.string.monitor_battery_unknown);
            return;
        }
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int temp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);

        String pct = (level >= 0 && scale > 0)
                ? Math.round(level * 100f / scale) + "%" : "—";
        String tempStr = (temp == Integer.MIN_VALUE)
                ? "—" : String.format(Locale.getDefault(), "%.1f °C", temp / 10f);
        String statusStr = getString(batteryStatusRes(status));
        batteryLine.setText(getString(R.string.monitor_battery, pct, tempStr, statusStr));
    }

    private int batteryStatusRes(int status) {
        switch (status) {
            case BatteryManager.BATTERY_STATUS_CHARGING:
                return R.string.battery_charging;
            case BatteryManager.BATTERY_STATUS_DISCHARGING:
                return R.string.battery_discharging;
            case BatteryManager.BATTERY_STATUS_FULL:
                return R.string.battery_full;
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING:
                return R.string.battery_not_charging;
            default:
                return R.string.battery_unknown;
        }
    }

    private void renderApps(MonitorData d) {
        Map<String, Long> byPkg = d.byPackageKb();
        PackageManager pm = getPackageManager();
        List<AppRow> rows = new ArrayList<>();
        long systemKb = 0;
        for (Map.Entry<String, Long> e : byPkg.entrySet()) {
            String pkg = e.getKey();
            long kb = e.getValue() == null ? 0L : e.getValue();
            if (kb <= 0) continue;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                CharSequence cs = pm.getApplicationLabel(ai);
                String label = cs == null || cs.length() == 0 ? pkg : cs.toString();
                Drawable icon = pm.getApplicationIcon(ai);
                rows.add(new AppRow(pkg, label, icon, kb));
            } catch (Throwable t) {
                systemKb += kb;
            }
        }
        Collections.sort(rows, (a, b) -> Long.compare(b.kb, a.kb));

        StringBuilder sig = new StringBuilder();
        for (AppRow r : rows) {
            sig.append(r.pkg).append('|').append(formatMem(r.kb)).append('|')
                    .append(badgeTextRes(r.pkg)).append(';');
        }
        sig.append('#').append(formatMem(systemKb));
        if (sig.toString().equals(lastAppsSig)) return;
        lastAppsSig = sig.toString();

        appsList.removeAllViews();
        if (rows.isEmpty() && systemKb == 0) {
            showListMessage(R.string.monitor_empty);
            return;
        }
        for (AppRow r : rows) addAppRow(r);
        if (systemKb > 0) addSystemRow(systemKb);
    }

    private int badgeTextRes(String pkg) {
        if (exceptions.contains(pkg)) return R.string.monitor_badge_keep;
        if (protectedPkgs.contains(pkg)) return R.string.monitor_badge_protected;
        if (stopTargets.contains(pkg)) return R.string.monitor_badge_target;
        return R.string.monitor_badge_other;
    }

    private void addAppRow(AppRow r) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(9), 0, dp(9));

        ImageView icon = new ImageView(this);
        int iconSize = dp(34);
        row.addView(icon, new LinearLayout.LayoutParams(iconSize, iconSize));
        if (r.icon != null) icon.setImageDrawable(r.icon);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.setMarginStart(dp(12));
        textLp.setMarginEnd(dp(10));

        TextView label = new TextView(this);
        label.setText(r.label);
        label.setTextColor(getColor(R.color.text));
        label.setTypeface(Typefaces.sans(this, 500));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(label);

        int badgeRes = badgeTextRes(r.pkg);
        TextView badge = new TextView(this);
        badge.setText(badgeRes);
        badge.setTextColor(badgeRes == R.string.monitor_badge_keep
                ? getColor(R.color.accent) : getColor(R.color.text_dim));
        badge.setTypeface(Typefaces.sans(this, 600));
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        badge.setPadding(0, dp(2), 0, 0);
        textCol.addView(badge);
        row.addView(textCol, textLp);

        TextView mem = new TextView(this);
        mem.setText(formatMem(r.kb));
        mem.setTextColor(getColor(R.color.accent));
        mem.setTypeface(Typefaces.sans(this, 600));
        mem.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mem.setGravity(Gravity.END);
        row.addView(mem);

        TextView arrow = new TextView(this);
        arrow.setText("\u203A");
        arrow.setTextColor(getColor(R.color.text_dim));
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        arrow.setPadding(dp(6), 0, 0, 0);
        row.addView(arrow);

        TypedValue tv = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
            row.setBackgroundResource(tv.resourceId);
        }
        row.setOnClickListener(v -> openAppSettings(r.pkg));

        appsList.addView(row);
        addDivider();
    }

    private void openAppSettings(String pkg) {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", pkg, null));
            startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(this, R.string.open_settings_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void addSystemRow(long systemKb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));

        TextView label = new TextView(this);
        label.setText(R.string.monitor_system);
        label.setTextColor(getColor(R.color.text_dim));
        label.setTypeface(Typefaces.sans(this, 500));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        row.addView(label, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView mem = new TextView(this);
        mem.setText(formatMem(systemKb));
        mem.setTextColor(getColor(R.color.text_dim));
        mem.setTypeface(Typefaces.sans(this, 600));
        mem.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mem.setGravity(Gravity.END);
        row.addView(mem);

        appsList.addView(row);
        addDivider();
    }

    private void addDivider() {
        View divider = new View(this);
        divider.setBackgroundColor(getColor(R.color.divider));
        appsList.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
    }

    private void showListMessage(int res) {
        appsList.removeAllViews();
        TextView empty = new TextView(this);
        empty.setText(res);
        empty.setTextColor(getColor(R.color.text_dim));
        empty.setTypeface(Typefaces.sans(this, 400));
        empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        empty.setPadding(0, dp(18), 0, dp(18));
        appsList.addView(empty);
        lastAppsSig = null;
    }

    private String formatMem(long kb) {
        double mb = kb / 1024.0;
        if (mb >= 1024.0) {
            return String.format(Locale.getDefault(), "%.2f %s",
                    mb / 1024.0, getString(R.string.unit_gb));
        }
        if (mb >= 1.0) {
            return String.format(Locale.getDefault(), "%.0f %s",
                    mb, getString(R.string.unit_mb));
        }
        return kb + " " + getString(R.string.unit_kb);
    }

    private String timeNow() {
        return new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
