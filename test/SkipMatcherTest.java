import com.fbi.skipad.SkipMatcher;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** SkipMatcher 独立测试 harness：javac 后直接 java 运行，失败退出码非 0。 */
public class SkipMatcherTest {
    private static int pass = 0;
    private static int fail = 0;

    private static void expect(String name, boolean actual, boolean expected) {
        if (actual == expected) {
            pass++;
        } else {
            fail++;
            System.out.println("FAIL: " + name + " expected=" + expected + " actual=" + actual);
        }
    }

    private static void hit(String s) { expect("hit[" + s + "]", SkipMatcher.isSkipText(s), true); }
    private static void miss(String s) { expect("miss[" + s + "]", SkipMatcher.isSkipText(s), false); }

    public static void main(String[] args) {
        // ---- 应命中：中文基本与倒计时形式 ----
        hit("跳过");
        hit("跳过广告");
        hit("跳过 5");
        hit("跳过5");
        hit("跳过 3秒");
        hit("跳过3s");
        hit("跳过(3)");
        hit("跳过（3）");
        hit("跳过|3");
        hit("跳过·3");
        hit("跳过:3");
        hit("跳过广告 5");
        hit("跳过广告5秒");
        hit("3 跳过");
        hit("3跳过");
        hit("5秒跳过");
        hit("5s 跳过");
        hit("3|跳过");
        hit("跳过>>");
        hit("跳过 >");
        hit("跳过»");
        hit(">>跳过");
        hit("【跳过】");
        hit("[跳过]");
        hit("（跳过）");
        hit(" 跳过 ");
        hit("跳 过");
        hit("跳过　5"); // 全角空格

        // ---- 应命中：英文 ----
        hit("Skip");
        hit("SKIP");
        hit("skip");
        hit("Skip Ad");
        hit("Skip Ads");
        hit("Skip 5");
        hit("Skip5s");
        hit("5 Skip");
        hit("5s Skip");
        hit("Skip>>");
        hit("Skip >");

        // ---- 不应命中：防误点样本 ----
        miss("跳过登录");
        miss("已跳过");
        miss("跳过此步骤");
        miss("跳过这一集");
        // v1.2 变体补齐：整串的点击跳过类应命中（原误判为不命中）
        hit("点击跳过广告");
        hit("点击跳过");
        hit("点此跳过");
        hit("跳过此广告");
        hit("广告跳过");
        hit("广告|跳过");
        hit("5秒后跳过");
        hit("5秒后可跳过");
        hit("5秒后可点击跳过");
        hit("跳过广告>>");
        hit("点击跳过 3");
        miss("点击跳过登录");
        miss("5秒后跳过登录");
        miss("广告跳过登录");
        miss("广告剩余5秒，点击跳过");
        miss("您可以跳过这段视频");
        miss("不跳过");
        miss("无法跳过");
        miss("跳过片头");
        miss("跳过片尾");
        miss("跳过更新");
        miss("跳过验证");
        miss("跳");
        miss("过");
        miss("");
        miss(null);
        miss("确定");
        miss("取消");
        miss("关闭");
        miss("×");
        miss("Skip login");
        miss("Skipped");
        miss("Skip intro");
        miss("Skip this ad and continue watching the video");
        miss("12345");
        miss("5");
        miss("广告");
        miss("查看详情");
        miss("立即下载");

        // ---- 自定义关键词 ----
        List<String> custom = Arrays.asList("我知道了", "关闭广告", "以后再说");
        expect("custom hit", SkipMatcher.isSkipText("我知道了", custom, false), true);
        expect("custom hit countdown", SkipMatcher.isSkipText("我知道了 3", custom, false), true);
        expect("custom miss long", SkipMatcher.isSkipText("我知道了谢谢", custom, false), false);
        expect("custom miss other", SkipMatcher.isSkipText("知道了", custom, false), false);
        expect("custom empty list still builtin",
                SkipMatcher.isSkipText("跳过", Collections.<String>emptyList(), false), true);
        expect("custom null list builtin",
                SkipMatcher.isSkipText("跳过", null, false), true);
        expect("single-char custom ignored",
                SkipMatcher.isSkipText("好", Arrays.asList("好"), false), false);

        // ---- 实验关闭按钮 ----
        expect("close off: 关闭", SkipMatcher.isSkipText("关闭", null, false), false);
        expect("close off: ×", SkipMatcher.isSkipText("×", null, false), false);
        expect("close on: 关闭", SkipMatcher.isSkipText("关闭", null, true), true);
        expect("close on: 关闭广告", SkipMatcher.isSkipText("关闭广告", null, true), true);
        expect("close on: ×", SkipMatcher.isSkipText("×", null, true), true);
        expect("close on: ✕", SkipMatcher.isSkipText("✕", null, true), true);
        expect("close on: Close", SkipMatcher.isSkipText("Close", null, true), true);
        expect("close on miss: 关闭窗口后继续", SkipMatcher.isSkipText("关闭窗口后继续", null, true), false);
        expect("close on miss: X字母", SkipMatcher.isSkipText("X", null, true), false);

        // ---- viewId ----
        expect("id btn_skip", SkipMatcher.isSkipViewId("com.app:id/btn_skip", false), true);
        expect("id tv_skip_ad", SkipMatcher.isSkipViewId("com.app:id/tv_skip_ad", false), true);
        expect("id skipBtn", SkipMatcher.isSkipViewId("com.app:id/skipBtn", false), true);
        expect("id SKIP", SkipMatcher.isSkipViewId("com.app:id/SKIP", false), true);
        expect("id skipped miss", SkipMatcher.isSkipViewId("com.app:id/skipped_tv", false), false);
        expect("id skip_login miss", SkipMatcher.isSkipViewId("com.app:id/skip_login", false), false);
        expect("id unskip miss", SkipMatcher.isSkipViewId("com.app:id/btn_unskip", false), false);
        expect("id normal miss", SkipMatcher.isSkipViewId("com.app:id/btn_ok", false), false);
        // v1.2：jump 段 id（部分广告 SDK）
        expect("id btn_jump", SkipMatcher.isSkipViewId("com.app:id/btn_jump", false), true);
        expect("id tv_jump_ad", SkipMatcher.isSkipViewId("com.app:id/tv_jump_ad", false), true);
        expect("id jump_btn", SkipMatcher.isSkipViewId("com.app:id/jump_btn", false), true);
        expect("id jumping miss", SkipMatcher.isSkipViewId("com.app:id/jumping_icon", false), false);
        expect("id jump_login miss", SkipMatcher.isSkipViewId("com.app:id/jump_login", false), false);
        expect("id null miss", SkipMatcher.isSkipViewId(null, false), false);
        expect("id close off miss", SkipMatcher.isSkipViewId("com.app:id/ad_close", false), false);
        expect("id close on hit", SkipMatcher.isSkipViewId("com.app:id/ad_close", true), true);
        expect("id close on generic miss",
                SkipMatcher.isSkipViewId("com.app:id/dialog_close_btn", true), false);

        // ---- 排除包名 ----
        expect("exclude own", SkipMatcher.isExcludedPackage("com.fbi.skipad", "com.fbi.skipad"), true);
        expect("exclude systemui", SkipMatcher.isExcludedPackage("com.android.systemui", "com.fbi.skipad"), true);
        expect("exclude settings", SkipMatcher.isExcludedPackage("com.android.settings", "com.fbi.skipad"), true);
        expect("exclude launcher", SkipMatcher.isExcludedPackage("com.miui.home", "com.fbi.skipad"), true);
        expect("exclude ime", SkipMatcher.isExcludedPackage("com.fbi.pureime", "com.fbi.skipad"), true);
        expect("exclude ime generic",
                SkipMatcher.isExcludedPackage("com.example.inputmethod", "com.fbi.skipad"), true);
        expect("normal app not excluded",
                SkipMatcher.isExcludedPackage("com.tencent.mm", "com.fbi.skipad"), false);
        expect("null pkg excluded", SkipMatcher.isExcludedPackage(null, "com.fbi.skipad"), true);

        // ---- 生效时长窗口 ----
        expect("window 0ms/8s", SkipMatcher.isWithinWindow(0, 8), true);
        expect("window 7999/8s", SkipMatcher.isWithinWindow(7999, 8), true);
        expect("window 8000/8s", SkipMatcher.isWithinWindow(8000, 8), true);
        expect("window 8001/8s", SkipMatcher.isWithinWindow(8001, 8), false);
        expect("window unlimited", SkipMatcher.isWithinWindow(999999, 0), true);
        expect("window 5s over", SkipMatcher.isWithinWindow(6000, 5), false);
        expect("window negative", SkipMatcher.isWithinWindow(-1, 8), false);

        System.out.println("SkipMatcherTest: pass=" + pass + " fail=" + fail
                + " total=" + (pass + fail));
        if (fail > 0) System.exit(1);
    }
}
