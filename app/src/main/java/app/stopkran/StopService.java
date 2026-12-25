package app.stopkran;

import android.content.Context;
import android.os.IBinder;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs inside Shizuku's user-service process with the shell UID (2000).
 * There are no non-SDK API restrictions here, so we call
 * IActivityManager.forceStopPackage directly through the activity binder.
 */
public class StopService extends IStopService.Stub {

    public StopService() {}

    @SuppressWarnings("unused")
    public StopService(Context context) {}

    @Override
    public void destroy() {
        System.exit(0);
    }

    @Override
    public String uid() {
        return "pid=" + android.os.Process.myPid() + " uid=" + android.os.Process.myUid();
    }

    @Override
    public String stopPackages(String[] packages, int userId) {
        if (packages == null || packages.length == 0) return "OK|0|";
        try {
            Set<String> running = runningPackages();
            Object am = activityManager();
            Class<?> iam = Class.forName("android.app.IActivityManager");
            Method forceStop = iam.getMethod("forceStopPackage", String.class, int.class);

            List<String> stopped = new ArrayList<>();
            List<String> errors = new ArrayList<>();
            for (String pkg : packages) {
                if (pkg == null || pkg.isEmpty()) continue;
                if (!running.contains(pkg)) continue;
                try {
                    forceStop.invoke(am, pkg, userId);
                    stopped.add(pkg);
                } catch (Throwable t) {
                    if (stopWithAm(pkg, userId)) stopped.add(pkg);
                    else errors.add(pkg);
                }
            }
            StringBuilder sb = new StringBuilder("OK|").append(stopped.size()).append('|');
            sb.append(String.join(",", stopped));
            if (!errors.isEmpty()) {
                sb.append("|ERR:").append(String.join(",", errors));
            }
            return sb.toString();
        } catch (Throwable t) {
            return "ERR|" + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    @Override
    public String snapshot() {
        try {
            long[] mem = readMeminfo();
            StringBuilder sb = new StringBuilder("OK\n");
            sb.append("MEM|").append(mem[0]).append('|').append(mem[1]).append('|')
                    .append(mem[2]).append('|').append(mem[3]).append('\n');
            try {
                for (MonitorData.Proc p : readRssByProcess()) {
                    sb.append("RSS|").append(p.rssKb).append('|').append(p.name).append('\n');
                }
            } catch (Throwable ignored) {
                // Memory summary is still useful if process output is unavailable.
            }
            return sb.toString();
        } catch (Throwable t) {
            return "ERR|" + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    private long[] readMeminfo() throws Exception {
        long total = 0, avail = 0, swapTotal = 0, swapFree = 0;
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/meminfo"))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] p = line.trim().split("\\s+");
                if (p.length < 2) continue;
                long v;
                try {
                    v = Long.parseLong(p[1]);
                } catch (NumberFormatException e) {
                    continue;
                }
                switch (p[0]) {
                    case "MemTotal:": total = v; break;
                    case "MemAvailable:": avail = v; break;
                    case "SwapTotal:": swapTotal = v; break;
                    case "SwapFree:": swapFree = v; break;
                }
            }
        }
        return new long[]{total, avail, swapTotal, swapFree};
    }

    private List<MonitorData.Proc> readRssByProcess() throws Exception {
        List<MonitorData.Proc> out = new ArrayList<>();
        Process p = new ProcessBuilder("/system/bin/sh", "-c", "ps -A -o PID,NAME,RSS")
                .redirectErrorStream(true)
                .start();
        Pattern pat = Pattern.compile("^\\s*\\d+\\s+(.+?)\\s+(\\d+)\\s*$");
        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.trim().startsWith("PID")) continue;
                Matcher m = pat.matcher(line);
                if (m.find()) {
                    try {
                        long kb = Long.parseLong(m.group(2));
                        if (kb > 0) out.add(new MonitorData.Proc(m.group(1).trim(), kb));
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        p.waitFor();
        return out;
    }

    private Object activityManager() throws Exception {
        Class<?> sm = Class.forName("android.os.ServiceManager");
        IBinder binder = (IBinder) sm.getMethod("getService", String.class).invoke(null, "activity");
        Class<?> stub = Class.forName("android.app.IActivityManager$Stub");
        return stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
    }

    private Set<String> runningPackages() {
        Set<String> out = new HashSet<>();
        // ps as shell UID sees every process on the device.
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"/system/bin/sh", "-c", "ps -A -o NAME"});
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.equals("NAME")) continue;
                int c = line.indexOf(':');
                out.add(c > 0 ? line.substring(0, c) : line);
            }
            br.close();
            p.waitFor();
        } catch (Throwable ignored) {}
        // Also ask ActivityManager, just in case ps format changes.
        try {
            Object am = activityManager();
            Object list = Class.forName("android.app.IActivityManager")
                    .getMethod("getRunningAppProcesses").invoke(am);
            if (list instanceof List) {
                for (Object o : (List<?>) list) {
                    String name = ((android.app.ActivityManager.RunningAppProcessInfo) o).processName;
                    if (name == null) continue;
                    int c = name.indexOf(':');
                    out.add(c > 0 ? name.substring(0, c) : name);
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private boolean stopWithAm(String pkg, int userId) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{
                    "/system/bin/sh", "-c",
                    "/system/bin/am force-stop --user " + userId + " " + pkg
            });
            return p.waitFor() == 0;
        } catch (Throwable t) {
            return false;
        }
    }
}
