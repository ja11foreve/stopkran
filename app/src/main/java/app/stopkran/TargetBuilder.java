package app.stopkran;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Builds the list of apps we may stop and the permanently protected packages. */
public final class TargetBuilder {

    public static final class Entry {
        public final String pkg;
        public final String label;
        public final Drawable icon;

        Entry(String pkg, String label, Drawable icon) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
        }
    }

    private static final String[] HARD_PROTECTED = {
            "android",
            "app.stopkran",
            "moe.shizuku.privileged.api",
            "com.android.systemui",
            "com.android.settings",
            "com.android.phone",
            "com.android.launcher",
            "com.android.bluetooth",
            "com.android.nfc",
            "com.android.networkstack",
            "com.android.networkstack.process",
            "com.android.providers.telephony",
            "com.android.providers.settings",
            "com.android.providers.contacts",
            "com.android.providers.media.module",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.google.android.apps.messaging",
            "com.google.android.tts",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.coloros.alarmclock",
            "com.android.deskclock",
            "com.oplus.subsys",
            "com.oplus.exsystemservice",
            "com.oplus.notificationmanager",
            "com.oplus.wirelesssettings",
            "com.oplus.securitypermission",
            "com.oplus.securityguard",
            "com.oplus.safecenter"
    };

    /** Running OPPO leftovers that are not launchable but are worth stopping too. */
    private static final String[] EXTRA_JUNK = {
            "com.heytap.htms",
            "com.heytap.market",
            "com.nearme.instant.platform",
            "com.oplus.pantanal.ums",
            "com.oplus.cosa"
    };

    private TargetBuilder() {}

    public static Set<String> protectedPackages(Context ctx) {
        Set<String> out = new HashSet<>(Arrays.asList(HARD_PROTECTED));
        try {
            InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                for (InputMethodInfo imi : imm.getEnabledInputMethodList()) {
                    out.add(imi.getPackageName());
                }
            }
        } catch (Throwable ignored) {}
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null) {
                out.add(ri.activityInfo.packageName);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static List<Entry> launchableApps(Context ctx) {
        Set<String> prot = protectedPackages(ctx);
        PackageManager pm = ctx.getPackageManager();
        Intent intent = new Intent(Intent.ACTION_MAIN, null);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> ris;
        try {
            ris = pm.queryIntentActivities(intent, 0);
        } catch (Throwable t) {
            ris = Collections.emptyList();
        }
        List<Entry> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : ris) {
            if (ri == null || ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg == null || prot.contains(pkg) || !seen.add(pkg)) continue;
            CharSequence cs;
            Drawable icon;
            try {
                cs = ri.loadLabel(pm);
            } catch (Throwable t) {
                cs = pkg;
            }
            try {
                icon = ri.loadIcon(pm);
            } catch (Throwable t) {
                icon = null;
            }
            String label = cs == null ? pkg : cs.toString().trim();
            if (label.isEmpty()) label = pkg;
            out.add(new Entry(pkg, label, icon));
        }
        final Collator collator = Collator.getInstance(new Locale("ru", "UA"));
        Collections.sort(out, (a, b) -> collator.compare(a.label, b.label));
        return out;
    }

    public static String[] targets(Context ctx, Set<String> exceptions) {
        Set<String> prot = protectedPackages(ctx);
        List<String> out = new ArrayList<>();
        for (Entry e : launchableApps(ctx)) {
            if (prot.contains(e.pkg)) continue;
            if (exceptions != null && exceptions.contains(e.pkg)) continue;
            out.add(e.pkg);
        }
        for (String junk : EXTRA_JUNK) {
            if (prot.contains(junk)) continue;
            if (exceptions != null && exceptions.contains(junk)) continue;
            if (!out.contains(junk)) out.add(junk);
        }
        return out.toArray(new String[0]);
    }
}
