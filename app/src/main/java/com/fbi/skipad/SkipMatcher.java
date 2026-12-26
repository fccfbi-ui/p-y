package com.fbi.skipad;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 跳过按钮匹配逻辑（纯 Java，无 Android 依赖，可独立测试）。
 *
 * 防误点原则：整串匹配。按钮文字必须是「跳过」本身（可带倒计时/箭头），
 * 长句里含「跳过」、「跳过登录」、「已跳过」等一律不命中。
 */
public final class SkipMatcher {

    private SkipMatcher() {}

    // 跳过 / 跳过广告 / 点击跳过 / 跳过此广告 / 广告跳过，
    // 可带倒计时（跳过3、跳过 3秒、跳过(3)、跳过|3s）和箭头（跳过>>、跳过>）
    // 整串锚定：「点击跳过登录」「跳过此步骤」等仍不命中。
    private static final Pattern SKIP_CN = Pattern.compile(
            "^(>>|»|››)?(点击|点此)?(广告[|·:：\\-]?)?跳过(此广告|广告)?"
                    + "([|·:：\\-]?[\\(（]?[0-9]{1,2}(秒|s)?[\\)）]?)?(>>|>|»|››|→)?$");
    // 倒计时在前：3跳过、3秒跳过、5s跳过、3|跳过、5秒后跳过、5秒后可点击跳过
    private static final Pattern SKIP_CN_COUNT_FIRST = Pattern.compile(
            "^[0-9]{1,2}(秒|s)?([|·:：\\-]|后可?)?(点击|点此)?跳过(此广告|广告)?(>>|>|»|››|→)?$");
    // Skip / SKIP / Skip Ad / Skip Ads，可带倒计时与箭头
    private static final Pattern SKIP_EN = Pattern.compile(
            "^(>>|»)?skip(ad|ads)?([|·:\\-]?[\\(（]?[0-9]{1,2}(s|sec|secs)?[\\)）]?)?(>>|>|»|→)?$");
    private static final Pattern SKIP_EN_COUNT_FIRST = Pattern.compile(
            "^[0-9]{1,2}(s|sec|secs)?[|·:\\-]?skip(ad|ads)?(>>|>|»|→)?$");

    // 实验功能：关闭按钮（默认关，可能误点）
    private static final Pattern CLOSE_CN = Pattern.compile(
            "^关闭(广告)?([|·:：\\-]?[\\(（]?[0-9]{1,2}(秒|s)?[\\)）]?)?$");
    private static final Pattern CLOSE_EN = Pattern.compile("^close(ad|ads)?$");

    /** 归一化：去空白（含全角空格）、转小写、去掉首尾括号类包裹符。 */
    public static String normalize(String s) {
        if (s == null) return "";
        String t = s.trim().toLowerCase(Locale.ROOT);
        t = t.replaceAll("[\\s\\u3000\\u00a0]+", "");
        // 去掉成对包裹：【跳过】[跳过]（跳过）(跳过)「跳过」
        boolean changed = true;
        while (changed && t.length() >= 2) {
            changed = false;
            char a = t.charAt(0), b = t.charAt(t.length() - 1);
            if ((a == '【' && b == '】') || (a == '[' && b == ']')
                    || (a == '（' && b == '）') || (a == '(' && b == ')')
                    || (a == '「' && b == '」') || (a == '<' && b == '>')) {
                // 注意 (跳过3) 这类外层括号也在这里去掉，内部倒计时括号由正则处理
                t = t.substring(1, t.length() - 1);
                changed = true;
            }
        }
        return t;
    }

    /** 内置跳过规则（不含自定义词、不含关闭按钮）。 */
    public static boolean isSkipText(String raw) {
        String t = normalize(raw);
        if (t.isEmpty() || t.length() > 16) return false;
        return SKIP_CN.matcher(t).matches()
                || SKIP_CN_COUNT_FIRST.matcher(t).matches()
                || SKIP_EN.matcher(t).matches()
                || SKIP_EN_COUNT_FIRST.matcher(t).matches();
    }

    /** 实验关闭按钮规则。 */
    public static boolean isCloseText(String raw) {
        String t = normalize(raw);
        if (t.isEmpty()) return false;
        if (t.equals("×") || t.equals("✕") || t.equals("✖") || t.equals("╳")) return true;
        if (t.length() > 12) return false;
        return CLOSE_CN.matcher(t).matches() || CLOSE_EN.matcher(t).matches();
    }

    /**
     * 完整文本判定：内置跳过 + 自定义关键词（整串相等，或自定义词带倒计时后缀）
     * + 可选的关闭按钮。
     */
    public static boolean isSkipText(String raw, List<String> customKeywords, boolean closeEnabled) {
        if (isSkipText(raw)) return true;
        String t = normalize(raw);
        if (t.isEmpty()) return false;
        if (customKeywords != null) {
            for (String kw : customKeywords) {
                String k = normalize(kw);
                if (k.length() < 2) continue; // 单字自定义词太容易误点，忽略
                if (t.equals(k)) return true;
                // 自定义词 + 倒计时后缀，如自定义「我知道了」匹配「我知道了3」
                if (t.startsWith(k)) {
                    String rest = t.substring(k.length());
                    if (rest.matches("[|·:：\\-]?[\\(（]?[0-9]{1,2}(秒|s)?[\\)）]?(>>|>|»)?")) return true;
                }
            }
        }
        return closeEnabled && isCloseText(raw);
    }

    /**
     * viewId 判定：id 名含 skip（如 btn_skip、tv_skip_ad、skipBtn）。
     * 排除 skipped / unskip / 含 login 的，避免点到「跳过登录」类按钮。
     */
    public static boolean isSkipViewId(String viewId, boolean closeEnabled) {
        if (viewId == null) return false;
        String id = viewId;
        int slash = id.lastIndexOf('/');
        if (slash >= 0) id = id.substring(slash + 1);
        String low = id.toLowerCase(Locale.ROOT);
        if (low.contains("skipped") || low.contains("unskip") || low.contains("login")) {
            return false;
        }
        if (low.contains("skip")) return true;
        // 部分广告 SDK 跳过按钮 id 用 jump（如 btn_jump、tv_jump_ad、jump_btn）；
        // 只认 jump 作为独立段，避免误伤 jumping 等普通 id。
        if (low.matches("(.*_)?jump(_.*)?") && !low.contains("login")) return true;
        if (closeEnabled) {
            // 关闭类 id 只认明确带 ad 的，或整段就是 close，避免误点普通弹窗关闭
            if (low.contains("close") && (low.contains("ad") || low.equals("close")
                    || low.endsWith("_close") || low.startsWith("close_"))) {
                return true;
            }
        }
        return false;
    }

    /** 永远不动作的包名（系统界面、桌面、设置、权限弹窗、输入法等）。 */
    public static boolean isExcludedPackage(String pkg, String ownPackage) {
        if (pkg == null || pkg.isEmpty()) return true;
        if (pkg.equals(ownPackage)) return true;
        if (pkg.equals("com.android.systemui")) return true;
        if (pkg.equals("com.android.settings")) return true;
        if (pkg.equals("com.miui.home") || pkg.equals("com.android.launcher3")
                || pkg.equals("com.google.android.apps.nexuslauncher")) return true;
        if (pkg.contains("permissioncontroller") || pkg.equals("com.lbe.security.miui")) return true;
        if (pkg.contains("packageinstaller")) return true;
        if (pkg.contains("inputmethod")) return true;
        if (pkg.equals("com.sohu.inputmethod.sogou") || pkg.equals("com.baidu.input")
                || pkg.equals("com.iflytek.inputmethod")
                || pkg.equals("com.fbi.pureime")) return true;
        return false;
    }

    /**
     * 银行/支付类：默认不自动点。只有用户自己手动给它添加并启用规则后才动作
     * （他的手机他做主，添加时界面会提醒）。
     */
    public static boolean isSensitivePackage(String pkg) {
        if (pkg == null) return false;
        return pkg.equals("com.android.bankabc")            // 中国农业银行
                || pkg.equals("com.eg.android.AlipayGphone") // 支付宝
                || pkg.contains(".bank") || pkg.contains("bank.")
                || pkg.toLowerCase(Locale.ROOT).contains("alipay");
    }

    /** 切到新应用后是否还在生效时长内。limitSec<=0 表示不限。 */
    public static boolean isWithinWindow(long elapsedMs, int limitSec) {
        if (limitSec <= 0) return true;
        return elapsedMs >= 0 && elapsedMs <= limitSec * 1000L;
    }
}
