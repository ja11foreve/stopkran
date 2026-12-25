package app.stopkran;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.widget.Toast;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Internal receiver for the widget click; not exported so other apps cannot trigger a stop. */
public class StopWidgetActionReceiver extends BroadcastReceiver {

    public static final String ACTION_STOP = "app.stopkran.action.WIDGET_STOP";
    private static final long STATE_MS = 4000L;
    private static volatile long stateGeneration;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_STOP.equals(intent.getAction())) return;
        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();
        final long generation = ++stateGeneration;
        vibrate(app);
        try {
            StopEngine engine = StopEngine.get(app);
            if (!engine.isAlive() || !engine.hasPermission()) {
                Toast.makeText(app, R.string.widget_need_shizuku, Toast.LENGTH_LONG).show();
                showStateAndRestore(app, pending, generation,
                        "!", app.getString(R.string.widget_no_shizuku_label));
                return;
            }
            SharedPreferences prefs = app.getSharedPreferences("stopkran", Context.MODE_PRIVATE);
            Set<String> exceptions = new HashSet<>(
                    prefs.getStringSet("exceptions", Collections.<String>emptySet()));
            String[] targets = TargetBuilder.targets(app, exceptions);
            engine.stop(targets, (ok, raw, stopped) -> {
                int n = stopped == null ? 0 : stopped.length;
                String text = ok
                        ? app.getResources().getQuantityString(R.plurals.toast_stopped, n, n)
                        : app.getString(R.string.toast_error, raw);
                Toast.makeText(app, text, Toast.LENGTH_SHORT).show();
                if (ok) {
                    showStateAndRestore(app, pending, generation,
                            String.valueOf(n), app.getString(R.string.widget_done_label));
                } else {
                    showStateAndRestore(app, pending, generation,
                            "!", app.getString(R.string.widget_error_label));
                }
            });
        } catch (Throwable t) {
            try {
                Toast.makeText(app, app.getString(R.string.toast_error, t.getMessage()),
                        Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {}
            showStateAndRestore(app, pending, generation,
                    "!", app.getString(R.string.widget_error_label));
        }
    }

    private static void showStateAndRestore(final Context app, final PendingResult pending,
                                            final long generation, String big, String small) {
        StopWidgetProvider.showResult(app, big, small);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (generation == stateGeneration) {
                StopWidgetProvider.restore(app);
            }
            finish(pending);
        }, STATE_MS);
    }

    private static void vibrate(Context app) {
        try {
            Vibrator v;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                VibratorManager vm = (VibratorManager) app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                v = vm == null ? null : vm.getDefaultVibrator();
            } else {
                v = (Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (v != null && v.hasVibrator()) {
                v.vibrate(VibrationEffect.createOneShot(30L, VibrationEffect.DEFAULT_AMPLITUDE));
            }
        } catch (Throwable ignored) {}
    }

    private static void finish(PendingResult pending) {
        if (pending != null) {
            try {
                pending.finish();
            } catch (Throwable ignored) {}
        }
    }
}
