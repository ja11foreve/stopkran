package app.stopkran;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {

    private static final int REQ_PERM = 42;
    private static final String PREFS = "stopkran";
    private static final String KEY_EXC = "exceptions";
    private static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";
    private static final String SHIZUKU_URL =
            "https://github.com/rushiranpise/Shizuku-Next/releases/latest";

    private TextView statusLine;
    private TextView resultLine;
    private TextView memoryLine;
    private Button stopButton;
    private EditText searchInput;
    private LinearLayout appList;

    private SharedPreferences prefs;
    private final Set<String> exceptions = new HashSet<>();
    private final Map<String, Long> appMemKb = new HashMap<>();
    private List<TargetBuilder.Entry> allApps = Collections.emptyList();
    private StopEngine engine;
    private boolean askedPermission = false;
    private boolean pendingStop = false;
    private boolean running = false;

    private final Shizuku.OnBinderReceivedListener binderListener = () -> runOnUiThread(() -> {
        updateStatus();
        maybeAskPermission();
        refreshUsage();
    });

    private final Shizuku.OnBinderDeadListener deadListener = () -> runOnUiThread(() -> {
        updateStatus();
        refreshUsage();
    });

    private final Shizuku.OnRequestPermissionResultListener permListener = (code, result) -> {
        if (code != REQ_PERM) return;
        runOnUiThread(() -> {
            updateStatus();
            if (result == PackageManager.PERMISSION_GRANTED) {
                if (pendingStop) {
                    pendingStop = false;
                    runStop();
                } else {
                    refreshUsage();
                }
            } else {
                pendingStop = false;
                resultLine.setText(R.string.error_permission_denied);
            }
        });
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        applyWindowStyle();

        statusLine = findViewById(R.id.statusLine);
        resultLine = findViewById(R.id.resultLine);
        memoryLine = findViewById(R.id.memoryLine);
        stopButton = findViewById(R.id.stopButton);
        searchInput = findViewById(R.id.searchInput);
        appList = findViewById(R.id.appList);

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        exceptions.addAll(prefs.getStringSet(KEY_EXC, Collections.<String>emptySet()));
        engine = StopEngine.get(this);

        stopButton.setOnClickListener(v -> onStopClicked());
        findViewById(R.id.helpLink).setOnClickListener(v -> showHelp());
        findViewById(R.id.monitorLink).setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, MonitorActivity.class)));

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                renderList(s == null ? "" : s.toString());
            }
        });

        allApps = TargetBuilder.launchableApps(this);
        renderList("");
        updateMemoryLine();
        updateStatus();

        Shizuku.addBinderReceivedListenerSticky(binderListener);
        Shizuku.addBinderDeadListener(deadListener);
        Shizuku.addRequestPermissionResultListener(permListener);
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

    @Override
    protected void onResume() {
        super.onResume();
        updateStatus();
        updateMemoryLine();
        maybeAskPermission();
        refreshUsage();
    }

    private void refreshUsage() {
        if (!engine.isAlive() || !engine.hasPermission()) {
            if (!appMemKb.isEmpty()) {
                appMemKb.clear();
                renderList(searchInput == null ? "" : searchInput.getText().toString());
            }
            return;
        }
        engine.snapshot((ok, raw) -> {
            if (!ok) return;
            MonitorData d = MonitorData.parse(raw);
            if (d == null) return;
            appMemKb.clear();
            appMemKb.putAll(d.byPackageKb());
            if (searchInput != null) renderList(searchInput.getText().toString());
        }, false);
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(binderListener);
        Shizuku.removeBinderDeadListener(deadListener);
        Shizuku.removeRequestPermissionResultListener(permListener);
        super.onDestroy();
    }

    private boolean isShizukuInstalled() {
        try {
            getPackageManager().getPackageInfo(SHIZUKU_PKG, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void maybeAskPermission() {
        if (askedPermission || !isShizukuInstalled() || !engine.isAlive() || engine.hasPermission()) return;
        askedPermission = true;
        requestShizukuPermission();
    }

    private void requestShizukuPermission() {
        try {
            Shizuku.requestPermission(REQ_PERM);
        } catch (Throwable t) {
            pendingStop = false;
            resultLine.setText(getString(R.string.error_permission_request, t.getMessage()));
        }
    }

    private void updateStatus() {
        if (!isShizukuInstalled()) {
            statusLine.setText(R.string.status_not_installed);
            statusLine.setOnClickListener(v -> openUrl(SHIZUKU_URL));
        } else if (!engine.isAlive()) {
            statusLine.setText(R.string.status_not_running);
            statusLine.setOnClickListener(v -> openShizuku());
        } else if (!engine.hasPermission()) {
            statusLine.setText(R.string.status_no_permission);
            statusLine.setOnClickListener(v -> {
                pendingStop = true;
                requestShizukuPermission();
            });
        } else {
            statusLine.setText(R.string.status_granted);
            statusLine.setOnClickListener(null);
        }
    }

    private void onStopClicked() {
        if (!isShizukuInstalled()) {
            resultLine.setText(R.string.status_not_installed);
            openUrl(SHIZUKU_URL);
            return;
        }
        if (!engine.isAlive()) {
            resultLine.setText(R.string.error_shizuku_not_running);
            openShizuku();
            return;
        }
        if (!engine.hasPermission()) {
            pendingStop = true;
            requestShizukuPermission();
            return;
        }
        runStop();
    }

    private void runStop() {
        if (running) return;
        running = true;
        pendingStop = false;
        final String[] targets = TargetBuilder.targets(this, exceptions);
        final long before = availMem(this);

        stopButton.setEnabled(false);
        stopButton.setAlpha(0.6f);
        stopButton.setText(R.string.stopping);
        resultLine.setText("");

        engine.stop(targets, (ok, raw, stopped) -> runOnUiThread(() -> {
            running = false;
            stopButton.setEnabled(true);
            stopButton.setAlpha(1f);
            stopButton.setText(R.string.stop_all);

            long after = availMem(this);
            int freedMb = (int) Math.max(0L, (after - before) / 1048576L);
            updateMemoryLine();
            updateStatus();

            if (ok) {
                int n = stopped == null ? 0 : stopped.length;
                if (n == 0) {
                    resultLine.setText(R.string.nothing_to_stop);
                } else {
                    resultLine.setText(getResources().getQuantityString(
                            R.plurals.result_stopped, n, n, freedMb));
                }
            } else {
                resultLine.setText(getString(R.string.error_shizuku, raw));
            }
            refreshUsage();
        }));
    }

    private void showHelp() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.help_title)
                .setMessage(R.string.help_body)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void openShizuku() {
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(SHIZUKU_PKG);
            if (intent != null) {
                startActivity(intent);
            } else {
                openUrl(SHIZUKU_URL);
            }
        } catch (Throwable t) {
            resultLine.setText(getString(R.string.error_permission_request, t.getMessage()));
        }
    }

    private void openUrl(String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            resultLine.setText(R.string.browser_missing);
        } catch (Throwable t) {
            resultLine.setText(getString(R.string.error_permission_request, t.getMessage()));
        }
    }

    private void renderList(String query) {
        appList.removeAllViews();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        int shown = 0;
        for (TargetBuilder.Entry e : allApps) {
            if (!q.isEmpty()) {
                String label = e.label.toLowerCase(Locale.ROOT);
                if (!label.contains(q) && !e.pkg.toLowerCase(Locale.ROOT).contains(q)) continue;
            }
            addRow(e);
            shown++;
        }
        if (shown == 0) {
            TextView empty = new TextView(this);
            empty.setText(R.string.empty_search);
            empty.setTextColor(getColor(R.color.text_dim));
            empty.setTypeface(Typefaces.sans(this, 400));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            empty.setPadding(0, dp(18), 0, dp(18));
            appList.addView(empty);
        }
    }

    private void addRow(TargetBuilder.Entry e) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));

        ImageView icon = new ImageView(this);
        int iconSize = dp(38);
        row.addView(icon, new LinearLayout.LayoutParams(iconSize, iconSize));
        if (e.icon != null) icon.setImageDrawable(e.icon);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginStart(dp(12));
        lp.setMarginEnd(dp(8));

        TextView label = new TextView(this);
        label.setText(e.label);
        label.setTextColor(getColor(R.color.text));
        label.setTypeface(Typefaces.sans(this, 500));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(label);

        TextView usage = new TextView(this);
        Long kb = appMemKb.get(e.pkg);
        if (kb != null && kb > 0) {
            long mb = Math.max(1L, Math.round(kb / 1024.0));
            usage.setText(getString(R.string.usage_running, mb));
            usage.setTextColor(getColor(R.color.accent));
        } else {
            usage.setText(R.string.usage_idle);
            usage.setTextColor(getColor(R.color.text_dim));
        }
        usage.setTypeface(Typefaces.sans(this, 500));
        usage.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        usage.setPadding(0, dp(2), 0, 0);
        textCol.addView(usage);
        row.addView(textCol, lp);

        CheckBox cb = new CheckBox(this);
        cb.setChecked(exceptions.contains(e.pkg));
        cb.setButtonTintList(ColorStateList.valueOf(getColor(R.color.accent)));
        cb.setContentDescription(getString(R.string.do_not_stop_cd, e.label));
        cb.setOnCheckedChangeListener((buttonView, isChecked) -> setException(e.pkg, isChecked));
        cb.setOnLongClickListener(v -> {
            openAppSettings(e.pkg);
            return true;
        });
        row.addView(cb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        row.setOnClickListener(v -> cb.toggle());
        row.setOnLongClickListener(v -> {
            openAppSettings(e.pkg);
            return true;
        });
        appList.addView(row);

        View divider = new View(this);
        divider.setBackgroundColor(getColor(R.color.divider));
        appList.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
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

    private void setException(String pkg, boolean keep) {
        boolean changed = keep ? exceptions.add(pkg) : exceptions.remove(pkg);
        if (!changed) return;
        prefs.edit().putStringSet(KEY_EXC, new HashSet<>(exceptions)).apply();
    }

    private void updateMemoryLine() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (am == null) return;
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        memoryLine.setText(getString(R.string.memory_line,
                mi.availMem / 1073741824.0, mi.totalMem / 1073741824.0));
    }

    private static long availMem(ActivityManager am) {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return mi.availMem;
    }

    private long availMem(Activity ctx) {
        ActivityManager am = (ActivityManager) ctx.getSystemService(ACTIVITY_SERVICE);
        return am == null ? 0L : availMem(am);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
