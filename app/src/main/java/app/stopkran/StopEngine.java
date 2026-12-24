package app.stopkran;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

import rikka.shizuku.Shizuku;

/** Client side: checks Shizuku and runs IStopService in a shell-UID user service. */
public final class StopEngine {

    public interface Callback {
        void done(boolean ok, String raw, String[] stopped);
    }

    private static final String TAG = "StopKran";
    private static volatile StopEngine instance;

    public static StopEngine get(Context ctx) {
        if (instance == null) {
            synchronized (StopEngine.class) {
                if (instance == null) instance = new StopEngine(ctx.getApplicationContext());
            }
        }
        return instance;
    }

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Shizuku.UserServiceArgs args;
    private IStopService service;
    private boolean binding;
    private String[] pendingPackages;
    private Callback pendingCb;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            Log.i(TAG, "user service connected: " + name);
            boolean ok = binder != null && binder.pingBinder();
            IStopService s = ok ? IStopService.Stub.asInterface(binder) : null;
            if (s == null) {
                failPending(app.getString(R.string.service_bind_failed));
                return;
            }
            service = s;
            String[] pkgs = pendingPackages;
            Callback cb = pendingCb;
            pendingPackages = null;
            pendingCb = null;
            if (pkgs == null || cb == null) {
                unbind();
                return;
            }
            execute(pkgs, cb);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            Log.w(TAG, "user service disconnected: " + name);
            service = null;
            binding = false;
            if (pendingCb != null) {
                failPending(app.getString(R.string.service_disconnected));
            }
        }
    };

    private StopEngine(Context app) {
        this.app = app;
        args = new Shizuku.UserServiceArgs(
                new ComponentName(BuildConfig.APPLICATION_ID, StopService.class.getName()))
                .daemon(false)
                .processNameSuffix("stop")
                .debuggable(BuildConfig.DEBUG)
                .version(BuildConfig.VERSION_CODE);
    }

    public boolean isAlive() {
        try {
            return Shizuku.pingBinder() && Shizuku.getVersion() >= 11;
        } catch (Throwable t) {
            return false;
        }
    }

    public boolean hasPermission() {
        try {
            return isAlive() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public int shizukuVersion() {
        try {
            return isAlive() ? Shizuku.getVersion() : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    public void stop(String[] packages, Callback cb) {
        if (!hasPermission()) {
            main.post(() -> cb.done(false, app.getString(R.string.shizuku_no_permission), null));
            return;
        }
        if (binding || pendingCb != null) {
            main.post(() -> cb.done(false, app.getString(R.string.busy), null));
            return;
        }
        if (service != null) {
            execute(packages, cb);
            return;
        }
        pendingPackages = packages;
        pendingCb = cb;
        binding = true;
        try {
            Shizuku.bindUserService(args, connection);
        } catch (Throwable t) {
            Log.e(TAG, "bindUserService failed", t);
            pendingPackages = null;
            pendingCb = null;
            binding = false;
            main.post(() -> cb.done(false, app.getString(R.string.error_bind,
                    String.valueOf(t.getMessage())), null));
        }
    }

    private void execute(String[] packages, Callback cb) {
        final IStopService s = service;
        if (s == null) {
            main.post(() -> cb.done(false, app.getString(R.string.service_unavailable), null));
            return;
        }
        new Thread(() -> {
            String res;
            try {
                res = s.stopPackages(packages, 0);
            } catch (Throwable t) {
                res = "ERR|" + t.getClass().getSimpleName() + ": " + t.getMessage();
            }
            Log.i(TAG, "stop result: " + res);
            final String finalRes = res;
            main.post(() -> {
                boolean ok = finalRes != null && finalRes.startsWith("OK|");
                cb.done(ok, finalRes, ok ? parseStopped(finalRes) : null);
                unbind();
            });
        }, "stopkran-kill").start();
    }

    private String[] parseStopped(String res) {
        try {
            String[] parts = res.split("\\|", 4);
            // OK|N|a,b,c|ERR:...
            if (parts.length < 3) return new String[0];
            int n = Integer.parseInt(parts[1]);
            if (n <= 0 || parts[2].isEmpty()) return new String[0];
            return parts[2].split(",");
        } catch (Throwable t) {
            return new String[0];
        }
    }

    private void failPending(String message) {
        Callback cb = pendingCb;
        pendingPackages = null;
        pendingCb = null;
        binding = false;
        service = null;
        if (cb != null) main.post(() -> cb.done(false, message, null));
        unbind();
    }

    private void unbind() {
        service = null;
        binding = false;
        try {
            Shizuku.unbindUserService(args, connection, true);
        } catch (Throwable ignored) {}
    }
}
