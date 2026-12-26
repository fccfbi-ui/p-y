package com.fbi.skipad;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 本地设置与统计，全部只存手机本机 SharedPreferences。 */
public final class Prefs {
    private static final String NAME = "skipad";

    public static final String K_ENABLED = "enabled";          // 总开关，默认开
    public static final String K_WINDOW_SEC = "window_sec";    // 生效时长秒，0=不限，默认 8
    public static final String K_CLOSE = "close_enabled";      // 实验：连关闭按钮也点，默认关
    public static final String K_TOAST = "toast_enabled";      // 跳过时提示，默认开
    public static final String K_CUSTOM = "custom_keywords";   // 自定义关键词，每行一个
    public static final String K_TEST_UNTIL = "test_until";    // 测试页放行截止时间戳

    private static final String K_RULES = "rules_v1";
    private static final String K_RULES_INIT = "rules_init";
    private static final String K_PRESETS_VERSION = "presets_version";

    private static final String K_TOTAL = "stat_total";
    private static final String K_TODAY_DATE = "stat_today_date";
    private static final String K_TODAY_COUNT = "stat_today_count";
    private static final String K_LAST_TIME = "stat_last_time";
    private static final String K_LAST_PKG = "stat_last_pkg";
    private static final String K_LAST_TEXT = "stat_last_text";

    private Prefs() {}

    public static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) { return sp(c).getBoolean(K_ENABLED, true); }
    public static int windowSec(Context c) { return sp(c).getInt(K_WINDOW_SEC, 8); }
    public static boolean closeEnabled(Context c) { return sp(c).getBoolean(K_CLOSE, false); }
    public static boolean toastEnabled(Context c) { return sp(c).getBoolean(K_TOAST, true); }
    public static String customRaw(Context c) { return sp(c).getString(K_CUSTOM, ""); }
    public static long testUntil(Context c) { return sp(c).getLong(K_TEST_UNTIL, 0L); }

    public static List<String> customKeywords(Context c) {
        List<String> out = new ArrayList<>();
        String raw = customRaw(c);
        if (raw == null) return out;
        for (String line : raw.split("[\\n,，;；]+")) {
            String t = line.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    /**
     * 全部规则；首次使用时写入预置规则，之后以用户增删为准（删光也不复活）。
     * 升级时只合并新版本新增的预置（如 v1.2 的大拿物联），
     * 用户已有规则/改动/删除的旧预置都不动。
     */
    public static synchronized List<Rule> rules(Context c) {
        SharedPreferences sp = sp(c);
        if (!sp.getBoolean(K_RULES_INIT, false)) {
            List<Rule> presets = Rule.presets();
            sp.edit().putBoolean(K_RULES_INIT, true)
                    .putInt(K_PRESETS_VERSION, Rule.PRESETS_VERSION)
                    .putString(K_RULES, Rule.encodeList(presets)).apply();
            return presets;
        }
        List<Rule> existing = Rule.decodeList(sp.getString(K_RULES, ""));
        // 老版本没有 presets_version：视为 v1（首批预置）
        int stored = sp.getInt(K_PRESETS_VERSION, 1);
        if (stored < Rule.PRESETS_VERSION) {
            List<Rule> merged = Rule.mergeNewPresets(existing, stored);
            sp.edit().putInt(K_PRESETS_VERSION, Rule.PRESETS_VERSION)
                    .putString(K_RULES, Rule.encodeList(merged)).apply();
            return merged;
        }
        return existing;
    }

    public static synchronized void saveRules(Context c, List<Rule> rules) {
        sp(c).edit().putBoolean(K_RULES_INIT, true)
                .putInt(K_PRESETS_VERSION, Rule.PRESETS_VERSION)
                .putString(K_RULES, Rule.encodeList(rules)).apply();
    }

    /** 找某个包名的规则，没有返回 null（走通用规则）。 */
    public static Rule ruleFor(Context c, String pkg) {
        if (pkg == null) return null;
        for (Rule r : rules(c)) {
            if (pkg.equals(r.pkg)) return r;
        }
        return null;
    }

    private static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
    }

    /** 记录一次成功跳过（今日/累计/最近一次）。 */
    public static synchronized void recordSkip(Context c, String pkg, String matchedText) {
        SharedPreferences sp = sp(c);
        String today = today();
        int todayCount = today.equals(sp.getString(K_TODAY_DATE, ""))
                ? sp.getInt(K_TODAY_COUNT, 0) : 0;
        sp.edit()
                .putInt(K_TOTAL, sp.getInt(K_TOTAL, 0) + 1)
                .putString(K_TODAY_DATE, today)
                .putInt(K_TODAY_COUNT, todayCount + 1)
                .putLong(K_LAST_TIME, System.currentTimeMillis())
                .putString(K_LAST_PKG, pkg == null ? "" : pkg)
                .putString(K_LAST_TEXT, matchedText == null ? "" : matchedText)
                .apply();
    }

    public static int totalCount(Context c) { return sp(c).getInt(K_TOTAL, 0); }

    public static int todayCount(Context c) {
        SharedPreferences sp = sp(c);
        return today().equals(sp.getString(K_TODAY_DATE, ""))
                ? sp.getInt(K_TODAY_COUNT, 0) : 0;
    }

    /** 最近一次记录的展示文字，没有则返回 null。 */
    public static String lastRecordText(Context c) {
        SharedPreferences sp = sp(c);
        long t = sp.getLong(K_LAST_TIME, 0L);
        if (t <= 0) return null;
        String when = new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT).format(new Date(t));
        String pkg = sp.getString(K_LAST_PKG, "");
        String text = sp.getString(K_LAST_TEXT, "");
        String where = "com.fbi.skipad".equals(pkg) ? "内置测试页" : pkg;
        return when + " · " + where + (text.isEmpty() ? "" : " · 点了「" + text + "」");
    }
}
