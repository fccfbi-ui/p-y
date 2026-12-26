import com.fbi.skipad.Rule;
import com.fbi.skipad.SkipMatcher;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Rule 独立测试 harness：编码往返、模式、坐标、预置、敏感包。 */
public class RuleTest {
    private static int pass = 0;
    private static int fail = 0;

    private static void expect(String name, boolean actual, boolean expected) {
        if (actual == expected) pass++;
        else { fail++; System.out.println("FAIL: " + name + " expected=" + expected + " actual=" + actual); }
    }

    private static void expectEq(String name, Object actual, Object expected) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (ok) pass++;
        else { fail++; System.out.println("FAIL: " + name + " expected=" + expected + " actual=" + actual); }
    }

    public static void main(String[] args) {
        // ---- 预置规则 ----
        List<Rule> presets = Rule.presets();
        expectEq("preset count", presets.size(), 20);
        Set<String> pkgs = new HashSet<>();
        boolean dup = false, allEnabled = true;
        Rule danale = null;
        for (Rule r : presets) {
            if (!pkgs.add(r.pkg)) dup = true;
            if (!r.enabled) allEnabled = false;
            if ("com.danale.video".equals(r.pkg)) danale = r;
            // 除大拿物联外预置仍只认文字（坐标兜底默认关）
            if (!"com.danale.video".equals(r.pkg)) {
                expect("preset text-only " + r.pkg, r.mode == Rule.MODE_TEXT_ONLY, true);
            }
        }
        expect("preset no dup pkg", dup, false);
        expect("preset all enabled", allEnabled, true);
        // ---- v1.2 大拿物联：左下角跳过，文字+坐标兜底 ----
        expect("preset has danale", danale != null, true);
        expectEq("danale name", danale.appName, "大拿物联");
        expectEq("danale mode text+coord", danale.mode, Rule.MODE_TEXT_THEN_COORD);
        expectEq("danale x left", danale.xPercent, 10);
        expectEq("danale y bottom", danale.yPercent, 93);
        expectEq("danale delay", danale.delayMs, 1500);
        expectEq("danale window", danale.windowSec, 8);
        expect("danale scans text first", Rule.shouldScanText(danale.mode), true);
        expect("danale coord only if text missed",
                Rule.shouldUseCoord(danale.mode, false), true);
        expect("danale no coord if text clicked",
                Rule.shouldUseCoord(danale.mode, true), false);
        // 左下角坐标换算（1080x2400 屏）
        expectEq("danale pixel x 10% of 1080", Rule.toPixel(danale.xPercent, 1080), 108);
        expectEq("danale pixel y 93% of 2400", Rule.toPixel(danale.yPercent, 2400), 2232);
        // 编码往返后坐标模式不丢
        Rule danaleBack = Rule.decode(danale.encode());
        expectEq("danale roundtrip mode", danaleBack.mode, Rule.MODE_TEXT_THEN_COORD);
        expectEq("danale roundtrip x", danaleBack.xPercent, 10);
        expectEq("danale roundtrip y", danaleBack.yPercent, 93);
        expect("preset has yoosee", pkgs.contains("com.yoosee"), true);
        expect("preset has kuaishou nebula", pkgs.contains("com.kuaishou.nebula"), true);
        expect("preset has douyin", pkgs.contains("com.ss.android.ugc.aweme"), true);
        expect("preset has fanqie", pkgs.contains("com.dragon.read"), true);
        expect("preset has quark", pkgs.contains("com.quark.browser"), true);
        expect("preset no bank", pkgs.contains("com.android.bankabc"), false);
        expect("preset no alipay", pkgs.contains("com.eg.android.AlipayGphone"), false);

        // ---- 编码/解码往返 ----
        Rule r = new Rule("com.yoosee", "有看头 测试");
        r.enabled = false;
        r.keywords = "我知道了\n关闭广告,以后再说";
        r.mode = Rule.MODE_TEXT_THEN_COORD;
        r.xPercent = 92; r.yPercent = 6; r.delayMs = 2000; r.windowSec = 15;
        Rule back = Rule.decode(r.encode());
        expect("roundtrip not null", back != null, true);
        expectEq("roundtrip pkg", back.pkg, "com.yoosee");
        expectEq("roundtrip name", back.appName, "有看头 测试");
        expect("roundtrip enabled", back.enabled, false);
        expectEq("roundtrip keywords", back.keywords, "我知道了\n关闭广告,以后再说");
        expectEq("roundtrip mode", back.mode, Rule.MODE_TEXT_THEN_COORD);
        expectEq("roundtrip x", back.xPercent, 92);
        expectEq("roundtrip y", back.yPercent, 6);
        expectEq("roundtrip delay", back.delayMs, 2000);
        expectEq("roundtrip window", back.windowSec, 15);
        expectEq("keyword list size", back.keywordList().size(), 3);

        List<Rule> listBack = Rule.decodeList(Rule.encodeList(presets));
        expectEq("list roundtrip size", listBack.size(), presets.size());
        expectEq("list roundtrip first pkg", listBack.get(0).pkg, "com.yoosee");
        expectEq("decode empty", Rule.decodeList("").size(), 0);
        expectEq("decode garbage", Rule.decodeList("不是规则\n\t\t").size(), 0);
        expect("decode null line", Rule.decode(null) == null, true);

        // ---- 自定义关键词命中（经规则关键词表） ----
        expect("rule kw hit", SkipMatcher.isSkipText("我知道了", back.keywordList(), false), true);
        expect("rule kw hit countdown", SkipMatcher.isSkipText("关闭广告 3", back.keywordList(), false), true);
        expect("rule kw miss", SkipMatcher.isSkipText("我知道", back.keywordList(), false), false);

        // ---- 模式判定 ----
        expect("text-only scans text", Rule.shouldScanText(Rule.MODE_TEXT_ONLY), true);
        expect("fallback scans text", Rule.shouldScanText(Rule.MODE_TEXT_THEN_COORD), true);
        expect("coord-only skips text", Rule.shouldScanText(Rule.MODE_COORD_ONLY), false);
        expect("text-only never coord", Rule.shouldUseCoord(Rule.MODE_TEXT_ONLY, false), false);
        expect("fallback coord when text missed", Rule.shouldUseCoord(Rule.MODE_TEXT_THEN_COORD, false), true);
        expect("fallback no coord when text clicked", Rule.shouldUseCoord(Rule.MODE_TEXT_THEN_COORD, true), false);
        expect("coord-only always coord", Rule.shouldUseCoord(Rule.MODE_COORD_ONLY, true), true);

        // ---- 坐标换算与钳制 ----
        expectEq("toPixel 92% of 1080", Rule.toPixel(92, 1080), 994);
        expectEq("toPixel 6% of 2400", Rule.toPixel(6, 2400), 144);
        expectEq("toPixel 0%", Rule.toPixel(0, 1080), 0);
        expectEq("toPixel 100% clamped in screen", Rule.toPixel(100, 1080), 1079);
        expectEq("toPixel negative clamped", Rule.toPixel(-20, 1080), 0);
        expectEq("toPixel over clamped", Rule.toPixel(150, 1080), 1079);
        expectEq("toPixel zero screen", Rule.toPixel(92, 0), 0);
        expectEq("clampPercent low", Rule.clampPercent(-5), 0);
        expectEq("clampPercent high", Rule.clampPercent(105), 100);

        // ---- sanitize ----
        Rule bad = new Rule(" com.example.app ", "");
        bad.mode = 9; bad.xPercent = 200; bad.yPercent = -3;
        bad.delayMs = 10; bad.windowSec = 999;
        bad.sanitize();
        expectEq("sanitize pkg trim", bad.pkg, "com.example.app");
        expectEq("sanitize name fallback pkg", bad.appName, "com.example.app");
        expectEq("sanitize mode", bad.mode, Rule.MODE_TEXT_ONLY);
        expectEq("sanitize x", bad.xPercent, 100);
        expectEq("sanitize y", bad.yPercent, 0);
        expectEq("sanitize delay min", bad.delayMs, 300);
        expectEq("sanitize window max", bad.windowSec, 60);

        // ---- v1.2 老用户升级合并新预置 ----
        expectEq("presets version", Rule.PRESETS_VERSION, 2);
        expectEq("danale introduced v2", Rule.presetIntroducedIn("com.danale.video"), 2);
        expectEq("yoosee introduced v1", Rule.presetIntroducedIn("com.yoosee"), 1);
        // 老用户：只有 v1 预置且改过一条、删过一条、加过自定义
        java.util.List<Rule> oldUser = new java.util.ArrayList<>();
        Rule oldYoosee = new Rule("com.yoosee", "有看头");
        oldYoosee.enabled = false; // 用户停用了
        oldUser.add(oldYoosee);
        oldUser.add(new Rule("com.example.custom", "我的自定义"));
        // （抖音等其余 v1 预置被用户删了，不应复活）
        java.util.List<Rule> merged = Rule.mergeNewPresets(oldUser, 1);
        expectEq("merge adds only danale", merged.size(), 3);
        expectEq("merge keeps user order first", merged.get(0).pkg, "com.yoosee");
        expect("merge keeps user disabled", merged.get(0).enabled, false);
        expectEq("merge keeps custom", merged.get(1).pkg, "com.example.custom");
        expectEq("merge appends danale", merged.get(2).pkg, "com.danale.video");
        expectEq("merge danale coord mode", merged.get(2).mode, Rule.MODE_TEXT_THEN_COORD);
        expect("merge does not resurrect deleted v1 preset",
                merged.stream().noneMatch(x -> "com.ss.android.ugc.aweme".equals(x.pkg)), true);
        expectEq("merge does not mutate input", oldUser.size(), 2);
        // 已是新版本：不再合并（用户删了大拿物联也不复活）
        java.util.List<Rule> mergedV2 = Rule.mergeNewPresets(oldUser, 2);
        expectEq("merge from v2 adds nothing", mergedV2.size(), 2);
        // 老用户已有大拿物联自定义规则：不重复添加、不覆盖
        java.util.List<Rule> hasDanale = new java.util.ArrayList<>();
        Rule myDanale = new Rule("com.danale.video", "大拿物联");
        myDanale.xPercent = 15; myDanale.yPercent = 90;
        hasDanale.add(myDanale);
        java.util.List<Rule> mergedHas = Rule.mergeNewPresets(hasDanale, 1);
        expectEq("merge no dup danale", mergedHas.size(), 1);
        expectEq("merge keeps user danale x", mergedHas.get(0).xPercent, 15);
        // 空规则老用户（删光了）升级：只补大拿物联
        java.util.List<Rule> mergedEmpty = Rule.mergeNewPresets(
                new java.util.ArrayList<Rule>(), 1);
        expectEq("merge empty adds danale only", mergedEmpty.size(), 1);
        expectEq("merge empty danale pkg", mergedEmpty.get(0).pkg, "com.danale.video");
        // 合并结果编码往返
        java.util.List<Rule> mergedBack = Rule.decodeList(Rule.encodeList(merged));
        expectEq("merged roundtrip size", mergedBack.size(), 3);
        expectEq("merged roundtrip danale y", mergedBack.get(2).yPercent, 93);

        // ---- 敏感包（银行/支付默认排除） ----
        expect("sensitive bankabc", SkipMatcher.isSensitivePackage("com.android.bankabc"), true);
        expect("sensitive alipay", SkipMatcher.isSensitivePackage("com.eg.android.AlipayGphone"), true);
        expect("not sensitive yoosee", SkipMatcher.isSensitivePackage("com.yoosee"), false);
        expect("not sensitive douyin", SkipMatcher.isSensitivePackage("com.ss.android.ugc.aweme"), false);
        expect("not sensitive null", SkipMatcher.isSensitivePackage(null), false);

        System.out.println("RuleTest: pass=" + pass + " fail=" + fail + " total=" + (pass + fail));
        if (fail > 0) System.exit(1);
    }
}
