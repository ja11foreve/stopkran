package app.stopkran;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Parsed read-only snapshot from StopService.snapshot(). */
public final class MonitorData {

    public static final class Proc {
        public final String name;
        public final long rssKb;

        Proc(String name, long rssKb) {
            this.name = name;
            this.rssKb = rssKb;
        }
    }

    public long memTotalKb;
    public long memAvailKb;
    public long swapTotalKb;
    public long swapFreeKb;
    public final List<Proc> procs = new ArrayList<>();

    private MonitorData() {}

    public static MonitorData parse(String raw) {
        if (raw == null) return null;
        String[] lines = raw.split("\n");
        if (lines.length == 0 || !"OK".equals(lines[0].trim())) return null;
        MonitorData d = new MonitorData();
        boolean hasMem = false;
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("MEM|")) {
                String[] p = line.split("\\|", -1);
                if (p.length < 5) continue;
                try {
                    d.memTotalKb = Long.parseLong(p[1]);
                    d.memAvailKb = Long.parseLong(p[2]);
                    d.swapTotalKb = Long.parseLong(p[3]);
                    d.swapFreeKb = Long.parseLong(p[4]);
                    hasMem = true;
                } catch (NumberFormatException ignored) {}
            } else if (line.startsWith("RSS|")) {
                String[] p = line.split("\\|", 3);
                if (p.length < 3) continue;
                try {
                    d.procs.add(new Proc(p[2], Long.parseLong(p[1])));
                } catch (NumberFormatException ignored) {}
            }
        }
        return hasMem ? d : null;
    }

    /** Sum RSS by base process name (the part before ':'). */
    public Map<String, Long> byPackageKb() {
        Map<String, Long> out = new HashMap<>();
        for (Proc p : procs) {
            String name = p.name;
            int c = name.indexOf(':');
            String base = c > 0 ? name.substring(0, c) : name;
            Long prev = out.get(base);
            out.put(base, (prev == null ? 0L : prev) + p.rssKb);
        }
        return out;
    }
}
