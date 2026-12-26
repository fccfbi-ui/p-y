package com.fbi.skipad;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 保活设置跳转的候选入口链（纯逻辑，不依赖 Android，可独立测试）。
 *
 * 红米 / HyperOS 的自启动、省电策略页没有公开的统一入口，不同系统版本
 * 入口类名还可能变。所以做法是按顺序逐个尝试已知入口，全部失败就退到
 * 本应用的应用信息页（系统标准入口，一定存在），再不行由界面 Toast
 * 提示手动路径。任何入口不存在都不会崩。
 *
 * 不申请任何新权限：只是打开系统设置页让用户自己开关，
 * 不用 REQUEST_IGNORE_BATTERY_OPTIMIZATIONS 之类的直达授权。
 */
public final class SettingsLinks {

    public static final String TARGET_AUTOSTART = "autostart";
    public static final String TARGET_BATTERY = "battery";

    /** Intent 不带 data。 */
    public static final int URI_NONE = 0;
    /** Intent 带 package:本应用包名 的 Uri（应用信息页用）。 */
    public static final int URI_PACKAGE = 1;

    /** 不带额外参数。 */
    public static final int EXTRA_NONE = 0;
    /** 带 extra_pkgname=本应用包名（小米权限编辑页用）。 */
    public static final int EXTRA_PKGNAME = 1;
    /** 带 package_name + package_label（小米省电策略单应用页用）。 */
    public static final int EXTRA_PACKAGE_NAME_LABEL = 2;

    /** 一个候选入口：要么是显式组件（pkg+cls），要么是标准 action。 */
    public static final class Candidate {
        public final String id;
        public final String pkg;    // 显式组件包名，action 型为 null
        public final String cls;    // 显式组件类名，action 型为 null
        public final String action; // 标准 action，显式组件型为 null
        public final int uriMode;
        public final int extraMode;

        Candidate(String id, String pkg, String cls, String action,
                  int uriMode, int extraMode) {
            this.id = id;
            this.pkg = pkg;
            this.cls = cls;
            this.action = action;
            this.uriMode = uriMode;
            this.extraMode = extraMode;
        }

        public boolean isComponent() {
            return pkg != null && cls != null;
        }
    }

    private SettingsLinks() {}

    private static Candidate component(String id, String pkg, String cls, int extraMode) {
        return new Candidate(id, pkg, cls, null, URI_NONE, extraMode);
    }

    private static Candidate action(String id, String action, int uriMode) {
        return new Candidate(id, null, null, action, uriMode, EXTRA_NONE);
    }

    /** 应用信息页：系统标准入口，两个目标共用的最后兜底。 */
    private static Candidate appDetails() {
        return action("app_details",
                "android.settings.APPLICATION_DETAILS_SETTINGS", URI_PACKAGE);
    }

    /**
     * 某目标的候选入口链，按尝试顺序排列，最后一个永远是应用信息页兜底。
     * 未知目标返回空表。
     */
    public static List<Candidate> candidatesFor(String target) {
        List<Candidate> list = new ArrayList<>();
        if (TARGET_AUTOSTART.equals(target)) {
            // 小米 / HyperOS 自启动管理页（最常见入口）
            list.add(component("miui_autostart_management",
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity",
                    EXTRA_NONE));
            // 部分版本自启动页的另一类名
            list.add(component("miui_autostart_main",
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartMainActivity",
                    EXTRA_NONE));
            // 小米单应用权限编辑页（里面也有自启动开关）
            list.add(component("miui_permissions_editor",
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity",
                    EXTRA_PKGNAME));
            list.add(appDetails());
        } else if (TARGET_BATTERY.equals(target)) {
            // 小米单应用省电策略页（进去选「无限制」）
            list.add(component("miui_powerkeeper_app",
                    "com.miui.powerkeeper",
                    "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
                    EXTRA_PACKAGE_NAME_LABEL));
            // 系统电池优化名单页（找到本应用改成不优化）
            list.add(action("ignore_battery_optimization_settings",
                    "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS", URI_NONE));
            // 系统省电设置页
            list.add(action("battery_saver_settings",
                    "android.settings.BATTERY_SAVER_SETTINGS", URI_NONE));
            list.add(appDetails());
        }
        return list;
    }

    /**
     * 在候选链里挑第一个可用的：resolvableIds 是界面层实际能打开的入口 id 集合。
     * 一个都不可用时返回链尾兜底（应用信息页）；链为空返回 null。
     */
    public static Candidate pickFirst(List<Candidate> candidates, Set<String> resolvableIds) {
        if (candidates == null || candidates.isEmpty()) return null;
        if (resolvableIds != null) {
            for (Candidate c : candidates) {
                if (resolvableIds.contains(c.id)) return c;
            }
        }
        return candidates.get(candidates.size() - 1);
    }

    /** 全部跳转失败时 Toast 用的手动路径说明。 */
    public static String manualPathText(String target) {
        if (TARGET_AUTOSTART.equals(target)) {
            return "打不开自启动页，请手动：设置 → 应用设置 → 应用管理 → 自动跳过 → 自启动，打开开关";
        }
        if (TARGET_BATTERY.equals(target)) {
            return "打不开省电页，请手动：长按桌面「自动跳过」图标 → 应用信息 → 省电策略 → 选「无限制」";
        }
        return "打不开系统设置，请手动到设置里找";
    }
}
