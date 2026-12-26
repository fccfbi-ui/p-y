import com.fbi.skipad.SettingsLinks;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** SettingsLinks 独立测试：候选入口顺序、兜底链选择、手动路径文案。 */
public class SettingsLinksTest {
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

    private static Set<String> ids(String... v) {
        return new HashSet<>(Arrays.asList(v));
    }

    public static void main(String[] args) {
        // ---- 自启动候选链 ----
        List<SettingsLinks.Candidate> auto = SettingsLinks.candidatesFor(SettingsLinks.TARGET_AUTOSTART);
        expectEq("autostart chain size", auto.size(), 4);
        expectEq("autostart first id", auto.get(0).id, "miui_autostart_management");
        expectEq("autostart first pkg", auto.get(0).pkg, "com.miui.securitycenter");
        expectEq("autostart first cls", auto.get(0).cls,
                "com.miui.permcenter.autostart.AutoStartManagementActivity");
        expect("autostart first is component", auto.get(0).isComponent(), true);
        expectEq("autostart second id", auto.get(1).id, "miui_autostart_main");
        expectEq("autostart third id", auto.get(2).id, "miui_permissions_editor");
        expectEq("autostart third extra", auto.get(2).extraMode, SettingsLinks.EXTRA_PKGNAME);
        expectEq("autostart last id", auto.get(3).id, "app_details");
        expectEq("autostart last action", auto.get(3).action,
                "android.settings.APPLICATION_DETAILS_SETTINGS");
        expectEq("autostart last uri", auto.get(3).uriMode, SettingsLinks.URI_PACKAGE);
        expect("autostart last not component", auto.get(3).isComponent(), false);

        // ---- 省电候选链 ----
        List<SettingsLinks.Candidate> batt = SettingsLinks.candidatesFor(SettingsLinks.TARGET_BATTERY);
        expectEq("battery chain size", batt.size(), 4);
        expectEq("battery first id", batt.get(0).id, "miui_powerkeeper_app");
        expectEq("battery first pkg", batt.get(0).pkg, "com.miui.powerkeeper");
        expectEq("battery first cls", batt.get(0).cls,
                "com.miui.powerkeeper.ui.HiddenAppsConfigActivity");
        expectEq("battery first extra", batt.get(0).extraMode,
                SettingsLinks.EXTRA_PACKAGE_NAME_LABEL);
        expectEq("battery second id", batt.get(1).id, "ignore_battery_optimization_settings");
        expectEq("battery second action", batt.get(1).action,
                "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS");
        expectEq("battery second uri", batt.get(1).uriMode, SettingsLinks.URI_NONE);
        expectEq("battery third id", batt.get(2).id, "battery_saver_settings");
        expectEq("battery last id", batt.get(3).id, "app_details");
        expectEq("battery last uri", batt.get(3).uriMode, SettingsLinks.URI_PACKAGE);

        // ---- 两条链 id 无重复、兜底都在链尾 ----
        for (List<SettingsLinks.Candidate> chain : Arrays.asList(auto, batt)) {
            Set<String> seen = new HashSet<>();
            boolean dup = false;
            for (SettingsLinks.Candidate c : chain) if (!seen.add(c.id)) dup = true;
            expect("chain ids unique", dup, false);
            expectEq("chain tail is app_details", chain.get(chain.size() - 1).id, "app_details");
        }

        // ---- 未知目标 ----
        expectEq("unknown target empty", SettingsLinks.candidatesFor("nope").size(), 0);
        expectEq("null target empty", SettingsLinks.candidatesFor(null).size(), 0);

        // ---- pickFirst 兜底选择 ----
        expectEq("pick first available",
                SettingsLinks.pickFirst(auto, ids("miui_autostart_management", "app_details")).id,
                "miui_autostart_management");
        expectEq("pick skips unavailable head",
                SettingsLinks.pickFirst(auto, ids("miui_permissions_editor", "app_details")).id,
                "miui_permissions_editor");
        expectEq("pick battery system page",
                SettingsLinks.pickFirst(batt, ids("battery_saver_settings")).id,
                "battery_saver_settings");
        expectEq("pick none resolvable -> tail fallback",
                SettingsLinks.pickFirst(auto, ids()).id, "app_details");
        expectEq("pick null resolvable -> tail fallback",
                SettingsLinks.pickFirst(batt, null).id, "app_details");
        expect("pick empty chain null",
                SettingsLinks.pickFirst(SettingsLinks.candidatesFor("nope"), ids("x")) == null, true);
        expect("pick null chain null", SettingsLinks.pickFirst(null, ids("x")) == null, true);

        // ---- 手动路径文案 ----
        expect("manual autostart mentions 自启动",
                SettingsLinks.manualPathText(SettingsLinks.TARGET_AUTOSTART).contains("自启动"), true);
        expect("manual battery mentions 无限制",
                SettingsLinks.manualPathText(SettingsLinks.TARGET_BATTERY).contains("无限制"), true);
        expect("manual unknown non-empty",
                SettingsLinks.manualPathText("nope").length() > 0, true);

        System.out.println("SettingsLinksTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
