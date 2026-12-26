package com.fbi.skipad;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * 一条跳过规则（纯 Java，可独立测试）。
 * 通用规则本来覆盖所有应用；预置/自定义规则让用户能逐个开关、
 * 给某个应用加专属关键词，或在文字识别不到时用坐标兜底（默认关）。
 */
public class Rule {
    public static final int MODE_TEXT_ONLY = 0;       // 只认文字
    public static final int MODE_TEXT_THEN_COORD = 1; // 文字找不到再点坐标兜底
    public static final int MODE_COORD_ONLY = 2;      // 只点坐标

    public String pkg = "";
    public String appName = "";
    public boolean enabled = true;
    public String keywords = "";      // 自定义关键词，每行/逗号分隔，空=通用跳过词
    public int mode = MODE_TEXT_ONLY;
    public int xPercent = 92;         // 坐标兜底 X%（跳过按钮通常在右上角）
    public int yPercent = 6;          // 坐标兜底 Y%
    public int delayMs = 1500;        // 坐标兜底延迟（等开屏广告出现）
    public int windowSec = 8;         // 生效秒数，0=不限

    public Rule() {}

    public Rule(String pkg, String appName) {
        this.pkg = pkg;
        this.appName = appName;
    }

    public List<String> keywordList() {
        List<String> out = new ArrayList<>();
        if (keywords == null) return out;
        for (String part : keywords.split("[\\n,，;；]+")) {
            String t = part.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    public String modeLabel() {
        if (mode == MODE_TEXT_THEN_COORD) return "文字+坐标兜底";
        if (mode == MODE_COORD_ONLY) return "只点坐标";
        return "只认文字";
    }

    /** 钳制到安全范围，避免手输离谱数值。 */
    public void sanitize() {
        if (pkg == null) pkg = "";
        pkg = pkg.trim();
        if (appName == null || appName.trim().isEmpty()) appName = pkg;
        if (keywords == null) keywords = "";
        if (mode < 0 || mode > 2) mode = MODE_TEXT_ONLY;
        xPercent = clampPercent(xPercent);
        yPercent = clampPercent(yPercent);
        if (delayMs < 300) delayMs = 300;
        if (delayMs > 10000) delayMs = 10000;
        if (windowSec < 0) windowSec = 0;
        if (windowSec > 60) windowSec = 60;
    }

    public static int clampPercent(int p) {
        if (p < 0) return 0;
        if (p > 100) return 100;
        return p;
    }

    /** 百分比坐标换算像素，并钳制在屏幕内。 */
    public static int toPixel(int percent, int screenSize) {
        if (screenSize <= 0) return 0;
        int px = Math.round(clampPercent(percent) / 100f * screenSize);
        if (px < 0) px = 0;
        if (px > screenSize - 1) px = screenSize - 1;
        return px;
    }

    public static boolean shouldScanText(int mode) {
        return mode == MODE_TEXT_ONLY || mode == MODE_TEXT_THEN_COORD;
    }

    /** 是否该点坐标：只坐标模式直接点；兜底模式仅在文字没点成功时点。 */
    public static boolean shouldUseCoord(int mode, boolean textClicked) {
        if (mode == MODE_COORD_ONLY) return true;
        if (mode == MODE_TEXT_THEN_COORD) return !textClicked;
        return false;
    }

    // ---------- 编码/解码（SharedPreferences 存一整串） ----------

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }

    private static String dec(String s) {
        try {
            return URLDecoder.decode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    public String encode() {
        sanitize();
        return enc(pkg) + "\t" + enc(appName) + "\t" + (enabled ? "1" : "0")
                + "\t" + enc(keywords) + "\t" + mode + "\t" + xPercent + "\t" + yPercent
                + "\t" + delayMs + "\t" + windowSec;
    }

    public static Rule decode(String line) {
        if (line == null || line.trim().isEmpty()) return null;
        String[] f = line.split("\t", -1);
        if (f.length < 9) return null;
        try {
            Rule r = new Rule();
            r.pkg = dec(f[0]);
            r.appName = dec(f[1]);
            r.enabled = "1".equals(f[2]);
            r.keywords = dec(f[3]);
            r.mode = Integer.parseInt(f[4]);
            r.xPercent = Integer.parseInt(f[5]);
            r.yPercent = Integer.parseInt(f[6]);
            r.delayMs = Integer.parseInt(f[7]);
            r.windowSec = Integer.parseInt(f[8]);
            r.sanitize();
            return r.pkg.isEmpty() ? null : r;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static String encodeList(List<Rule> rules) {
        StringBuilder sb = new StringBuilder();
        for (Rule r : rules) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(r.encode());
        }
        return sb.toString();
    }

    public static List<Rule> decodeList(String raw) {
        List<Rule> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            Rule r = decode(line);
            if (r != null) out.add(r);
        }
        return out;
    }

    /**
     * 预置规则版本号：新增预置时递增，老用户升级时只合并
     * 「引入版本 > 已存版本」的预置，用户自己删掉的旧预置不复活。
     * v1 = 首批 19 条；v2 = 新增大拿物联（左下角跳过，文字+坐标兜底）。
     */
    public static final int PRESETS_VERSION = 2;

    /** 某条预置是在哪个预置版本引入的（按包名）。 */
    public static int presetIntroducedIn(String pkg) {
        if ("com.danale.video".equals(pkg)) return 2;
        return 1;
    }

    /**
     * 老用户升级合并：把引入版本大于 fromVersion、且现有规则里没有的
     * 预置追加进来；已有规则（含用户改过的）原样保留不覆盖。
     * 返回合并后的新列表（不修改入参列表本身）。
     */
    public static List<Rule> mergeNewPresets(List<Rule> existing, int fromVersion) {
        List<Rule> out = new ArrayList<>();
        java.util.Set<String> have = new java.util.HashSet<>();
        if (existing != null) {
            for (Rule r : existing) {
                out.add(r);
                if (r != null && r.pkg != null) have.add(r.pkg);
            }
        }
        for (Rule p : presets()) {
            if (presetIntroducedIn(p.pkg) > fromVersion && !have.contains(p.pkg)) {
                out.add(p);
                have.add(p.pkg);
            }
        }
        return out;
    }

    /** 预置规则：用户手机上常见带开屏广告的应用，默认启用。 */
    public static List<Rule> presets() {
        List<Rule> out = new ArrayList<>();
        out.add(new Rule("com.yoosee", "有看头"));
        out.add(new Rule("com.kuaishou.nebula", "快手极速版"));
        out.add(new Rule("com.ss.android.ugc.aweme", "抖音"));
        out.add(new Rule("com.dragon.read", "番茄免费小说"));
        out.add(new Rule("com.quark.browser", "夸克"));
        out.add(new Rule("com.baidu.netdisk", "百度网盘"));
        out.add(new Rule("com.xunmeng.pinduoduo", "拼多多"));
        out.add(new Rule("com.jingdong.app.mall", "京东"));
        out.add(new Rule("com.taobao.taobao", "淘宝"));
        out.add(new Rule("com.taobao.idlefish", "闲鱼"));
        out.add(new Rule("cn.wps.moffice_eng", "WPS Office"));
        out.add(new Rule("com.eastmoney.android.berlin", "东方财富"));
        out.add(new Rule("com.hexin.plat.android", "同花顺"));
        out.add(new Rule("com.autonavi.minimap", "高德地图"));
        out.add(new Rule("com.baidu.BaiduMap", "百度地图"));
        out.add(new Rule("com.luna.music", "汽水音乐"));
        out.add(new Rule("net.cnlot.lebi", "乐彩网"));
        out.add(new Rule("com.greenpoint.android.mc10086.activity", "中国移动"));
        out.add(new Rule("com.ct.client", "中国电信"));
        // 大拿物联：真机反馈跳过按钮在左下角，文字识别不到（疑似图片/H5 按钮），
        // 故文字优先 + 坐标兜底左下角 x=10%/y=93%（估算，真机点偏需截图校准）。
        // 兜底只在打开后生效窗内、每启动最多点一次（服务层保证）。
        Rule danale = new Rule("com.danale.video", "大拿物联");
        danale.mode = MODE_TEXT_THEN_COORD;
        danale.xPercent = 10;
        danale.yPercent = 93;
        danale.delayMs = 1500;
        danale.windowSec = 8;
        out.add(danale);
        return out;
    }
}
