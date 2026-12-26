package com.fbi.skipad;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 主界面：服务状态、开启引导、设置、统计、测试页入口。纯本地，无联网。 */
public class MainActivity extends Activity {

    private static final int C_BG = Color.parseColor("#F2F5F9");
    private static final int C_CARD = Color.WHITE;
    private static final int C_TEXT = Color.parseColor("#16181D");
    private static final int C_SUB = Color.parseColor("#3F4652");
    private static final int C_PRIMARY = Color.parseColor("#0B57D0");
    private static final int C_GREEN = Color.parseColor("#137333");
    private static final int C_RED = Color.parseColor("#B3261E");

    private TextView statusView;
    private TextView statsView;
    private LinearLayout rulesContainer;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override public void run() {
            refreshStatus();
            handler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        handler.removeCallbacks(refresher);
        handler.postDelayed(refresher, 1000L);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresher);
        super.onPause();
    }

    private boolean isServiceEnabled() {
        if (SkipAdService.isRunning) return true;
        String enabled = Settings.Secure.getString(
                getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(enabled)) return false;
        ComponentName me = new ComponentName(this, SkipAdService.class);
        for (String part : enabled.split(":")) {
            ComponentName cn = ComponentName.unflattenFromString(part);
            if (me.equals(cn)) return true;
        }
        return false;
    }

    private void refreshStatus() {
        if (statusView == null) return;
        boolean on = isServiceEnabled();
        statusView.setText(on
                ? "● 无障碍服务已开启，打开带开屏广告的软件会自动跳过"
                : "● 无障碍服务未开启，点下面按钮去开启");
        statusView.setTextColor(on ? C_GREEN : C_RED);
        String last = Prefs.lastRecordText(this);
        statsView.setText("今日已跳过 " + Prefs.todayCount(this) + " 次 · 累计 "
                + Prefs.totalCount(this) + " 次"
                + (last == null ? "\n最近一次：暂无记录" : "\n最近一次：" + last));
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.25f);
        return t;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(rounded(C_CARD, 14));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        parent.addView(c, lp);
        return c;
    }

    private Button primaryButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(16);
        b.setTextColor(Color.WHITE);
        b.setBackground(rounded(C_PRIMARY, 10));
        b.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private Button secondaryButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(15);
        b.setTextColor(C_PRIMARY);
        GradientDrawable d = rounded(Color.parseColor("#E8F0FE"), 10);
        b.setBackground(d);
        b.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private Switch switchRow(LinearLayout parent, String label, boolean checked,
                             final String prefKey) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextSize(15);
        s.setTextColor(C_TEXT);
        s.setChecked(checked);
        s.setPadding(0, dp(8), 0, dp(8));
        s.setOnCheckedChangeListener((buttonView, isChecked) ->
                Prefs.sp(this).edit().putBoolean(prefKey, isChecked).apply());
        parent.addView(s);
        return s;
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(C_BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(28));
        scroll.addView(root);

        root.addView(text("自动跳过 v1.2", 26, C_TEXT, true));
        TextView sub = text("打开软件时，自动点掉开屏广告的「跳过」，不用手动点。纯本地运行，没有联网权限，不上传任何东西。",
                14, C_SUB, false);
        sub.setPadding(0, dp(6), 0, 0);
        root.addView(sub);

        // 状态与开启引导
        LinearLayout c1 = card(root);
        statusView = text("", 16, C_RED, true);
        c1.addView(statusView);
        Button openSettings = primaryButton("去开启无障碍服务");
        openSettings.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Exception e) {
                Toast.makeText(this, "打不开系统设置，请手动到设置里找无障碍", Toast.LENGTH_LONG).show();
            }
        });
        c1.addView(openSettings);
        TextView steps = text(
                "红米 / HyperOS 开启步骤：\n"
                + "1. 点上面按钮进无障碍设置\n"
                + "2. 找到「已下载的应用」→「自动跳过」→ 开启\n"
                + "3. 如果开关是灰色点不了（受限设置）：长按桌面「自动跳过」图标 → 应用信息 → 右上角 ⋮ →「允许受限设置」，再回来开启\n"
                + "4. 开好后回来，这里会显示已开启；再点下面测试页验证\n"
                + "小提示：如果用一段时间失效，多半是系统把后台杀了，可在最近任务里把本应用锁定，或在应用信息里把省电策略设为「无限制」。",
                14, C_SUB, false);
        steps.setPadding(0, dp(12), 0, 0);
        c1.addView(steps);
        Button appInfo = secondaryButton("打开本应用信息（允许受限设置用）");
        appInfo.setOnClickListener(v -> {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        });
        c1.addView(appInfo);

        // 保活设置：开一次就不用再打开
        LinearLayout cKeep = card(root);
        cKeep.addView(text("保活设置（开一次就不用再打开）", 17, C_TEXT, true));
        TextView keepDesc = text(
                "无障碍开一次后，系统会在后台一直带着它跑：打开有看头、抖音这些软件时它自己盯着跳过按钮，"
                + "不用每次先打开本应用。手机重启、解锁进桌面后也会自己恢复。"
                + "只有手动关掉无障碍、对本应用点「强制停止」、或被清理软件杀掉，才会失效。"
                + "红米省电策略太狠时可能在后台把它停掉，下面两个设置顺手开一次就稳了；"
                + "也可以在最近任务里把本应用锁定（下拉卡片出现锁标志）。",
                14, C_SUB, false);
        keepDesc.setPadding(0, dp(6), 0, 0);
        cKeep.addView(keepDesc);
        Button autostartBtn = primaryButton("打开自启动设置");
        autostartBtn.setOnClickListener(v -> openAutostartSettings());
        cKeep.addView(autostartBtn);
        TextView autostartDesc = text("进去后找到「自动跳过」，把它的自启动开关打开。"
                + "如果跳到的是应用信息页，就在里面找「自启动」打开。",
                13, C_SUB, false);
        autostartDesc.setPadding(0, dp(6), 0, 0);
        cKeep.addView(autostartDesc);
        Button batteryBtn = primaryButton("打开省电策略设置");
        batteryBtn.setOnClickListener(v -> openBatterySettings());
        cKeep.addView(batteryBtn);
        TextView batteryDesc = text("进去后把「自动跳过」的省电策略选「无限制」。"
                + "如果跳到的是电池优化名单，就找到「自动跳过」改成不优化；"
                + "跳到应用信息页就在里面找「省电策略」。",
                13, C_SUB, false);
        batteryDesc.setPadding(0, dp(6), 0, 0);
        cKeep.addView(batteryDesc);

        // 测试页
        LinearLayout c2 = card(root);
        c2.addView(text("先验证一下", 17, C_TEXT, true));
        TextView testDesc = text("内置一个模拟开屏广告页：右上角有「跳过 5」倒计时按钮。服务开启后点进去，应该会被自动点掉（不用你动手）。页面下方还有「跳过登录」假按钮，正常情况下不会被误点。",
                14, C_SUB, false);
        testDesc.setPadding(0, dp(6), 0, 0);
        c2.addView(testDesc);
        Button testBtn = primaryButton("打开模拟开屏广告测试页");
        testBtn.setOnClickListener(v -> {
            if (!isServiceEnabled()) {
                Toast.makeText(this, "服务还没开启，测试页不会自动跳过，先开启服务", Toast.LENGTH_LONG).show();
            }
            // 临时放行 30 秒，且服务只认测试页，不会误点主界面
            Prefs.sp(this).edit()
                    .putLong(Prefs.K_TEST_UNTIL, System.currentTimeMillis() + 30000L)
                    .apply();
            startActivity(new Intent(this, TestAdActivity.class));
        });
        c2.addView(testBtn);

        // 设置
        LinearLayout c3 = card(root);
        c3.addView(text("设置", 17, C_TEXT, true));
        switchRow(c3, "总开关（自动跳过）", Prefs.enabled(this), Prefs.K_ENABLED);
        switchRow(c3, "跳过时弹出「已自动跳过广告」提示", Prefs.toastEnabled(this), Prefs.K_TOAST);
        switchRow(c3, "实验：连广告「关闭 / ×」按钮也点（可能误点，默认关）",
                Prefs.closeEnabled(this), Prefs.K_CLOSE);

        TextView winLabel = text("生效时长：切到新应用后几秒内才自动点（防正常使用时乱点）",
                15, C_TEXT, false);
        winLabel.setPadding(0, dp(12), 0, dp(4));
        c3.addView(winLabel);
        RadioGroup group = new RadioGroup(this);
        group.setOrientation(RadioGroup.HORIZONTAL);
        final int[] options = {5, 8, 15, 0};
        String[] labels = {"5 秒", "8 秒", "15 秒", "不限"};
        int current = Prefs.windowSec(this);
        for (int i = 0; i < options.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(labels[i]);
            rb.setTextSize(15);
            rb.setTextColor(C_TEXT);
            rb.setId(i + 1);
            rb.setChecked(options[i] == current);
            group.addView(rb);
        }
        group.setOnCheckedChangeListener((g, checkedId) -> {
            int sec = options[checkedId - 1];
            Prefs.sp(this).edit().putInt(Prefs.K_WINDOW_SEC, sec).apply();
            Toast.makeText(this, sec == 0 ? "已设为不限时长（注意可能误点）"
                    : "已设为切应用后 " + sec + " 秒内生效", Toast.LENGTH_SHORT).show();
        });
        c3.addView(group);

        TextView kwLabel = text("自定义跳过关键词（每行一个，整串匹配；比如某个软件按钮写的是「我知道了」就加进来）",
                15, C_TEXT, false);
        kwLabel.setPadding(0, dp(14), 0, dp(6));
        c3.addView(kwLabel);
        final EditText kwEdit = new EditText(this);
        kwEdit.setText(Prefs.customRaw(this));
        kwEdit.setHint("例如：\n我知道了\n关闭广告");
        kwEdit.setTextSize(15);
        kwEdit.setTextColor(C_TEXT);
        kwEdit.setHintTextColor(Color.parseColor("#525A66"));
        kwEdit.setMinLines(2);
        kwEdit.setBackground(rounded(Color.parseColor("#EEF1F5"), 8));
        kwEdit.setPadding(dp(12), dp(10), dp(12), dp(10));
        c3.addView(kwEdit);
        Button saveKw = secondaryButton("保存自定义关键词");
        saveKw.setOnClickListener(v -> {
            Prefs.sp(this).edit().putString(Prefs.K_CUSTOM, kwEdit.getText().toString()).apply();
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
        });
        c3.addView(saveKw);

        // 我的规则（预置 + 自定义添加）
        LinearLayout cRules = card(root);
        cRules.addView(text("我的规则", 17, C_TEXT, true));
        TextView rulesDesc = text(
                "通用跳过本来就覆盖所有应用；下面预置了你手机上常见带开屏广告的软件，"
                + "主要是让你看见、能逐个开关，也能给某个软件加专属关键词或坐标兜底。"
                + "坐标兜底默认关：只有你把某条改成坐标模式才会盲点坐标，点错可能点到别的功能，"
                + "建议先看清跳过按钮位置再设。银行/支付类（农行、支付宝等）默认不自动点，"
                + "你手动添加它们的规则时会提醒，保存后才生效。",
                14, C_SUB, false);
        rulesDesc.setPadding(0, dp(6), 0, dp(4));
        cRules.addView(rulesDesc);
        rulesContainer = new LinearLayout(this);
        rulesContainer.setOrientation(LinearLayout.VERTICAL);
        cRules.addView(rulesContainer);
        Button addRule = primaryButton("＋ 添加规则（选应用或手输包名）");
        addRule.setOnClickListener(v -> showRuleEditor(null, -1));
        cRules.addView(addRule);
        Button restore = secondaryButton("恢复缺失的预置规则");
        restore.setOnClickListener(v -> {
            List<Rule> rules = Prefs.rules(this);
            Set<String> have = new HashSet<>();
            for (Rule r : rules) have.add(r.pkg);
            int added = 0;
            for (Rule preset : Rule.presets()) {
                if (!have.contains(preset.pkg)) { rules.add(preset); added++; }
            }
            Prefs.saveRules(this, rules);
            refreshRules();
            Toast.makeText(this, added > 0 ? "已恢复 " + added + " 条预置规则" : "预置规则都在",
                    Toast.LENGTH_SHORT).show();
        });
        cRules.addView(restore);
        refreshRules();

        // 统计
        LinearLayout c4 = card(root);
        c4.addView(text("跳过统计（只存本机）", 17, C_TEXT, true));
        statsView = text("", 15, C_SUB, false);
        statsView.setPadding(0, dp(6), 0, 0);
        c4.addView(statsView);
        TextView note = text("说明：本工具靠识别界面上的「跳过」文字/按钮来点。如果某个软件的开屏广告是纯图片、没有文字按钮，可能点不到；把是哪个软件告诉 Muse，可以再加规则。识别严格整串匹配，「跳过登录」这类不会误点。",
                13, C_SUB, false);
        note.setPadding(0, dp(10), 0, 0);
        c4.addView(note);

        refreshStatus();
        return scroll;
    }

    // ---------- 保活设置跳转 ----------

    private void openAutostartSettings() {
        openSettingsTarget(SettingsLinks.TARGET_AUTOSTART);
    }

    private void openBatterySettings() {
        openSettingsTarget(SettingsLinks.TARGET_BATTERY);
    }

    /**
     * 按候选链逐个尝试打开设置页：小米/HyperOS 专属入口优先，
     * 不存在/打不开就换下一个，最后兜底应用信息页，全失败 Toast 手动路径。
     * 只打开设置页让用户自己开关，不申请任何新权限。
     */
    private void openSettingsTarget(String target) {
        for (SettingsLinks.Candidate c : SettingsLinks.candidatesFor(target)) {
            try {
                startActivity(buildSettingsIntent(c));
                return;
            } catch (Exception e) {
                // 入口不存在或被系统拦，试下一个候选
            }
        }
        Toast.makeText(this, SettingsLinks.manualPathText(target), Toast.LENGTH_LONG).show();
    }

    private Intent buildSettingsIntent(SettingsLinks.Candidate c) {
        Intent i;
        if (c.isComponent()) {
            i = new Intent();
            i.setComponent(new ComponentName(c.pkg, c.cls));
        } else {
            i = new Intent(c.action);
        }
        if (c.uriMode == SettingsLinks.URI_PACKAGE) {
            i.setData(Uri.parse("package:" + getPackageName()));
        }
        if (c.extraMode == SettingsLinks.EXTRA_PKGNAME) {
            i.putExtra("extra_pkgname", getPackageName());
        } else if (c.extraMode == SettingsLinks.EXTRA_PACKAGE_NAME_LABEL) {
            i.putExtra("package_name", getPackageName());
            i.putExtra("package_label", "自动跳过");
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    // ---------- 我的规则 ----------

    private void refreshRules() {
        if (rulesContainer == null) return;
        rulesContainer.removeAllViews();
        final List<Rule> rules = Prefs.rules(this);
        if (rules.isEmpty()) {
            TextView empty = text("暂无规则（通用跳过仍覆盖所有应用）。点下面添加，或恢复预置。",
                    14, C_SUB, false);
            empty.setPadding(0, dp(8), 0, dp(8));
            rulesContainer.addView(empty);
            return;
        }
        for (int i = 0; i < rules.size(); i++) {
            final int index = i;
            final Rule r = rules.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackground(rounded(Color.parseColor("#EEF1F5"), 10));
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = dp(8);
            row.setLayoutParams(rowLp);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = text(r.appName, 16, C_TEXT, true);
            name.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            top.addView(name);
            Switch sw = new Switch(this);
            sw.setChecked(r.enabled);
            sw.setOnCheckedChangeListener((b, checked) -> {
                List<Rule> cur = Prefs.rules(this);
                if (index < cur.size()) {
                    cur.get(index).enabled = checked;
                    Prefs.saveRules(this, cur);
                }
            });
            top.addView(sw);
            row.addView(top);

            String detail = r.pkg + " · " + r.modeLabel()
                    + (r.mode == Rule.MODE_TEXT_ONLY ? "" : "（" + r.xPercent + "%," + r.yPercent + "%）")
                    + " · 生效" + (r.windowSec == 0 ? "不限" : r.windowSec + "秒")
                    + (r.keywordList().isEmpty() ? "" : " · 关键词：" + TextUtils.join("、", r.keywordList()));
            TextView detailView = text(detail, 13, C_SUB, false);
            detailView.setPadding(0, dp(2), 0, 0);
            row.addView(detailView);

            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            Button edit = new Button(this);
            edit.setText("编辑");
            edit.setTextSize(14);
            edit.setTextColor(C_PRIMARY);
            edit.setBackground(rounded(Color.WHITE, 8));
            edit.setAllCaps(false);
            LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(0, dp(40), 1f);
            eLp.topMargin = dp(8);
            eLp.rightMargin = dp(8);
            edit.setLayoutParams(eLp);
            edit.setOnClickListener(v -> showRuleEditor(r, index));
            btns.addView(edit);
            Button del = new Button(this);
            del.setText("删除");
            del.setTextSize(14);
            del.setTextColor(C_RED);
            del.setBackground(rounded(Color.WHITE, 8));
            del.setAllCaps(false);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(0, dp(40), 1f);
            dLp.topMargin = dp(8);
            del.setLayoutParams(dLp);
            del.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("删除规则")
                    .setMessage("删除「" + r.appName + "」这条规则？通用跳过仍覆盖它，只是不能再逐个开关/坐标兜底。")
                    .setPositiveButton("删除", (d, w) -> {
                        List<Rule> cur = Prefs.rules(this);
                        if (index < cur.size()) cur.remove(index);
                        Prefs.saveRules(this, cur);
                        refreshRules();
                    })
                    .setNegativeButton("取消", null)
                    .show());
            btns.addView(del);
            row.addView(btns);
            rulesContainer.addView(row);
        }
    }

    private EditText formEdit(String hint, String value, boolean number) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setTextSize(15);
        e.setTextColor(C_TEXT);
        e.setHintTextColor(Color.parseColor("#525A66"));
        e.setBackground(rounded(Color.parseColor("#EEF1F5"), 8));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (number) e.setInputType(InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        e.setLayoutParams(lp);
        return e;
    }

    private TextView formLabel(String s) {
        TextView t = text(s, 14, C_TEXT, true);
        t.setPadding(0, dp(14), 0, 0);
        return t;
    }

    /** 添加/编辑规则。existing 为 null 表示新建。 */
    private void showRuleEditor(final Rule existing, final int index) {
        final Rule draft = existing == null ? new Rule() : existing;
        ScrollView scroll = new ScrollView(this);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(16));
        scroll.addView(form);

        final EditText nameEdit = formEdit("应用名，如：有看头", draft.appName, false);
        final EditText pkgEdit = formEdit("包名，如：com.yoosee", draft.pkg, false);
        Button pick = secondaryButton("从已装应用里选");
        pick.setOnClickListener(v -> showAppPicker(nameEdit, pkgEdit));
        form.addView(pick);
        form.addView(formLabel("应用名"));
        form.addView(nameEdit);
        form.addView(formLabel("包名（也可手动输入）"));
        form.addView(pkgEdit);

        form.addView(formLabel("自定义关键词（每行一个，空=通用跳过词）"));
        final EditText kwEdit = formEdit("如：我知道了", draft.keywords, false);
        kwEdit.setMinLines(2);
        form.addView(kwEdit);

        form.addView(formLabel("模式"));
        final RadioGroup modeGroup = new RadioGroup(this);
        String[] modeLabels = {"只认文字（推荐）", "文字找不到再点坐标兜底", "只点坐标（盲点）"};
        for (int i = 0; i < modeLabels.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(modeLabels[i]);
            rb.setTextSize(15);
            rb.setTextColor(C_TEXT);
            rb.setId(i + 1);
            rb.setChecked(draft.mode == i);
            modeGroup.addView(rb);
        }
        form.addView(modeGroup);
        TextView coordWarn = text("坐标提醒：跳过按钮通常在右上角，所以默认 X=92%、Y=6%。"
                + "坐标模式是盲点，点错可能点到别的功能，建议先看清该软件跳过按钮的位置再设。",
                13, C_RED, false);
        coordWarn.setPadding(0, dp(6), 0, 0);
        form.addView(coordWarn);

        final TextView xLabel = formLabel("坐标 X：" + draft.xPercent + "%（0=最左，100=最右）");
        form.addView(xLabel);
        final SeekBar xBar = new SeekBar(this);
        xBar.setMax(100);
        xBar.setProgress(draft.xPercent);
        xBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean fromUser) {
                xLabel.setText("坐标 X：" + p + "%（0=最左，100=最右）");
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        form.addView(xBar);

        final TextView yLabel = formLabel("坐标 Y：" + draft.yPercent + "%（0=最上，100=最下）");
        form.addView(yLabel);
        final SeekBar yBar = new SeekBar(this);
        yBar.setMax(100);
        yBar.setProgress(draft.yPercent);
        yBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean fromUser) {
                yLabel.setText("坐标 Y：" + p + "%（0=最上，100=最下）");
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        form.addView(yBar);

        form.addView(formLabel("坐标延迟毫秒（等广告出现，默认 1500）"));
        final EditText delayEdit = formEdit("1500", String.valueOf(draft.delayMs), true);
        form.addView(delayEdit);
        form.addView(formLabel("生效秒数（切到该应用后几秒内，0=不限，默认 8）"));
        final EditText winEdit = formEdit("8", String.valueOf(draft.windowSec), true);
        form.addView(winEdit);

        new AlertDialog.Builder(this)
                .setTitle(existing == null ? "添加规则" : "编辑规则")
                .setView(scroll)
                .setPositiveButton("保存", (d, w) -> {
                    Rule r = new Rule();
                    r.pkg = pkgEdit.getText().toString().trim();
                    r.appName = nameEdit.getText().toString().trim();
                    r.keywords = kwEdit.getText().toString();
                    r.mode = modeGroup.getCheckedRadioButtonId() - 1;
                    r.xPercent = xBar.getProgress();
                    r.yPercent = yBar.getProgress();
                    r.delayMs = parseIntOr(delayEdit.getText().toString(), 1500);
                    r.windowSec = parseIntOr(winEdit.getText().toString(), 8);
                    r.enabled = existing == null || existing.enabled;
                    r.sanitize();
                    if (r.pkg.isEmpty()) {
                        Toast.makeText(this, "包名不能为空，规则没保存", Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (SkipMatcher.isSensitivePackage(r.pkg)) {
                        new AlertDialog.Builder(this)
                                .setTitle("银行/支付类提醒")
                                .setMessage("「" + r.appName + "」是银行/支付类应用，默认不自动点。"
                                        + "你保存这条规则后，它就会按规则自动点。确定保存？")
                                .setPositiveButton("确定保存", (d2, w2) -> saveRule(r, index))
                                .setNegativeButton("取消", null)
                                .show();
                    } else {
                        saveRule(r, index);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private int parseIntOr(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private void saveRule(Rule r, int index) {
        List<Rule> rules = Prefs.rules(this);
        // 同包名旧规则先全部移除，避免重复；编辑时尽量放回原位置
        for (int i = rules.size() - 1; i >= 0; i--) {
            if (r.pkg.equals(rules.get(i).pkg)) rules.remove(i);
        }
        int pos = index >= 0 ? Math.min(index, rules.size()) : 0;
        rules.add(pos, r);
        Prefs.saveRules(this, rules);
        refreshRules();
        Toast.makeText(this, "规则已保存：" + r.appName, Toast.LENGTH_SHORT).show();
    }

    /** 从已装桌面应用里选（带搜索），选中后填回表单。 */
    private void showAppPicker(final EditText nameEdit, final EditText pkgEdit) {
        PackageManager pm = getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(query, 0);
        final List<String[]> apps = new ArrayList<>(); // [应用名, 包名]
        Set<String> seen = new HashSet<>();
        for (ResolveInfo info : infos) {
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            CharSequence label = info.loadLabel(pm);
            apps.add(new String[]{label == null ? pkg : label.toString(), pkg});
        }
        Collections.sort(apps, new Comparator<String[]>() {
            @Override public int compare(String[] a, String[] b) { return a[0].compareTo(b[0]); }
        });

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        final EditText search = formEdit("搜索应用名或包名", "", false);
        box.addView(search);
        final ListView list = new ListView(this);
        box.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(420)));
        final List<String[]> shown = new ArrayList<>(apps);
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1);
        list.setAdapter(adapter);
        Runnable refill = new Runnable() {
            @Override public void run() {
                String q = search.getText().toString().trim().toLowerCase();
                shown.clear();
                adapter.clear();
                for (String[] app : apps) {
                    if (q.isEmpty() || app[0].toLowerCase().contains(q)
                            || app[1].toLowerCase().contains(q)) {
                        shown.add(app);
                        adapter.add(app[0] + "\n" + app[1]);
                    }
                }
                adapter.notifyDataSetChanged();
            }
        };
        refill.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { refill.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("选择已装应用（共 " + apps.size() + " 个）")
                .setView(box)
                .setNegativeButton("取消", null)
                .create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            String[] app = shown.get(position);
            nameEdit.setText(app[0]);
            pkgEdit.setText(app[1]);
            dialog.dismiss();
        });
        dialog.show();
    }
}
