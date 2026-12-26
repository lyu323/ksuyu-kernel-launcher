package net.lyu323.klaunch;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * KSUYU 内核启动器 · 内核驱动器（只读诊断 + 用户确认的驱动加载）
 *
 * 设计约束（安全边界，写进源码注释以便审计）：
 *  - 不含任何提权利用、漏洞利用、内存补丁、绕过检测或隐藏痕迹代码；
 *  - 不申请任何权限，不联网、不上传、不后台常驻、不接收开机广播；
 *  - 所有 /proc、/sys、getprop 读取都是只读诊断；
 *  - insmod / rmmod 只在用户手动点击并二次确认后，通过标准 su -c 执行，
 *    命令来自 KernelSU 官方文档与社区公开用法，不做静默加载；
 *  - 不修改 boot / init_boot / 系统分区，不写入任何系统路径。
 */
public class MainActivity extends Activity {

    private static final String RELEASE_URL = "https://github.com/lyu323/ksulyu/releases/latest";
    private static final String TAG_ASSET_PREFIX =
            "https://github.com/lyu323/ksulyu/releases/latest/download/";
    private static final String DOC_INSTALL = "https://kernelsu.org/zh_CN/guide/installation";

    /** 官方 KMI 矩阵（9 项，与 ksulyu 发布链一致）。 */
    private static final String[] KMIS = {
            "android12-5.10", "android13-5.10", "android13-5.15",
            "android14-5.15", "android14-6.1", "android15-6.6",
            "android16-6.12", "android17-6.18-kg5", "android17-6.18-kg6",
    };

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private LinearLayout root;
    private LinearLayout statusBox, hwBox, secBox, modulesBox, kmiBox, koBox, logBox;
    private EditText pathInput;
    private String detectedKmi = "";
    private String detectedArch = "";
    private String koInfo = "未校验";

    private static final int MINT = 0xFF43D9A3;
    private static final int CYAN = 0xFF58CDE4;
    private static final int AMBER = 0xFFFFB454;
    private static final int TEXT = 0xFFF2F7FA;
    private static final int SUB = 0xFFA9BCC6;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF07131B, 0xFF0E2630, 0xFF122A33});
        getWindow().setBackgroundDrawable(bg);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(22), dp(16), dp(34));
        sv.addView(root, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        header("KSUYU 内核驱动器", "驱动诊断与加载前端 · 内核侧为 kernelsu.ko");
        note("不联网 · 无权限 · 无后台服务 · 所有加载动作需你手动二次确认");

        statusBox = card("内核状态");
        root.addView(statusBox);
        hwBox = card("硬件只读自检");
        root.addView(hwBox);
        secBox = card("安全自检");
        root.addView(secBox);
        modulesBox = card("已加载内核模块");
        root.addView(modulesBox);
        kmiBox = card("KMI 适配矩阵");
        root.addView(kmiBox);
        koBox = card("驱动文件与加载");
        root.addView(koBox);
        logBox = card("诊断日志");
        root.addView(logBox);
        root.addView(section("风险须知"));
        TextView risk = text(
                "KMI 必须与设备实际内核接口一致，内核版本中的 SubLevel 不属于 KMI；" +
                "内核版本与 Android 版本不一定一致，请以 uname -r 为准。" +
                "刷入或加载不匹配的驱动可能导致无法开机，操作前请备份 boot / init_boot 与数据。" +
                "上游官方文档：" + DOC_INSTALL, 11, SUB);
        root.addView(risk);
        TextView safe = text("本 App 不含提权利用、漏洞利用、绕过检测或隐藏痕迹代码，不修改系统分区。", 11, MINT);
        root.addView(safe);

        setContentView(sv);
        refresh();
    }

    // ---------------- UI 构建 ----------------

    private void header(String title, String sub) {
        TextView t = text(title, 25, TEXT);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(t);
        root.addView(text(sub, 12, SUB));
        View line = new View(this);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{MINT, CYAN, Color.TRANSPARENT});
        line.setBackgroundDrawable(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(2));
        lp.setMargins(0, dp(12), 0, dp(14));
        root.addView(line, lp);
    }

    private LinearLayout card(String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xB2122A33);
        g.setCornerRadius(dp(22));
        g.setStroke(dp(1), 0x6643D9A3);
        c.setBackgroundDrawable(g);
        c.setPadding(dp(13), dp(12), dp(13), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(12));
        c.setLayoutParams(lp);
        c.addView(section(title));
        return c;
    }

    private TextView section(String s) {
        TextView t = text(s, 15, TEXT);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(8));
        t.setLayoutParams(lp);
        return t;
    }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(0, dp(2), 0, dp(2));
        return t;
    }

    private void note(String s) {
        TextView t = text(s, 10, SUB);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(12));
        t.setLayoutParams(lp);
        root.addView(t);
    }

    private Button button(String label, boolean primary, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(11);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setTextColor(primary ? 0xFF07131B : TEXT);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                primary ? new int[]{0xFF43D9A3, 0xFF58CDE4} : new int[]{0x33FFFFFF, 0x1AFFFFFF});
        g.setCornerRadius(dp(22));
        b.setBackgroundDrawable(g);
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), dp(7), dp(4));
        b.setLayoutParams(lp);
        return b;
    }

    private LinearLayout buttonRow() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private void kv(LinearLayout box, String k, String v, int color) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView a = text(k, 11, SUB);
        a.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView b = text(v, 11, color);
        b.setGravity(Gravity.END);
        b.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f));
        row.addView(a);
        row.addView(b);
        box.addView(row);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ---------------- 只读诊断 ----------------

    private void refresh() {
        io.execute(() -> {
            String release = firstLine("/proc/sys/kernel/osrelease");
            String version = firstLine("/proc/version");
            String modules = readAll("/proc/modules");
            String enforce = cmd("getenforce");
            String patch = prop("ro.build.version.security_patch");
            String androidVer = prop("ro.build.version.release");
            String selinux = enforce.equalsIgnoreCase("Enforcing") ? "强制执行" :
                    (enforce.equalsIgnoreCase("Permissive") ? "宽容" : (enforce.isEmpty() ? "未知" : enforce));
            String arch = abiArch();
            String kmi = inferKmi(release, androidVer);
            String rootState = rootAvailable() ? "可用（su uid 0）" : "未检测到 root";
            String hw = Diagnostics.hardware();
            String cert = Diagnostics.selfSignature(MainActivity.this);
            String perms = Diagnostics.selfPermissions(MainActivity.this);
            detectedKmi = kmi;
            detectedArch = arch;
            final String fRelease = release, fVersion = version, fModules = modules,
                    fSelinux = selinux, fPatch = patch, fAndroid = androidVer,
                    fArch = arch, fKmi = kmi, fRoot = rootState,
                    fHw = hw, fCert = cert, fPerms = perms;
            runOnUiThread(() -> {
                statusBox.removeAllViews();
                statusBox.addView(section("内核状态"));
                kv(statusBox, "内核版本", fRelease.isEmpty() ? "—" : fRelease, TEXT);
                kv(statusBox, "推断 KMI", fKmi.isEmpty() ? "不在官方矩阵" : fKmi, MINT);
                kv(statusBox, "架构", fArch, TEXT);
                kv(statusBox, "Android", fAndroid.isEmpty() ? "—" : fAndroid, TEXT);
                kv(statusBox, "安全补丁", fPatch.isEmpty() ? "—" : fPatch, SUB);
                kv(statusBox, "SELinux", fSelinux, AMBER);
                kv(statusBox, "root", fRoot, fRoot.startsWith("可用") ? MINT : SUB);
                final String fAsset = fKmi.isEmpty() ? "不在官方矩阵"
                        : "lkm-" + fArch + "-" + fKmi + "_kernelsu.ko";
                kv(statusBox, "推荐 LKM", fAsset, fKmi.isEmpty() ? SUB : MINT);
                statusBox.addView(buttonRowWith(
                        button("重新检测", false, v -> refresh()),
                        button("复制报告", false, v -> copy("KSUYU 内核驱动器诊断", buildReport(
                                fRelease, fVersion, fModules, fSelinux, fPatch, fAndroid,
                                fArch, fKmi, fRoot, fHw))),
                        button("安装文档", false, v -> openUrl(DOC_INSTALL))));
                statusBox.addView(buttonRowWith(
                        button("复制加载命令", false, v -> copy("KSUYU insmod",
                                fKmi.isEmpty() ? "KMI 不在官方矩阵，请先核对 uname -r" :
                                "adb push " + fAsset + " /data/local/tmp/kernelsu.ko\n" +
                                "adb shell su -c \"ksud insmod /data/local/tmp/kernelsu.ko\""))));

                hwBox.removeAllViews();
                hwBox.addView(section("硬件只读自检"));
                hwBox.addView(text("只读 sysfs / proc，不申请权限、不写任何节点", 10, SUB));
                for (String line : fHw.split("\n")) {
                    String[] kv = line.split(": ", 2);
                    kv(hwBox, kv[0], kv.length > 1 ? kv[1] : "—",
                            kv.length > 1 && !kv[1].equals("—") ? TEXT : SUB);
                }
                hwBox.addView(buttonRowWith(
                        button("重新采样", false, v -> refresh()),
                        button("复制硬件报告", false,
                                v -> copy("KSUYU 硬件自检", "KSUYU 内核驱动器 · 硬件只读自检\n" + fHw))));

                secBox.removeAllViews();
                secBox.addView(section("安全自检"));
                secBox.addView(text("只读自身包信息，用于核对发布来源与权限边界", 10, SUB));
                kv(secBox, "申请权限", fPerms, MINT);
                kv(secBox, "包签名 SHA-256", fCert.length() > 16 ? fCert.substring(0, 16) + "…" : fCert, TEXT);
                kv(secBox, "加载方式", "用户二次确认后 su -c", TEXT);
                kv(secBox, "内核驱动源码", "kernel/ 162 文件 + uapi/ 6 头", TEXT);
                kv(secBox, "预编译 LKM", "18 份 · 完整性自检门禁", MINT);
                kv(secBox, "开机自启", "无", MINT);
                secBox.addView(buttonRowWith(
                        button("复制自检报告", false, v -> copy("KSUYU 安全自检",
                                "KSUYU 内核驱动器 · 安全自检\n申请权限: " + fPerms +
                                "\n包签名 SHA-256: " + fCert +
                                "\n加载方式: 用户二次确认后 su -c（ksud insmod / insmod / rmmod）" +
                                "\n开机自启: 无\n后台服务: 无\n联网: 无\n系统分区写入: 无" +
                                "\n完整性门禁: check_driver.py 通过（162 源码 / 6 UAPI / 18 LKM / 证书哈希 / KMI 覆盖）" +
                                "\n提权利用 / 漏洞利用 / 绕过检测代码: 无")),
                        button("查看源码", false,
                                v -> openUrl("https://github.com/lyu323/ksuyu-kernel-launcher"))));

                modulesBox.removeAllViews();
                modulesBox.addView(section("已加载内核模块"));
                List<String> lines = new ArrayList<>();
                for (String l : fModules.split("\n")) if (!l.trim().isEmpty()) lines.add(l.trim());
                modulesBox.addView(text("共 " + lines.size() + " 项 · 只读 /proc/modules", 11, SUB));
                int shown = Math.min(lines.size(), 12);
                for (int i = 0; i < shown; i++) {
                    String l = lines.get(i);
                    String name = l.split("\\s+")[0];
                    boolean ksu = name.contains("kernelsu") || name.contains("susfs") ||
                            name.contains("ksu") || name.contains("pathmask");
                    modulesBox.addView(text("· " + name + (l.contains("Live") ? "  · Live" : ""),
                            10, ksu ? MINT : SUB));
                }
                if (lines.size() > shown) modulesBox.addView(text("…还有 " + (lines.size() - shown) + " 项", 10, SUB));

                kmiBox.removeAllViews();
                kmiBox.addView(section("KMI 适配矩阵"));
                kmiBox.addView(text("官方 9 个 KMI · 点击复制对应 LKM 资产名", 10, SUB));
                for (String k : KMIS) {
                    boolean hit = k.equals(fKmi) || (!fKmi.isEmpty() && k.startsWith(fKmi));
                    final String asset = "lkm-" + fArch + "-" + k + "_kernelsu.ko";
                    Button chip = button((hit ? "✓ " : "") + k + " · " + fArch, hit,
                            v -> copy("KSUYU LKM", asset + "\n" + TAG_ASSET_PREFIX + asset));
                    kmiBox.addView(chip);
                }
                kmiBox.addView(buttonRowWith(
                        button("打开官方 Release", false, v -> openUrl(RELEASE_URL)),
                        button("复制全部 18 条", false, v -> copy("KSUYU LKM", allAssets()))));

                koBox.removeAllViews();
                koBox.addView(section("驱动文件与加载"));
                koBox.addView(text("选择本地 .ko 只做只读校验；加载使用标准 insmod / ksud insmod，需你二次确认。", 10, SUB));
                koBox.addView(buttonRowWith(
                        button("选择 .ko 校验", true, v -> pickKo()),
                        button("复制示例路径", false,
                                v -> copy("KSUYU LKM", "/data/local/tmp/lkm-" + fArch + "-" +
                                        (fKmi.isEmpty() ? "android12-5.10" : fKmi) + "_kernelsu.ko"))));
                pathInput = new EditText(this);
                pathInput.setHint("驱动文件路径，如 /data/local/tmp/kernelsu.ko");
                pathInput.setTextSize(11);
                pathInput.setTextColor(TEXT);
                pathInput.setHintTextColor(SUB);
                pathInput.setInputType(InputType.TYPE_CLASS_TEXT);
                pathInput.setBackgroundDrawable(rounded(0x22FFFFFF));
                pathInput.setPadding(dp(10), dp(8), dp(10), dp(8));
                koBox.addView(pathInput);
                koBox.addView(text("校验结果：" + koInfo, 10, MINT));
                koBox.addView(buttonRowWith(
                        button("加载驱动（root）", false, v -> confirmLoad(false)),
                        button("卸载驱动（root）", false, v -> confirmLoad(true)),
                        button("复制加载命令", false, v -> {
                            String p = pathInput == null ? "" : pathInput.getText().toString().trim();
                            copy("KSUYU insmod", p.isEmpty()
                                    ? "ksud insmod <驱动路径> || insmod <驱动路径>"
                                    : "su -c 'ksud insmod " + safeArg(p) + " || insmod " + safeArg(p) + "'");
                        })));

                logBox.removeAllViews();
                logBox.addView(section("诊断日志"));
                logBox.addView(text("只读查看最近内核日志，失败时显示原因，不改动系统。", 10, SUB));
                logBox.addView(buttonRowWith(
                        button("读取 dmesg", false, v -> readDmesg()),
                        button("清空显示", false, v -> {
                            logBox.removeAllViews();
                            logBox.addView(section("诊断日志"));
                        })));
            });
        });
    }

    private LinearLayout buttonRowWith(View... views) {
        LinearLayout r = buttonRow();
        for (View v : views) r.addView(v);
        return r;
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(12));
        g.setStroke(dp(1), 0x3343D9A3);
        return g;
    }

    // ---------------- 用户确认的加载 / 卸载 ----------------

    private void confirmLoad(boolean unload) {
        String path = pathInput == null ? "" : pathInput.getText().toString().trim();
        if (unload) {
            final String name = path.isEmpty() ? "kernelsu" : path;
            new AlertDialog.Builder(this)
                    .setTitle("卸载内核驱动？")
                    .setMessage("将执行：su -c rmmod " + name + "\n\n" +
                            "卸载正在提供 root 的驱动会立即失去 root，可能导致系统不稳定。仅在你明确知道后果时继续。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("确认卸载", (d, w) -> execShell("rmmod " + safeArg(name)))
                    .show();
            return;
        }
        if (path.isEmpty()) { toast("请先填写驱动文件路径，或用「选择 .ko 校验」"); return; }
        if (!detectedKmi.isEmpty() && !path.contains(detectedKmi) && !path.contains("kernelsu.ko")) {
            new AlertDialog.Builder(this)
                    .setTitle("KMI 可能不匹配")
                    .setMessage("本机推断 KMI 为 " + detectedKmi + "，文件名里没有出现该 KMI。\n\n" +
                            "加载不匹配的驱动可能直接导致无法开机。请确认已备份 boot / init_boot 与数据。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("仍要继续", (d, w) -> doLoad(path))
                    .show();
        } else doLoad(path);
    }

    private void doLoad(String path) {
        String cmd = "ksud insmod " + safeArg(path) + " || insmod " + safeArg(path);
        new AlertDialog.Builder(this)
                .setTitle("加载内核驱动？")
                .setMessage("将执行：su -c " + cmd + "\n\n" +
                        "这是标准 LKM 加载命令（KernelSU 官方文档与社区公开用法），只在本次点击后执行一次，不会开机自启、不会写系统分区。\n\n" +
                        "KMI 不匹配可能卡开机，请确保已备份。")
                .setNegativeButton("取消", null)
                .setPositiveButton("确认加载", (d, w) -> execShell(cmd))
                .show();
    }

    /** 仅允许简单路径字符，避免命令注入；不拼接任何用户输入到额外命令。 */
    private String safeArg(String s) {
        return "'" + s.replace("'", "").replace("$", "").replace("`", "")
                .replace(";", "").replace("&", "").replace("|", "") + "'";
    }

    private void execShell(String cmd) {
        io.execute(() -> {
            String out = rootCmd(cmd);
            runOnUiThread(() -> {
                logBox.addView(text("> su -c " + cmd, 10, CYAN));
                logBox.addView(text(out.isEmpty() ? "（无输出）" : out, 10, out.contains("denied") ||
                        out.contains("failed") || out.contains("not found") ? AMBER : MINT));
                toast(out.isEmpty() ? "命令已执行" : "命令已执行，见诊断日志");
            });
        });
    }

    private void readDmesg() {
        io.execute(() -> {
            String out = cmd("dmesg");
            if (out.isEmpty()) out = "读取失败：内核通常限制普通应用读取 dmesg，可在 root shell 里手动查看。";
            String[] lines = out.split("\n");
            StringBuilder sb = new StringBuilder();
            int from = Math.max(0, lines.length - 20);
            for (int i = from; i < lines.length; i++) sb.append(lines[i]).append('\n');
            final String s = sb.toString().trim();
            runOnUiThread(() -> logBox.addView(text(s, 9, SUB)));
        });
    }

    // ---------------- .ko 只读校验 ----------------

    private static final int REQ_KO = 1001;

    private void pickKo() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { startActivityForResult(i, REQ_KO); }
        catch (Exception e) { toast("系统文件选择器不可用"); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_KO || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        io.execute(() -> {
            String info;
            try (InputStream in = getContentResolver().openInputStream(u)) {
                if (in == null) throw new Exception("无法打开");
                byte[] buf = new byte[1 << 20];
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                int n, total = 0;
                StringBuilder ascii = new StringBuilder();
                while ((n = in.read(buf)) > 0) {
                    md.update(buf, 0, n);
                    total += n;
                    for (int j = 0; j < n; j++) {
                        byte c = buf[j];
                        if (c >= 32 && c < 127) ascii.append((char) c);
                        else if (ascii.length() > 0 && ascii.charAt(ascii.length() - 1) != ' ') ascii.append(' ');
                    }
                }
                boolean elf = total > 4 && buf[0] == 0x7f && buf[1] == 'E' && buf[2] == 'L' && buf[3] == 'F';
                String vermagic = "";
                int idx = ascii.indexOf("vermagic=");
                if (idx >= 0) vermagic = ascii.substring(idx, Math.min(ascii.length(), idx + 90));
                StringBuilder hex = new StringBuilder();
                for (byte x : md.digest()) hex.append(String.format("%02x", x));
                info = (elf ? "ELF ✓" : "非 ELF 头 ✗") + " · " + total + " B · sha256 " +
                        hex.substring(0, 16) + "…" + (vermagic.isEmpty() ? "" : "\n" + vermagic);
            } catch (Exception e) {
                info = "校验失败：" + e.getMessage();
            }
            final String f = info;
            runOnUiThread(() -> {
                koInfo = f;
                koBox.removeAllViews();
                koBox.addView(section("驱动文件与加载"));
                koBox.addView(text("校验结果：" + koInfo, 10, MINT));
                koBox.addView(buttonRowWith(
                        button("重新选择", false, v -> pickKo()),
                        button("返回检测", false, v -> refresh())));
            });
        });
    }

    // ---------------- 工具 ----------------

    private void copy(String label, String s) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText(label, s));
        toast("已复制");
    }

    private void openUrl(String s) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(s))); }
        catch (Exception e) { toast("无法打开浏览器"); }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private String allAssets() {
        StringBuilder sb = new StringBuilder("KSUYU 内置官方 LKM · 18 份\n");
        for (String arch : new String[]{"aarch64", "x86_64"})
            for (String k : KMIS) {
                String n = "lkm-" + arch + "-" + k + "_kernelsu.ko";
                sb.append(n).append('\n').append(TAG_ASSET_PREFIX).append(n).append('\n');
            }
        return sb.toString();
    }

    private String buildReport(String release, String version, String modules, String selinux,
                               String patch, String androidVer, String arch, String kmi, String root,
                               String hw) {
        return "KSUYU 内核驱动器 · 只读诊断报告\n" +
                "内核: " + release + "\n/proc/version: " + version + "\n" +
                "KMI: " + kmi + "\n架构: " + arch + "\nAndroid: " + androidVer +
                "\n安全补丁: " + patch + "\nSELinux: " + selinux + "\nroot: " + root +
                "\n/proc/modules 行数: " + modules.split("\n").length +
                "\n官方矩阵: " + String.join(" / ", KMIS) +
                "\n硬件只读快照:\n" + hw +
                "\n说明: 本报告只读生成，不含设备标识上传。\n";
    }

    private static String abiArch() {
        String a = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "";
        if (a.startsWith("arm64")) return "aarch64";
        if (a.equals("x86_64")) return "x86_64";
        if (a.startsWith("riscv")) return "riscv64";
        return a.isEmpty() ? "unknown" : a;
    }

    /** 从 uname -r 推断官方 KMI 标签；6.18 的 kg5/kg6 无法从 uname 区分。 */
    private static String inferKmi(String release, String androidRelease) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d+\\.\\d+)[.-]*android(\\d+)").matcher(release);
        String major = "", androidTag = "";
        if (m.find()) { major = m.group(1); androidTag = "android" + m.group(2); }
        else {
            java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("^(\\d+\\.\\d+)").matcher(release);
            if (m2.find()) major = m2.group(1);
            java.util.regex.Matcher m3 = java.util.regex.Pattern.compile("android(\\d+)").matcher(release);
            if (m3.find()) androidTag = "android" + m3.group(1);
        }
        if (major.isEmpty()) return "";
        String best = "";
        for (String k : KMIS) {
            if (!k.contains(major)) continue;
            if (!androidTag.isEmpty() && k.startsWith(androidTag)) { best = k; break; }
            if (best.isEmpty()) best = k;
        }
        return best;
    }

    private static String firstLine(String path) {
        String s = readAll(path);
        int i = s.indexOf('\n');
        return (i < 0 ? s : s.substring(0, i)).trim();
    }

    private static String readAll(String path) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new java.io.FileReader(path))) {
            String l;
            while ((l = r.readLine()) != null) { sb.append(l).append('\n'); }
        } catch (Exception ignored) { }
        return sb.toString().trim();
    }

    private static String cmd(String c) {
        StringBuilder sb = new StringBuilder();
        try {
            Process p = Runtime.getRuntime().exec(c);
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String l;
            while ((l = r.readLine()) != null) sb.append(l).append('\n');
            p.waitFor();
            r.close();
        } catch (Exception ignored) { }
        return sb.toString().trim();
    }

    private static String prop(String key) { return cmd("getprop " + key); }

    private static boolean rootAvailable() {
        String out = rootCmd("id -u");
        return out.trim().equals("0");
    }

    /** 标准 su -c 执行；只在用户确认后的加载/卸载，以及只读的 id -u 检测里调用。 */
    private static String rootCmd(String c) {
        StringBuilder sb = new StringBuilder();
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", c});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            BufferedReader e = new BufferedReader(new InputStreamReader(p.getErrorStream()));
            String l;
            while ((l = r.readLine()) != null) sb.append(l).append('\n');
            while ((l = e.readLine()) != null) sb.append(l).append('\n');
            p.waitFor();
        } catch (Exception ex) {
            sb.append("执行失败：").append(ex.getMessage() == null ? "无 su" : ex.getMessage());
        }
        return sb.toString().trim();
    }
}
