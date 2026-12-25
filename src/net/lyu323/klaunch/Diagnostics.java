package net.lyu323.klaunch;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * 只读诊断：硬件 sysfs 节点与自身签名自检。
 *
 * 安全边界：本类只做 /sys、/proc 的读取与自身 APK 签名读取；
 * 不写任何文件、不执行命令、不联网、不使用反射、不加载外部代码。
 */
public final class Diagnostics {

    private Diagnostics() {}

    /** 硬件只读快照：全部来自 sysfs，不申请任何权限。 */
    public static String hardware() {
        List<String> out = new ArrayList<>();
        out.add("内核驱动: " + kernelDriver());
        out.add("CPU 频率: " + cpuFreqMhz());
        out.add("CPU policy 数: " + countDir("/sys/devices/system/cpu/cpufreq", "policy"));
        out.add("GPU 频率: " + gpuFreqMhz());
        out.add("thermal zone 数: " + countDir("/sys/class/thermal", "thermal_zone"));
        out.add("CPU 温度: " + thermalByType("cpu", "soc", "tsens", "mtk"));
        out.add("GPU 温度: " + thermalByType("gpu", "g3d", "kgsl"));
        out.add("电池温度: " + batteryTemp());
        out.add("电池功率: " + batteryPowerW());
        out.add("充电状态: " + firstOf("/sys/class/power_supply/battery/status"));
        out.add("可用内存: " + meminfo("MemAvailable"));
        out.add("负载(1m): " + firstLine("/proc/loadavg"));
        return String.join("\n", out);
    }

    /** 只读 /proc/modules：判断 kernelsu 内核驱动是否已加载（Live）。 */
    private static String kernelDriver() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/modules"))) {
            String l;
            while ((l = r.readLine()) != null) {
                String name = l.split("\\s+")[0];
                if (name.equals("kernelsu") || name.startsWith("kernelsu_")) {
                    return "已加载 · " + name + " (Live)";
                }
            }
            return "未加载（需匹配 KMI 的 kernelsu.ko）";
        } catch (Exception ignored) { return "无法读取 /proc/modules"; }
    }

    private static String cpuFreqMhz() {
        long best = 0;
        for (int i = 0; i < 12; i++) {
            long v = num(firstOf(
                    "/sys/devices/system/cpu/cpu" + i + "/cpufreq/scaling_cur_freq",
                    "/sys/devices/system/cpu/cpufreq/policy" + i + "/scaling_cur_freq"));
            if (v > best) best = v;
        }
        if (best <= 0) return "—";
        // 节点单位通常为 kHz
        return String.format("%.2f GHz", best / 1_000_000.0);
    }

    private static String gpuFreqMhz() {
        long best = 0;
        String[] paths = {
                "/sys/class/kgsl/kgsl-3d0/gpuclk",
                "/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq",
                "/sys/class/devfreq/gpufreq/cur_freq",
                "/sys/class/devfreq/mali/cur_freq",
                "/sys/class/devfreq/13000000.mali/cur_freq",
        };
        for (String p : paths) {
            long v = num(firstOf(p));
            if (v <= 0) continue;
            if (v < 100_000) v *= 1000;          // MHz → Hz 推测
            best = Math.max(best, v);
        }
        if (best <= 0) return "—";
        return (best / 1_000_000) + " MHz";
    }

    /** 按 thermal_zone type 关键字取温度；读不到则用全部 zone 峰值兜底。 */
    private static String thermalByType(String... keys) {
        float peak = -1f;
        float all = -1f;
        File dir = new File("/sys/class/thermal");
        File[] zones = dir.listFiles();
        if (zones == null) return "—";
        for (File z : zones) {
            if (!z.getName().startsWith("thermal_zone")) continue;
            String type = firstLine(z.getAbsolutePath() + "/type");
            float t = tempC(num(firstOf(z.getAbsolutePath() + "/temp")));
            if (t < 0) continue;
            all = Math.max(all, t);
            for (String k : keys) if (type.toLowerCase().contains(k)) peak = Math.max(peak, t);
        }
        float v = peak >= 0 ? peak : all;
        return v < 0 ? "—" : String.format("%.1f°C", v);
    }

    private static float tempC(long raw) {
        if (raw <= 0) return -1f;
        if (raw > 100_000) return (float) (raw / 1000.0);   // 毫度
        if (raw > 1000) return (float) (raw / 10.0);        // 0.1°C
        return (float) raw;
    }

    private static String batteryTemp() {
        long v = num(firstOf("/sys/class/power_supply/battery/temp",
                "/sys/class/power_supply/battery/batt_temp"));
        return v <= 0 ? "—" : String.format("%.1f°C", v / 10.0);
    }

    private static String batteryPowerW() {
        long ua = num(firstOf("/sys/class/power_supply/battery/current_now"));
        long uv = num(firstOf("/sys/class/power_supply/battery/voltage_now"));
        if (ua == 0 || uv == 0) return "—";
        return String.format("%.2f W", Math.abs(ua * uv) / 1e9);
    }

    private static String meminfo(String key) {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/meminfo"))) {
            String l;
            while ((l = r.readLine()) != null) {
                if (l.startsWith(key)) return l.split("\\s+")[1] + " kB";
            }
        } catch (Exception ignored) { }
        return "—";
    }

    private static int countDir(String path, String prefix) {
        File[] fs = new File(path).listFiles();
        if (fs == null) return 0;
        int n = 0;
        for (File f : fs) if (f.getName().startsWith(prefix)) n++;
        return n;
    }

    private static long num(String s) {
        try { return Long.parseLong(s.replaceAll("[^0-9-]", "")); }
        catch (Exception e) { return 0; }
    }

    private static String firstOf(String... paths) {
        for (String p : paths) {
            String s = firstLine(p);
            if (!s.isEmpty()) return s;
        }
        return "";
    }

    private static String firstLine(String path) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            String s = r.readLine();
            return s == null ? "" : s.trim();
        } catch (Exception ignored) { return ""; }
    }

    /** 自身 APK 签名证书 SHA-256；读取自身包信息不需要任何权限。 */
    public static String selfSignature(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(),
                    PackageManager.GET_SIGNING_CERTIFICATES);
            SigningInfo si = pi.signingInfo;
            if (si == null) return "无法读取（系统版本过低）";
            Signature[] sigs = si.getApkContentsSigners();
            if (sigs == null || sigs.length == 0) return "无签名者";
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            StringBuilder sb = new StringBuilder();
            for (Signature s : sigs) {
                for (byte b : md.digest(s.toByteArray())) sb.append(String.format("%02x", b));
                sb.append('\n');
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return "读取失败：" + e.getMessage();
        }
    }

    /** 列出自身申请的权限，用于「零权限」自检。 */
    public static String selfPermissions(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(),
                    PackageManager.GET_PERMISSIONS);
            String[] p = pi.requestedPermissions;
            return p == null || p.length == 0 ? "无（零权限）" : String.join(" / ", p);
        } catch (Exception e) {
            return "读取失败：" + e.getMessage();
        }
    }
}
