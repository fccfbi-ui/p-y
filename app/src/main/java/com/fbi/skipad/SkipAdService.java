package com.fbi.skipad;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.List;

/**
 * 无障碍服务：切到新应用后的前 N 秒内扫描界面，找开屏广告「跳过」按钮并自动点击。
 * 纯本地运行，无联网权限，不记录、不上传界面内容（只存跳过次数统计）。
 */
public class SkipAdService extends AccessibilityService {

    public static volatile boolean isRunning = false;

    private static final long[] RESCAN_DELAYS = {300L, 800L, 1500L, 3000L};
    private static final long SCAN_THROTTLE_MS = 200L;
    private static final long CLICK_COOLDOWN_MS = 2500L;
    private static final int MAX_CLICKS_PER_LAUNCH = 3;
    private static final int MAX_NODES = 2500;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private String currentPkg = null;      // 当前前台应用
    private String currentClass = null;    // 当前窗口类名（判断测试页用）
    private long switchTime = 0L;          // 切到当前应用的时间
    private boolean away = true;           // 刚从桌面/系统界面/自身界面过来
    private int clicksThisLaunch = 0;
    private long lastClickTime = 0L;
    private String lastClickKey = "";
    private long lastScanTime = 0L;
    private boolean coordClickedThisLaunch = false;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        isRunning = true;
    }

    @Override
    public void onDestroy() {
        isRunning = false;
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        CharSequence pkgCs = event.getPackageName();
        if (pkgCs == null) return;
        String pkg = pkgCs.toString();
        int type = event.getEventType();
        boolean windowChanged = type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;

        if (windowChanged && event.getClassName() != null) {
            currentClass = event.getClassName().toString();
        }

        // 自身包名：默认不动作；只有内置测试页在测试放行期内才扫描，
        // 且只认测试 Activity，绝不误点主界面。
        if (pkg.equals(getPackageName())) {
            away = true;
            if (isTestModeActive() && isTestActivity(currentClass)) {
                if (windowChanged) {
                    currentPkg = pkg;
                    switchTime = System.currentTimeMillis();
                    clicksThisLaunch = 0;
                    coordClickedThisLaunch = false;
                    scheduleScans();
                } else if (System.currentTimeMillis() - lastScanTime >= SCAN_THROTTLE_MS) {
                    scanAndClick();
                }
            }
            return;
        }

        if (SkipMatcher.isExcludedPackage(pkg, getPackageName())) {
            // 回到桌面/系统界面后，下次进任何应用都重新计时
            if (windowChanged) away = true;
            return;
        }

        if (!Prefs.enabled(this)) return;

        long now = System.currentTimeMillis();
        if (windowChanged && (!pkg.equals(currentPkg) || away)) {
            currentPkg = pkg;
            switchTime = now;
            clicksThisLaunch = 0;
            coordClickedThisLaunch = false;
            away = false;
            scheduleScans();
        } else if (currentPkg == null) {
            // 服务刚开启、应用已在前台：以首次见到为准
            currentPkg = pkg;
            switchTime = now;
            away = false;
        } else if (!pkg.equals(currentPkg)) {
            // 非窗口切换事件来自别的包（弹窗等），不抢前台归属
            return;
        }

        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (now - lastScanTime >= SCAN_THROTTLE_MS) {
                scanAndClick();
            }
        }
    }

    private boolean isTestModeActive() {
        return System.currentTimeMillis() < Prefs.testUntil(this);
    }

    private boolean isTestActivity(String cls) {
        return cls != null && cls.endsWith("TestAdActivity");
    }

    /** 窗口变化后延迟复扫：有些开屏广告是延迟出现的。 */
    private void scheduleScans() {
        scanAndClick();
        for (long delay : RESCAN_DELAYS) {
            handler.postDelayed(new Runnable() {
                @Override public void run() { scanAndClick(); }
            }, delay);
        }
        // 坐标兜底：只有用户把该应用规则改成坐标模式才会有这一步（预置默认关）
        final String pkgAtSchedule = currentPkg;
        Rule rule = pkgAtSchedule == null ? null : Prefs.ruleFor(this, pkgAtSchedule);
        if (rule != null && rule.enabled && rule.mode != Rule.MODE_TEXT_ONLY) {
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    if (pkgAtSchedule.equals(currentPkg)) coordFallback();
                }
            }, rule.delayMs);
        }
    }

    /** 坐标兜底：先再扫一次文字，没点到才盲点设定坐标。每次启动最多点一次。 */
    private void coordFallback() {
        if (coordClickedThisLaunch || currentPkg == null) return;
        Rule rule = Prefs.ruleFor(this, currentPkg);
        if (rule == null || !rule.enabled) return;
        boolean textClicked = Rule.shouldScanText(rule.mode) && scanAndClick();
        if (!Rule.shouldUseCoord(rule.mode, textClicked)) return;
        if (!Prefs.enabled(this)) return;
        long now = System.currentTimeMillis();
        if (!SkipMatcher.isWithinWindow(now - switchTime, rule.windowSec)) return;
        if (clicksThisLaunch >= MAX_CLICKS_PER_LAUNCH) return;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int x = Rule.toPixel(rule.xPercent, screenW);
        int y = Rule.toPixel(rule.yPercent, screenH);
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 60))
                .build();
        if (dispatchGesture(gesture, null, null)) {
            coordClickedThisLaunch = true;
            clicksThisLaunch++;
            lastClickTime = now;
            lastClickKey = currentPkg + "|coord|" + rule.xPercent + "," + rule.yPercent;
            Prefs.recordSkip(this, currentPkg, "坐标兜底 " + rule.xPercent + "%," + rule.yPercent + "%");
            if (Prefs.toastEnabled(this)) {
                Toast.makeText(this, "已自动跳过广告（坐标）", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private boolean scanAndClick() {
        if (!Prefs.enabled(this)) return false;
        String pkg = currentPkg;
        if (pkg == null) return false;

        boolean testMode = pkg.equals(getPackageName());
        if (testMode && !(isTestModeActive() && isTestActivity(currentClass))) return false;
        if (!testMode && SkipMatcher.isExcludedPackage(pkg, getPackageName())) return false;

        Rule rule = testMode ? null : Prefs.ruleFor(this, pkg);
        if (rule != null && !rule.enabled) return false; // 用户停用了这个应用
        // 银行/支付类默认不点；只有用户手动添加并启用了它的规则才动作
        if (!testMode && SkipMatcher.isSensitivePackage(pkg) && rule == null) return false;
        if (rule != null && !Rule.shouldScanText(rule.mode)) return false; // 只点坐标模式

        long now = System.currentTimeMillis();
        int windowSec = rule != null ? rule.windowSec : Prefs.windowSec(this);
        if (!testMode && !SkipMatcher.isWithinWindow(now - switchTime, windowSec)) {
            return false; // 超出生效时长，正常使用中不乱点
        }
        if (clicksThisLaunch >= MAX_CLICKS_PER_LAUNCH) return false;
        if (now - lastClickTime < CLICK_COOLDOWN_MS) return false;
        lastScanTime = now;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        // 根节点包名与当前前台不一致时不扫（避免扫到别的窗口）
        CharSequence rootPkg = root.getPackageName();
        if (rootPkg != null && !pkg.equals(rootPkg.toString())) return false;

        List<String> custom = Prefs.customKeywords(this);
        if (rule != null) custom.addAll(rule.keywordList());
        boolean closeEnabled = Prefs.closeEnabled(this);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;

        AccessibilityNodeInfo best = null;
        String bestText = "";
        int bestScore = -1;

        ArrayDeque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        int visited = 0;
        Rect bounds = new Rect();
        while (!stack.isEmpty() && visited < MAX_NODES) {
            AccessibilityNodeInfo node = stack.pop();
            visited++;
            for (int i = node.getChildCount() - 1; i >= 0; i--) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) stack.push(child);
            }
            if (!node.isVisibleToUser() || !node.isEnabled()) continue;
            node.getBoundsInScreen(bounds);
            if (bounds.isEmpty()) continue;
            if (bounds.right < 0 || bounds.bottom < 0
                    || bounds.left > screenW || bounds.top > screenH) continue;

            // 文字、contentDescription、hint、viewId 全扫，位置不限
            // （右上角/左下角/右下角的跳过按钮都认）。
            String text = str(node.getText());
            String desc = str(node.getContentDescription());
            String hint = str(node.getHintText());
            String viewId = node.getViewIdResourceName();

            int score = -1;
            String matched = "";
            if (SkipMatcher.isSkipText(text, custom, closeEnabled)) {
                score = 100; matched = text.trim();
            } else if (SkipMatcher.isSkipText(desc, custom, closeEnabled)) {
                score = 90; matched = desc.trim();
            } else if (SkipMatcher.isSkipText(hint, custom, closeEnabled)) {
                score = 85; matched = hint.trim();
            } else if (SkipMatcher.isSkipViewId(viewId, closeEnabled)) {
                score = 70; matched = text.isEmpty() ? "跳过" : text.trim();
            }
            if (score < 0) continue;
            // 占大半屏的节点多半是广告容器，点它中心等于点广告：
            // 只有它自己或父链可点（走无障碍点击、不点中心）时才保留，
            // 否则跳过。clickNode 对大节点也绝不走中心手势。
            boolean large = bounds.width() > screenW * 0.55f
                    || bounds.height() > screenH * 0.28f;
            if (large && !hasClickableInChain(node)) continue;
            if (node.isClickable()) score += 10;
            if (large) score -= 20;
            if (score > bestScore) {
                bestScore = score;
                best = node;
                bestText = matched;
            }
        }

        if (best == null) return false;
        best.getBoundsInScreen(bounds);
        String clickKey = pkg + "|" + bestText + "|" + bounds.toShortString();
        if (clickKey.equals(lastClickKey) && now - lastClickTime < 4000L) return false;

        if (clickNode(best, bounds)) {
            clicksThisLaunch++;
            lastClickTime = now;
            lastClickKey = clickKey;
            Prefs.recordSkip(this, pkg, bestText);
            if (Prefs.toastEnabled(this)) {
                Toast.makeText(this, "已自动跳过广告", Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        return false;
    }

    /** 节点自己或 6 层父链内是否有可点节点。 */
    private static boolean hasClickableInChain(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo cur = node;
        for (int depth = 0; cur != null && depth < 6; depth++) {
            if (cur.isClickable() && cur.isEnabled()) return true;
            cur = cur.getParent();
        }
        return false;
    }

    /** 先找可点父节点做无障碍点击，不行就用手势点中心（大节点绝不点中心）。 */
    private boolean clickNode(AccessibilityNodeInfo node, Rect bounds) {
        AccessibilityNodeInfo cur = node;
        for (int depth = 0; cur != null && depth < 6; depth++) {
            if (cur.isClickable() && cur.isEnabled()) {
                if (cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
                break; // 可点但点击失败，改走手势
            }
            cur = cur.getParent();
        }
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        if (bounds.width() > screenW * 0.55f || bounds.height() > screenH * 0.28f) {
            return false; // 大容器中心多半是广告本体，不盲点
        }
        int cx = bounds.centerX();
        int cy = bounds.centerY();
        if (cx < 0 || cy < 0) return false;
        Path path = new Path();
        path.moveTo(cx, cy);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 60))
                .build();
        return dispatchGesture(gesture, null, null);
    }

    private static String str(CharSequence cs) {
        return cs == null ? "" : cs.toString();
    }
}
