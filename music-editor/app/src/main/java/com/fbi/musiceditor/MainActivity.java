package com.fbi.musiceditor;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ImageView;
import android.view.SurfaceView;
import android.widget.VideoView;
import android.view.SurfaceHolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 音乐剪辑工具 v1.5：真 MP3 保存（jump3r/LAME 纯Java，LGPL）+ 保存到手机 Music/音乐剪辑工具 文件夹找得到。凡哥专用QQ.115522455 */
public class MainActivity extends Activity {
    static final String MARK = Features.MARK;
    static final String VERSION = "v1.5";

    // 主题：[名称, 主色, 背景, 卡片, 文字, 次要文字]
    static final String[][] THEMES = {
            {"截图粉红", "#E84A6F", "#F5F5F5", "#FFFFFF", "#222222", "#888888"},
            {"深空蓝", "#3D7BFF", "#0E1626", "#1A2740", "#EAF1FF", "#93A7C9"},
            {"纯黑", "#FFB300", "#000000", "#161616", "#F5F5F5", "#9A9A9A"},
            {"清新白", "#12B76A", "#F2FBF6", "#FFFFFF", "#17352A", "#7A948A"},
    };
    int themeIdx = 0;
    int cAccent, cBg, cCard, cText, cSub;

    SharedPreferences prefs;
    FrameLayout root;
    LinearLayout pageHost;
    MediaPlayer player;
    String playingKey = "";
    final Handler ui = new Handler(Looper.getMainLooper());

    // 选文件回调
    interface PickCb { void on(List<Uri> uris); }
    PickCb pickCb;
    static final int REQ_PICK = 100, REQ_CREATE = 200, REQ_PERM = 300;
    Runnable pendingExport; // 创建文档后执行，目标 uri 存 exportUri
    Uri exportUri;
    Runnable afterPerm;

    // 当前功能页状态
    Features.Feature cur;
    final List<Uri> slotUris = new ArrayList<>();      // 单选槽位（A2/V2 用两个）
    final List<Uri> multiUris = new ArrayList<>();     // 多选
    final Map<String, Double> paramVals = new HashMap<>();
    int choiceIdx = 0;
    ProgressBar progressBar;
    TextView progressText;
    LinearLayout resultHost;
    boolean busy = false;
    RangeSelector selector; // v1.1 播放选段器/播放器（全部导入类功能）
    Runnable onChoiceChanged; // 选项变化回调（如视频裁剪比例预览）
    // 返回不丢已选文件和参数：按功能缓存状态
    static final class SavedState {
        List<Uri> slots = new ArrayList<>(), multi = new ArrayList<>();
        Map<String, Double> params = new HashMap<>();
        int choice;
    }
    final Map<String, SavedState> savedStates = new HashMap<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("music_editor", MODE_PRIVATE);
        themeIdx = prefs.getInt("theme", 0);
        applyTheme();
        // 记号校验：被改则提示异常
        String expect = "凡哥专用" + "QQ." + "115522455";
        if (!MARK.equals(expect))
            Toast.makeText(this, "版本异常：记号被修改", Toast.LENGTH_LONG).show();
        root = new FrameLayout(this);
        root.setBackgroundColor(cBg);
        pageHost = new LinearLayout(this);
        pageHost.setOrientation(LinearLayout.VERTICAL);
        root.addView(pageHost, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        showHome();
    }

    void applyTheme() {
        String[] t = THEMES[Math.max(0, Math.min(THEMES.length - 1, themeIdx))];
        cAccent = Color.parseColor(t[1]); cBg = Color.parseColor(t[2]);
        cCard = Color.parseColor(t[3]); cText = Color.parseColor(t[4]); cSub = Color.parseColor(t[5]);
    }

    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    TextView tv(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(radiusDp));
        return g;
    }

    Button btn(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s); b.setTextSize(16); b.setAllCaps(false);
        b.setTextColor(primary ? Color.WHITE : cAccent);
        b.setBackground(round(primary ? cAccent : cCard, 12));
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        if (!primary) {
            GradientDrawable g = round(cCard, 12);
            g.setStroke(dp(1), cAccent);
            b.setBackground(g);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        b.setLayoutParams(lp);
        return b;
    }

    LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(cCard, 16));
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(12), dp(6), dp(12), dp(6));
        c.setLayoutParams(lp);
        return c;
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    void setPage(View content, String tab) {
        // 注意：不能在这里 stopAllPlayback——功能页先建好选段器再 setPage，
        // 在这里释放会把新页面的选段器误杀（v1.1 真机「准备中」卡死根因）。
        // 停旧播放改在 showHome/showHistory/showSettings/openFeature 开头做。
        stopPlayer();
        pageHost.removeAllViews();
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.addView(content);
        pageHost.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        pageHost.addView(bottomNav(tab));
        root.setBackgroundColor(cBg);
    }

    View bottomNav(String tab) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(cCard);
        bar.setPadding(dp(8), dp(6), dp(8), dp(6));
        String[][] tabs = {{"🎵 功能", "home"}, {"🕘 历史", "history"}, {"⚙ 设置", "settings"}};
        for (String[] t : tabs) {
            Button b = btn(t[0], t[1].equals(tab));
            b.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            final String id = t[1];
            b.setOnClickListener(v -> {
                if ("home".equals(id)) showHome();
                else if ("history".equals(id)) showHistory();
                else showSettings();
            });
            bar.addView(b);
        }
        return bar;
    }

    TextView markFooter() {
        TextView t = tv(MARK + " · 音乐剪辑工具 " + VERSION, 12, cSub, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(14), 0, dp(18));
        return t;
    }

    // ---------------- 首页 ----------------

    boolean favEditMode = false;
    String searchText = "";

    List<String> favIds() {
        String s = prefs.getString("favs", null);
        List<String> out = new ArrayList<>();
        if (s == null) {
            for (String id : Features.DEFAULT_FAV) out.add(id);
        } else {
            for (String id : s.split(",")) if (!id.isEmpty() && Features.byId(id) != null) out.add(id);
        }
        return out;
    }

    void saveFavs(List<String> ids) {
        StringBuilder sb = new StringBuilder();
        for (String id : ids) { if (sb.length() > 0) sb.append(','); sb.append(id); }
        prefs.edit().putString("favs", sb.toString()).apply();
    }

    void showHome() {
        saveCurState();
        stopAllPlayback();
        cur = null;
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(14), dp(16), dp(2));
        TextView title = tv("功能", 28, cAccent, true);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button gear = btn("⚙ 设置", false);
        gear.setOnClickListener(v -> showSettings());
        head.addView(gear);
        page.addView(head);
        TextView mark = tv(MARK, 14, cAccent, true);
        mark.setPadding(dp(16), 0, dp(16), dp(4));
        page.addView(mark);

        EditText search = new EditText(this);
        search.setHint("搜索功能，如：剪切 / 混响 / 分离");
        search.setText(searchText);
        search.setTextColor(cText); search.setHintTextColor(cSub);
        search.setBackground(round(cCard, 12));
        search.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.setMargins(dp(12), dp(6), dp(12), dp(6));
        search.setLayoutParams(slp);
        page.addView(search);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        page.addView(body);
        Runnable render = () -> renderHomeBody(body);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                searchText = s.toString().trim();
                render.run();
            }
            public void afterTextChanged(Editable s) {}
        });
        render.run();
        page.addView(markFooter());
        setPage(page, "home");
    }

    void renderHomeBody(LinearLayout body) {
        body.removeAllViews();
        if (!searchText.isEmpty()) {
            LinearLayout c = card();
            c.addView(tv("搜索结果", 18, cText, true));
            List<Features.Feature> hits = new ArrayList<>();
            for (Features.Feature f : Features.ALL)
                if (f.name.contains(searchText) || f.cat.contains(searchText)) hits.add(f);
            if (hits.isEmpty()) c.addView(tv("没找到「" + searchText + "」", 15, cSub, false));
            else c.addView(grid(hits));
            body.addView(c);
            return;
        }
        // 常用功能
        LinearLayout favCard = card();
        LinearLayout favHead = new LinearLayout(this);
        favHead.setOrientation(LinearLayout.HORIZONTAL);
        favHead.setGravity(Gravity.CENTER_VERTICAL);
        favHead.addView(tv("常用功能", 18, cText, true), new LinearLayout.LayoutParams(0, -2, 1));
        Button edit = btn(favEditMode ? "完成" : "功能编辑", favEditMode);
        edit.setTextSize(14);
        edit.setOnClickListener(v -> { favEditMode = !favEditMode; showHome(); });
        favHead.addView(edit);
        favCard.addView(favHead);
        if (favEditMode)
            favCard.addView(tv("点任意功能 = 加入/移出常用（带★的是常用）", 13, cAccent, false));
        List<Features.Feature> favs = new ArrayList<>();
        for (String id : favIds()) { Features.Feature f = Features.byId(id); if (f != null) favs.add(f); }
        if (favs.isEmpty()) favCard.addView(tv("暂无常用，点「功能编辑」添加", 14, cSub, false));
        else favCard.addView(grid(favs));
        body.addView(favCard);

        for (String cat : Features.CATS) {
            LinearLayout c = card();
            c.addView(tv(cat, 18, cText, true));
            List<Features.Feature> fs = new ArrayList<>();
            for (Features.Feature f : Features.ALL) if (f.cat.equals(cat)) fs.add(f);
            c.addView(grid(fs));
            body.addView(c);
        }
        // 关于卡
        LinearLayout about = card();
        about.addView(tv("关于", 18, cText, true));
        about.addView(tv("音乐剪辑工具 " + VERSION + " · 纯净无广告无会员\n" + MARK
                + "\n权限：文件走系统选择器；录音点录才申请；联网仅 m3u8 下载与系统语音识别。",
                14, cSub, false));
        body.addView(about);
    }

    View grid(List<Features.Feature> fs) {
        GridLayout g = new GridLayout(this);
        g.setColumnCount(4);
        List<String> favs = favIds();
        for (Features.Feature f : fs) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding(dp(2), dp(10), dp(2), dp(6));
            TextView icon = tv(f.icon, f.icon.length() > 2 ? 15 : 24, cAccent, true);
            icon.setGravity(Gravity.CENTER);
            icon.setBackground(round(withAlpha(cAccent, 0x22), 14));
            icon.setLayoutParams(new LinearLayout.LayoutParams(dp(52), dp(52)));
            item.addView(icon);
            String label = f.name + (favEditMode && favs.contains(f.id) ? " ★" : "");
            TextView name = tv(label, 13, cText, false);
            name.setGravity(Gravity.CENTER);
            name.setPadding(0, dp(5), 0, 0);
            item.addView(name);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0; lp.height = -2;
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            item.setLayoutParams(lp);
            item.setOnClickListener(v -> {
                if (favEditMode) {
                    List<String> ids = favIds();
                    if (ids.contains(f.id)) { ids.remove(f.id); toast("已移出常用：" + f.name); }
                    else { ids.add(f.id); toast("已加入常用：" + f.name); }
                    saveFavs(ids);
                    showHome();
                } else openFeature(f);
            });
            g.addView(item);
        }
        return g;
    }

    int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    // ---------------- 历史 / 设置 ----------------

    void addHistory(String feature, String srcName, File result) {
        addHistory(feature, srcName, result.getName(), result.getAbsolutePath(), "");
    }

    /** 历史行 v2：时间/功能/源/结果名/路径或Uri/显示保存位置（旧 5 字段兼容）。 */
    void addHistory(String feature, String srcName, String resultName, String pathOrUri, String displayPath) {
        String line = System.currentTimeMillis() + "\t" + feature + "\t" + safe(srcName)
                + "\t" + safe(resultName) + "\t" + safe(pathOrUri) + "\t" + safe(displayPath);
        String old = prefs.getString("history", "");
        String[] lines = old.isEmpty() ? new String[0] : old.split("\n");
        StringBuilder sb = new StringBuilder(line);
        for (int i = 0; i < Math.min(lines.length, 99); i++) sb.append('\n').append(lines[i]);
        prefs.edit().putString("history", sb.toString()).apply();
    }
    String safe(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\n', ' '); }

    void showHistory() {
        stopAllPlayback();
        saveCurState();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(pageTitle("处理历史"));
        String h = prefs.getString("history", "");
        if (h.isEmpty()) {
            LinearLayout c = card();
            c.addView(tv("还没有处理记录。做完一次剪辑/转换，这里能试听、分享、删除记录。", 15, cSub, false));
            page.addView(c);
        } else {
            SimpleDateFormat sdf = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);
            for (String line : h.split("\n")) {
                String[] p = line.split("\t", -1);
                if (p.length < 5) continue;
                LinearLayout c = card();
                long t = 0; try { t = Long.parseLong(p[0]); } catch (Exception ignored) {}
                c.addView(tv(p[1] + " · " + sdf.format(new Date(t)), 16, cText, true));
                c.addView(tv("源：" + p[2] + "\n结果：" + p[3], 13, cSub, false));
                String loc = p.length >= 6 && !p[5].isEmpty() ? p[5] : p[4];
                TextView locTv = tv("📁 保存位置：" + loc, 14, cAccent, true);
                locTv.setTextIsSelectable(true);
                c.addView(locTv);
                boolean isUri = p[4].startsWith("content://");
                File f = isUri ? null : new File(p[4]);
                boolean exists = isUri || (f != null && f.exists());
                LinearLayout row = row();
                if (exists) {
                    Button open = btn("打开文件", true);
                    open.setOnClickListener(v -> {
                        if (isUri) openSavedUri(Uri.parse(p[4]), p[3]);
                        else openSavedFile(f);
                    });
                    row.addView(open);
                    Button play = btn("试听/播放", false);
                    play.setOnClickListener(v -> { if (isUri) playUri(Uri.parse(p[4])); else playFile(f); });
                    row.addView(play);
                    Button share = btn("分享", false);
                    share.setOnClickListener(v -> {
                        if (isUri) shareUriExternal(Uri.parse(p[4]), p[3]); else shareFile(f);
                    });
                    row.addView(share);
                    if (!isUri) { // 旧版存在 App 私有目录的文件：导出到公共 Music 文件夹
                        Button exp = btn("导出到Music文件夹", false);
                        exp.setOnClickListener(v -> runBg(() -> {
                            SavedInfo si = saveToPublic(f, f.getName());
                            ui.post(() -> toast("✅ 已导出到 " + si.displayPath));
                        }, () -> showHistory()));
                        row.addView(exp);
                    }
                } else {
                    row.addView(tv("结果文件已被清理", 13, cAccent, false));
                }
                Button del = btn("删除记录", false);
                final String target = line;
                del.setOnClickListener(v -> {
                    String curH = prefs.getString("history", "");
                    StringBuilder sb = new StringBuilder();
                    for (String ln : curH.split("\n")) {
                        if (ln.equals(target)) continue;
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(ln);
                    }
                    prefs.edit().putString("history", sb.toString()).apply();
                    showHistory();
                });
                row.addView(del);
                c.addView(row);
                page.addView(c);
            }
        }
        page.addView(markFooter());
        setPage(page, "history");
    }

    void showSettings() {
        stopAllPlayback();
        saveCurState();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(pageTitle("设置"));

        LinearLayout themeCard = card();
        themeCard.addView(tv("主题", 18, cText, true));
        LinearLayout trow = row();
        for (int i = 0; i < THEMES.length; i++) {
            Button b = btn(THEMES[i][0], i == themeIdx);
            final int idx = i;
            b.setOnClickListener(v -> {
                themeIdx = idx;
                prefs.edit().putInt("theme", idx).apply();
                applyTheme();
                showSettings();
                toast("已切换主题：" + THEMES[idx][0]);
            });
            trow.addView(b);
        }
        themeCard.addView(trow);
        page.addView(themeCard);

        LinearLayout favCard = card();
        favCard.addView(tv("常用功能编辑", 18, cText, true));
        favCard.addView(tv("当前常用 " + favIds().size() + " 个。点下面按钮回首页编辑。", 14, cSub, false));
        Button goEdit = btn("去编辑常用功能", true);
        goEdit.setOnClickListener(v -> { favEditMode = true; showHome(); });
        favCard.addView(goEdit);
        Button resetFav = btn("恢复默认常用", false);
        resetFav.setOnClickListener(v -> {
            prefs.edit().remove("favs").apply();
            toast("已恢复默认常用");
            showSettings();
        });
        favCard.addView(resetFav);
        page.addView(favCard);

        LinearLayout saveCard = card();
        saveCard.addView(tv("保存位置与格式", 18, cText, true));
        saveCard.addView(tv("处理完自动保存到手机存储：\n🎵 音频 " + SaveNames.displayPath(false, "文件名." + outFormat())
                + "\n🎬 视频 " + SaveNames.displayPath(true, "文件名.mp4")
                + "\n打开文件管理器进 Music / Movies 文件夹就能找到，不用授权。", 15, cAccent, true));
        saveCard.addView(tv("音频保存格式（默认 MP3，真编码）", 15, cText, true));
        LinearLayout fmtRow = row();
        for (String fmt : new String[]{"mp3", "wav", "m4a"}) {
            Button b = btn(SaveNames.formatLabel(fmt), fmt.equals(outFormat()));
            b.setOnClickListener(v -> {
                prefs.edit().putString("out_format", fmt).apply();
                toast("保存格式：" + SaveNames.formatLabel(fmt));
                showSettings();
            });
            fmtRow.addView(b);
        }
        saveCard.addView(fmtRow);
        saveCard.addView(tv("MP3 码率（越大音质越好文件越大；纯软件编码，歌越长等越久，可取消）", 15, cText, true));
        LinearLayout brRow = row();
        for (int br : new int[]{128, 192, 320}) {
            Button b = btn(br + "kbps", br == mp3Bitrate());
            b.setOnClickListener(v -> {
                prefs.edit().putInt("mp3_bitrate", br).apply();
                toast("MP3 码率：" + br + "kbps");
                showSettings();
            });
            brRow.addView(b);
        }
        saveCard.addView(brRow);
        page.addView(saveCard);

        LinearLayout cacheCard = card();
        cacheCard.addView(tv("缓存", 18, cText, true));
        cacheCard.addView(tv("结果会自动保存到 Music/音乐剪辑工具（视频到 Movies/音乐剪辑工具），缓存只是临时文件。清理缓存不删已保存到 Music 的文件。", 14, cSub, false));
        Button clear = btn("清理缓存", false);
        clear.setOnClickListener(v -> {
            long n = deleteDir(outDir()) + deleteDir(importDir());
            toast("已清理缓存 " + fmtSize(n));
        });
        cacheCard.addView(clear);
        page.addView(cacheCard);

        LinearLayout about = card();
        about.addView(tv("关于", 18, cText, true));
        about.addView(tv("音乐剪辑工具 " + VERSION + "\n" + MARK
                + "\n纯净版：无广告、无会员、无统计。\n权限：INTERNET（仅 m3u8 下载/系统语音识别）、"
                + "RECORD_AUDIO（点录音才申请）。不申请定位/全盘存储/查全部应用。\n"
                + "保存位置：音频 手机存储/Music/音乐剪辑工具/，视频 手机存储/Movies/音乐剪辑工具/。\n"
                + "MP3 编码器：jump3r 1.0.5（LAME 纯 Java 移植，LGPL v2.1+，"
                + "来源 Maven Central de.sciss:jump3r，许可证全文随源码 libs/LGPL-2.1.txt）。",
                14, cSub, false));
        page.addView(about);
        page.addView(markFooter());
        setPage(page, "settings");
    }

    long deleteDir(File d) {
        long total = 0;
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) { total += f.length(); f.delete(); }
        return total;
    }

    TextView pageTitle(String s) {
        TextView t = tv(s, 26, cAccent, true);
        t.setPadding(dp(16), dp(14), dp(16), dp(4));
        return t;
    }

    LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    // ---------------- 文件选择 / 导出 / 分享 / 播放 ----------------

    void pick(String mime, boolean multi, PickCb cb) {
        pickCb = cb;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        if (multi) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(i, REQ_PICK); }
        catch (Exception e) { toast("打不开文件选择器：" + e.getMessage()); }
    }

    void createDoc(String suggestedName, String mime, Runnable after) {
        pendingExport = after;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        i.putExtra(Intent.EXTRA_TITLE, suggestedName);
        try { startActivityForResult(i, REQ_CREATE); }
        catch (Exception e) { toast("打不开导出位置选择：" + e.getMessage()); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == REQ_PICK && pickCb != null) {
            // 尽量拿持久读权限（返回/重进功能还能读原文件；拿不到也不影响，导入会复制到 cache）
            try {
                int flags = data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION;
                if (flags != 0 && data.getData() != null)
                    getContentResolver().takePersistableUriPermission(data.getData(), flags);
            } catch (Exception ignored) {}
            List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                ClipData cd = data.getClipData();
                for (int i = 0; i < cd.getItemCount(); i++) uris.add(cd.getItemAt(i).getUri());
            } else if (data.getData() != null) uris.add(data.getData());
            PickCb cb = pickCb; pickCb = null;
            if (!uris.isEmpty()) cb.on(uris);
        } else if (req == REQ_CREATE && data.getData() != null) {
            exportUri = data.getData();
            Runnable r = pendingExport; pendingExport = null;
            if (r != null) r.run();
        }
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(req, perms, grants);
        if (req == REQ_PERM) {
            if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) {
                if (afterPerm != null) afterPerm.run();
            } else toast("没给麦克风权限，录不了音");
            afterPerm = null;
        }
    }

    void withMic(Runnable r) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) r.run();
        else {
            afterPerm = r;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERM);
        }
    }

    String fileName(Uri uri) {
        String name = null;
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = c.getString(idx);
            }
        } catch (Exception ignored) {}
        return name == null ? String.valueOf(uri.getLastPathSegment()) : name;
    }

    long fileSize(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0 && !c.isNull(idx)) return c.getLong(idx);
            }
        } catch (Exception ignored) {}
        return -1;
    }

    String fmtSize(long n) {
        if (n < 0) return "大小未知";
        if (n < 1024) return n + "B";
        if (n < 1024 * 1024) return String.format(Locale.CHINA, "%.1fKB", n / 1024.0);
        return String.format(Locale.CHINA, "%.2fMB", n / 1048576.0);
    }

    String describeUri(Uri uri) {
        AudioIO.Info in = AudioIO.probe(this, uri);
        StringBuilder sb = new StringBuilder(fileName(uri));
        sb.append(" · ").append(fmtSize(fileSize(uri)));
        if (in.durationMs > 0) sb.append(" · ").append(Features.fmtSec(in.durationMs / 1000.0));
        if (in.mime != null) sb.append(" · ").append(in.mime.replace("audio/", "").replace("video/", ""));
        if (in.sr > 0) sb.append(" · ").append(in.sr).append("Hz");
        if (in.ch > 0) sb.append(" · ").append(in.ch == 1 ? "单声道" : "立体声");
        if (in.width > 0) sb.append(" · ").append(in.width).append("x").append(in.height);
        return sb.toString();
    }

    File outDir() {
        File d = new File(getCacheDir(), "out");
        if (!d.exists()) d.mkdirs();
        return d;
    }
    File exportDir() {
        File base = getExternalFilesDir(null);
        File d = new File(base == null ? getFilesDir() : base, "导出");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    // ---- v1.5 保存：格式/码率设置 + 公共目录 MediaStore ----
    String outFormat() { return SaveNames.normFormat(prefs.getString("out_format", "mp3")); }
    int mp3Bitrate() { return Mp3.clampBitrate(prefs.getInt("mp3_bitrate", 192)); }
    String stampNow() {
        return new SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(new Date());
    }

    /** 把 PCM 按格式编码到文件（mp3 真编码带 ID3 标题+记号注释 / wav / m4a）。 */
    void encodeAudio(Dsp.Pcm pcm, String fmt, File out, String title) throws Exception {
        if ("wav".equals(fmt)) {
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(Wav.encode(pcm, title, MARK, "音乐剪辑工具", MARK));
            }
        } else if ("m4a".equals(fmt)) {
            AudioIO.encodeM4a(pcm, out, this::setProgress);
        } else {
            byte[] mp3 = Mp3.encode(pcm, mp3Bitrate(), title, MARK,
                    (pct, msg) -> setProgress(92 + pct * 8 / 100, msg),
                    () -> AudioIO.cancelled);
            try (FileOutputStream fos = new FileOutputStream(out)) { fos.write(mp3); }
        }
    }

    static final class SavedInfo {
        Uri uri; String name; String displayPath;
    }

    /** 已存在同名集合（公共目录里本 App 可见的），防覆盖。 */
    Set<String> existingPublicNames(boolean video) {
        Set<String> names = new HashSet<>();
        if (Build.VERSION.SDK_INT < 29) return names;
        Uri col = video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        try (Cursor c = getContentResolver().query(col,
                new String[]{MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH},
                MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                new String[]{SaveNames.relativePath(video) + "%"}, null)) {
            if (c != null) while (c.moveToNext()) {
                String n = c.getString(0);
                if (n != null) names.add(n);
            }
        } catch (Exception ignored) {}
        return names;
    }

    /**
     * 保存到公共目录：音频 Music/音乐剪辑工具/，视频 Movies/音乐剪辑工具/。
     * 安卓10+ MediaStore 免权限；旧系统存 App 外部目录并明示完整路径。
     */
    SavedInfo saveToPublic(File src, String displayName) throws Exception {
        boolean video = SaveNames.isVideoName(displayName);
        String name = SaveNames.uniqueName(displayName, existingPublicNames(video));
        SavedInfo si = new SavedInfo();
        if (Build.VERSION.SDK_INT >= 29) {
            Uri col = video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            cv.put(MediaStore.MediaColumns.MIME_TYPE, SaveNames.mimeOf(name));
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, SaveNames.relativePath(video));
            cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = getContentResolver().insert(col, cv);
            if (uri == null) throw new Exception("系统不让写入 " + SaveNames.relativePath(video));
            try {
                try (InputStream is = new java.io.FileInputStream(src);
                     OutputStream os = getContentResolver().openOutputStream(uri)) {
                    if (os == null) throw new Exception("打不开保存位置");
                    byte[] buf = new byte[65536]; int r;
                    while ((r = is.read(buf)) > 0) os.write(buf, 0, r);
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                getContentResolver().update(uri, done, null, null);
            } catch (Exception e) {
                try { getContentResolver().delete(uri, null, null); } catch (Exception ignored) {}
                throw e;
            }
            // 回读系统实际文件名（系统可能改名防重）
            try (Cursor c = getContentResolver().query(uri,
                    new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst() && c.getString(0) != null) name = c.getString(0);
            } catch (Exception ignored) {}
            si.uri = uri; si.name = name;
            si.displayPath = SaveNames.displayPath(video, name);
        } else {
            File base = getExternalFilesDir(video ? Environment.DIRECTORY_MOVIES
                    : Environment.DIRECTORY_MUSIC);
            File dir = new File(base == null ? getFilesDir() : base, SaveNames.FOLDER);
            if (!dir.exists()) dir.mkdirs();
            Set<String> exist = new HashSet<>();
            File[] fs = dir.listFiles();
            if (fs != null) for (File x : fs) exist.add(x.getName());
            name = SaveNames.uniqueName(name, exist);
            File dst = new File(dir, name);
            copyFile(src, dst);
            si.uri = Uri.fromFile(dst); si.name = name;
            si.displayPath = dst.getAbsolutePath() + "（旧系统存 App 目录）";
        }
        return si;
    }

    void openSavedUri(Uri uri, String name) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, SaveNames.mimeOf(name));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(i, "打开 " + name)); }
        catch (Exception e) { toast("没有能打开这个文件的应用，可去文件管理器 Music 文件夹找"); }
    }

    void openSavedFile(File f) {
        File target = f;
        if (f.getParentFile() == null || (!f.getParentFile().equals(outDir())
                && !f.getParentFile().equals(exportDir()))) {
            target = new File(outDir(), f.getName());
            try { copyFile(f, target); } catch (Exception e) { toast("打开准备失败：" + e.getMessage()); return; }
        }
        openSavedUri(shareUri(target), target.getName());
    }

    void copyText(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            toast("已复制保存路径");
        }
    }

    Uri shareUri(File f) {
        return new Uri.Builder().scheme("content")
                .authority("com.fbi.musiceditor.share")
                .appendPath(f.getName()).build();
    }

    void shareFile(File f) {
        // 分享前确保文件在 cache/out 或导出目录（ShareProvider 只认这两处）
        File target = f;
        if (!f.getParentFile().equals(outDir()) && !f.getParentFile().equals(exportDir())) {
            target = new File(outDir(), f.getName());
            try { copyFile(f, target); } catch (Exception e) { toast("分享准备失败：" + e.getMessage()); return; }
        }
        String mime = mimeOf(target.getName());
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(mime);
        i.putExtra(Intent.EXTRA_STREAM, shareUri(target));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(i, "分享 " + target.getName())); }
        catch (Exception e) { toast("没有可分享的应用"); }
    }

    void shareUriExternal(Uri uri, String name) {
        Intent i = new Intent(Intent.ACTION_SEND);
        String type = getContentResolver().getType(uri);
        i.setType(type == null ? "*/*" : type);
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(i, "分享 " + name)); }
        catch (Exception e) { toast("没有可分享的应用"); }
    }

    String mimeOf(String name) { return SaveNames.mimeOf(name); }

    void copyFile(File src, File dst) throws Exception {
        try (InputStream is = new java.io.FileInputStream(src);
             OutputStream os = new FileOutputStream(dst)) {
            byte[] buf = new byte[65536]; int r;
            while ((r = is.read(buf)) > 0) os.write(buf, 0, r);
        }
    }

    // ---- 导入缓存：SAF Uri 先复制到本地 cache，播放/波形都用本地路径（v1.2） ----
    File importDir() {
        File d = new File(getCacheDir(), "imports");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** 缓存总超限时删最旧的（不删 keep）。 */
    void pruneImports(File keep) {
        File[] fs = importDir().listFiles();
        if (fs == null) return;
        long total = 0;
        for (File f : fs) total += f.length();
        if (!PlayState.needPrune(total)) return;
        java.util.Arrays.sort(fs, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (File f : fs) {
            if (total <= PlayState.CACHE_LIMIT_BYTES) break;
            if (keep != null && f.getAbsolutePath().equals(keep.getAbsolutePath())) continue;
            total -= f.length();
            f.delete();
        }
    }

    interface CopyCb { void on(File f, String err); }

    /**
     * 后台把 SAF Uri 复制到 cache（同 Uri+大小命中已有缓存直接复用）。
     * 超过单文件上限回调 err 明示；进度经 prog 回调（百分比，未知大小 -1）。
     */
    void copyToCache(Uri uri, java.util.function.IntConsumer prog, CopyCb cb) {
        final String name = PlayState.sanitizeName(fileName(uri));
        final long size = fileSize(uri);
        if (size > PlayState.COPY_LIMIT_BYTES) {
            cb.on(null, "文件太大（" + fmtSize(size) + "，超过导入缓存上限 800MB）");
            return;
        }
        String key = Integer.toHexString(String.valueOf(uri).hashCode()) + "_" + size + "_" + name;
        final File dst = new File(importDir(), key);
        if (dst.exists() && size > 0 && dst.length() == size) {
            dst.setLastModified(System.currentTimeMillis());
            cb.on(dst, null);
            return;
        }
        new Thread(() -> {
            File tmp = new File(importDir(), key + ".tmp");
            try (InputStream is = getContentResolver().openInputStream(uri);
                 OutputStream os = new FileOutputStream(tmp)) {
                if (is == null) throw new java.io.IOException("打不开这个文件（权限或文件已被移动）");
                byte[] buf = new byte[131072];
                long copied = 0; int r, lastPct = -2;
                while ((r = is.read(buf)) > 0) {
                    os.write(buf, 0, r);
                    copied += r;
                    if (PlayState.overCopyLimit(copied))
                        throw new java.io.IOException("文件太大，超过导入缓存上限 800MB");
                    int pct = PlayState.copyPercent(copied, size);
                    if (prog != null && pct != lastPct) { lastPct = pct; prog.accept(pct); }
                }
                os.flush();
            } catch (Exception e) {
                tmp.delete();
                final String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                ui.post(() -> cb.on(null, msg));
                return;
            }
            if (dst.exists()) dst.delete();
            if (!tmp.renameTo(dst)) {
                tmp.delete();
                ui.post(() -> cb.on(null, "导入缓存写入失败（存储空间不足？）"));
                return;
            }
            pruneImports(dst);
            ui.post(() -> cb.on(dst, null));
        }).start();
    }

    static AudioAttributes musicAttrs() {
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
    }

    int playerGen = 0; // 结果/第二首试听的看门狗代次
    String playKeyOverride = null;

    /** 本地文件试听：prepareAsync + 5 秒看门狗重试一次，绝不卡「准备中」，不阻塞界面。 */
    void playFile(File f) {
        String key = playKeyOverride != null ? playKeyOverride : f.getAbsolutePath();
        playKeyOverride = null;
        if (player != null && key.equals(playingKey) && player.isPlaying()) {
            player.pause(); toast("已暂停"); return;
        }
        stopPlayer();
        final int myGen = ++playerGen;
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(musicAttrs());
            player.setDataSource(f.getAbsolutePath());
            player.setOnCompletionListener(mp -> { playingKey = ""; });
            player.setOnPreparedListener(mp -> {
                if (myGen != playerGen) return;
                try { mp.start(); playingKey = key; toast("播放中，再点一次暂停"); }
                catch (Exception e) { toast("播放失败：" + e.getMessage()); }
            });
            player.setOnErrorListener((mp, what, extra) -> {
                if (myGen == playerGen) toast("播放失败：" + PlayState.errorText(what, extra));
                return true;
            });
            player.prepareAsync();
            toast("准备播放…");
            ui.postDelayed(() -> {
                if (myGen != playerGen || player == null || player.isPlaying()) return;
                // 5 秒还没响：重试一次（reset 后重新 prepareAsync）
                try {
                    player.reset();
                    player.setAudioAttributes(musicAttrs());
                    player.setDataSource(f.getAbsolutePath());
                    player.prepareAsync();
                    ui.postDelayed(() -> {
                        if (myGen == playerGen && player != null && !player.isPlaying())
                            toast("播放仍无响应，点一次重试；文件可能损坏或格式不支持");
                    }, PlayState.PREPARE_TIMEOUT_MS);
                } catch (Exception e) {
                    toast("播放失败：" + e.getMessage());
                }
            }, PlayState.PREPARE_TIMEOUT_MS);
        } catch (Exception e) {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(shareUri(f), mimeOf(f.getName()));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try { startActivity(i); } catch (Exception e2) { toast("播放失败：" + e.getMessage()); }
        }
    }

    /** Uri 试听（第二首/多文件）：先复制 cache 再播，绕开 SAF provider 兼容问题。 */
    void playUri(Uri uri) {
        String key = String.valueOf(uri);
        if (player != null && key.equals(playingKey) && player.isPlaying()) {
            player.pause(); toast("已暂停"); return;
        }
        toast("导入中，马上播放…");
        copyToCache(uri, null, (f, err) -> {
            if (f == null) { toast("导入失败：" + err); return; }
            playKeyOverride = key;
            playFile(f);
        });
    }

    void stopPlayer() {
        playerGen++;
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            player.release(); player = null; playingKey = "";
        }
    }

    /** 停一切播放：结果试听 + 选段器（离开页面不后台偷放）。 */
    void stopAllPlayback() {
        stopPlayer();
        if (selector != null) { selector.release(); selector = null; }
    }

    @Override protected void onPause() {
        super.onPause();
        if (selector != null) selector.pausePlayback();
        if (player != null && player.isPlaying()) player.pause();
    }

    @Override protected void onDestroy() {
        stopAllPlayback();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (cur != null) { showHome(); return; }
        super.onBackPressed();
    }

    // ---------------- 功能页（通用） ----------------

    void saveCurState() {
        if (cur == null) return;
        SavedState st = new SavedState();
        st.slots = new ArrayList<>(slotUris);
        st.multi = new ArrayList<>(multiUris);
        if (selector != null) selector.syncParams();
        st.params = new HashMap<>(paramVals);
        st.choice = choiceIdx;
        savedStates.put(cur.id, st);
    }

    void openFeature(Features.Feature f) {
        saveCurState(); // 返回/切换不丢已选文件和参数
        stopAllPlayback(); // 先停旧页播放，再建新页选段器（顺序不能反）
        cur = f;
        slotUris.clear(); multiUris.clear(); paramVals.clear();
        for (Features.Param p : f.params) paramVals.put(p.key, p.def);
        choiceIdx = f.choiceDef;
        SavedState st = savedStates.get(f.id);
        if (st != null) {
            slotUris.addAll(st.slots);
            multiUris.addAll(st.multi);
            paramVals.putAll(st.params);
            choiceIdx = st.choice;
        }
        AudioIO.cancelled = false;

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(featureHead(f));
        if (!"cut".equals(f.id)) {
            LinearLayout c = card();
            c.addView(tv(f.desc, 14, cSub, false));
            page.addView(c);
        }

        if ("SPECIAL".equals(f.input)) {
            buildSpecial(f, page);
        } else {
            buildGeneric(f, page);
        }
        page.addView(markFooter());
        setPage(page, "home");
    }

    View featureHead(Features.Feature f) {
        if ("cut".equals(f.id)) {
            LinearLayout head = row();
            head.setPadding(dp(6), dp(8), dp(6), dp(2));
            head.setGravity(Gravity.CENTER_VERTICAL);
            Button back = btn("‹", false);
            back.setTextSize(26);
            back.setOnClickListener(v -> showHome());
            head.addView(back);
            TextView title = tv("剪切音乐", 21, cText, true);
            title.setGravity(Gravity.CENTER);
            head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            Button more = btn("更多", false);
            more.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("更多")
                    .setItems(new String[]{"⚙ 设置（主题等）", "🕘 处理历史", "🎵 回首页"},
                            (d, w) -> {
                                if (w == 0) showSettings();
                                else if (w == 1) showHistory();
                                else showHome();
                            }).show());
            head.addView(more);
            return head;
        }
        LinearLayout head = row();
        head.setPadding(dp(10), dp(10), dp(10), 0);
        Button back = btn("← 返回", false);
        back.setOnClickListener(v -> showHome());
        head.addView(back);
        head.addView(tv(f.icon + " " + f.name, 24, cAccent, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        Button gear = btn("⚙", false);
        gear.setOnClickListener(v -> showSettings());
        head.addView(gear);
        return head;
    }

    /** 参数滑杆区（选中/数值醒目）。 */
    void addParams(LinearLayout host, Features.Feature f) {
        addParams(host, f, null);
    }

    /** skipKeys 里的参数不画滑杆（v1.1 起止/插入点改由播放选段器管）。 */
    void addParams(LinearLayout host, Features.Feature f, java.util.Set<String> skipKeys) {
        if (f.choices != null) {
            host.addView(tv(f.choiceLabel, 16, cText, true));
            LinearLayout crow = row();
            Button[] cbtns = new Button[f.choices.length];
            for (int i = 0; i < f.choices.length; i++) {
                final int idx = i;
                Button b = btn(f.choices[i], idx == choiceIdx);
                cbtns[i] = b;
                b.setOnClickListener(v -> {
                    choiceIdx = idx;
                    if (onChoiceChanged != null) onChoiceChanged.run();
                    for (int j = 0; j < cbtns.length; j++) {
                        boolean sel = j == idx;
                        cbtns[j].setTextColor(sel ? Color.WHITE : cAccent);
                        GradientDrawable g = round(sel ? cAccent : cCard, 12);
                        if (!sel) g.setStroke(dp(1), cAccent);
                        cbtns[j].setBackground(g);
                    }
                });
                crow.addView(b);
            }
            host.addView(crow);
        }
        for (Features.Param p : f.params) {
            if (skipKeys != null && skipKeys.contains(p.key)) continue;
            LinearLayout prow = row();
            prow.addView(tv(p.label, 16, cText, false), new LinearLayout.LayoutParams(0, -2, 1));
            TextView val = tv(fmtParam(p, paramVals.get(p.key)), 20, cAccent, true);
            prow.addView(val);
            host.addView(prow);
            SeekBar sb = new SeekBar(this);
            sb.setMax(1000);
            sb.setProgress((int) ((p.def - p.min) * 1000 / (p.max - p.min)));
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar s, int prog, boolean user) {
                    double v = p.min + (p.max - p.min) * prog / 1000.0;
                    if (p.integer) v = Math.round(v);
                    paramVals.put(p.key, v);
                    val.setText(fmtParam(p, v));
                }
                public void onStartTrackingTouch(SeekBar s) {}
                public void onStopTrackingTouch(SeekBar s) {}
            });
            host.addView(sb);
            // 数字输入（精确填秒数等）
            LinearLayout erow = row();
            EditText et = new EditText(this);
            et.setHint("精确输入" + p.label + "（" + p.unit + "）");
            et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                    | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                    | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
            et.setTextColor(cText); et.setHintTextColor(cSub);
            et.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            erow.addView(et);
            Button ok = btn("确定", false);
            ok.setOnClickListener(v -> {
                try {
                    double vv = Double.parseDouble(et.getText().toString().trim());
                    if (vv < p.min || vv > p.max) { toast(p.label + "范围 " + p.min + " ~ " + p.max + p.unit); return; }
                    paramVals.put(p.key, vv);
                    val.setText(fmtParam(p, vv));
                    sb.setProgress((int) ((vv - p.min) * 1000 / (p.max - p.min)));
                } catch (Exception e) { toast("请输入数字"); }
            });
            erow.addView(ok);
            host.addView(erow);
        }
    }

    String fmtParam(Features.Param p, double v) {
        if (p.integer) return ((int) Math.round(v)) + p.unit;
        if (Math.abs(v - Math.round(v)) < 0.005) return ((int) Math.round(v)) + p.unit;
        return String.format(Locale.CHINA, "%.2f%s", v, p.unit);
    }

    /** 进度区 + 开始/取消，返回开始按钮。 */
    Button addProgressArea(LinearLayout host, String startLabel) {
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(View.GONE);
        host.addView(progressBar);
        progressText = tv("", 14, cAccent, false);
        host.addView(progressText);
        LinearLayout brow = row();
        Button start = btn(startLabel, true);
        start.setTextSize(18);
        brow.addView(start);
        Button cancel = btn("取消", false);
        cancel.setOnClickListener(v -> { AudioIO.cancelled = true; toast("正在取消…"); });
        brow.addView(cancel);
        host.addView(brow);
        resultHost = new LinearLayout(this);
        resultHost.setOrientation(LinearLayout.VERTICAL);
        host.addView(resultHost);
        return start;
    }

    void setProgress(int pct, String msg) {
        ui.post(() -> {
            if (progressBar != null) {
                progressBar.setVisibility(View.VISIBLE);
                progressBar.setProgress(Math.max(0, Math.min(100, pct)));
            }
            if (progressText != null) progressText.setText(msg + " " + pct + "%");
        });
    }

    interface BgTask { void run() throws Exception; }

    void runBg(BgTask task, Runnable onDone) {
        if (busy) { toast("正在处理中，请等一下或点取消"); return; }
        busy = true;
        AudioIO.cancelled = false;
        setProgress(1, "开始…");
        new Thread(() -> {
            String err = null;
            try { task.run(); }
            catch (Exception e) { err = e.getMessage() == null ? String.valueOf(e) : e.getMessage(); }
            final String ferr = err;
            ui.post(() -> {
                busy = false;
                if (progressBar != null) progressBar.setVisibility(View.GONE);
                if (ferr != null) {
                    if (progressText != null) progressText.setText("");
                    toast("失败：" + ferr);
                } else {
                    if (progressText != null) progressText.setText("完成 ✓");
                    if (onDone != null) onDone.run();
                }
            });
        }).start();
    }

    void buildGeneric(Features.Feature f, LinearLayout page) {
        LinearLayout c = card();
        // 文件槽位
        List<String[]> slots = new ArrayList<>(); // [label, mime, multi?]
        switch (f.input) {
            case "A1": slots.add(new String[]{"选择音频", "audio/*", "0"}); break;
            case "A2":
                slots.add(new String[]{"选择第一首音频", "audio/*", "0"});
                slots.add(new String[]{"选择第二首音频", "audio/*", "0"});
                break;
            case "AM": slots.add(new String[]{"选择多首音频（可多选）", "audio/*", "1"}); break;
            case "V1": slots.add(new String[]{"选择视频", "video/*", "0"}); break;
            case "V2":
                slots.add(new String[]{"选择视频", "video/*", "0"});
                slots.add(new String[]{"选择音频（新音轨）", "audio/*", "0"});
                break;
            case "VM": slots.add(new String[]{"选择多个视频（可多选）", "video/*", "1"}); break;
            case "IMG": slots.add(new String[]{"选择图片（可多选）", "image/*", "1"}); break;
            case "NONE": break;
        }
        // v1.1 播放选段器/播放器：全部导入类功能都有（原版操作流：导入→播放预览→调参）
        final int selMode = selectorModeOf(f);
        RangeSelector sel = null;
        if (selMode > 0) {
            sel = new RangeSelector(f, selMode);
            selector = sel;
        }
        final RangeSelector selRef = sel;
        if ("video_crop".equals(f.id) && sel != null) {
            final int[][] ratios = {{1, 1}, {9, 16}, {16, 9}, {4, 3}};
            onChoiceChanged = () -> selRef.setCropRatio(ratios[choiceIdx][0], ratios[choiceIdx][1]);
        } else {
            onChoiceChanged = null;
        }
        final boolean isMulti = "AM".equals(f.input) || "VM".equals(f.input) || "IMG".equals(f.input);
        final LinearLayout multiHost = new LinearLayout(this);
        multiHost.setOrientation(LinearLayout.VERTICAL);
        final Runnable[] renderMulti = new Runnable[1];
        final boolean isCut = "cut".equals(f.id);
        TextView[] slotInfo = new TextView[slots.size()];
        final Button[] pickBtns = new Button[slots.size()];
        for (int i = 0; i < slots.size(); i++) {
            final int idx = i;
            String[] s = slots.get(i);
            Button pickBtn = btn(s[0], true);
            pickBtns[i] = pickBtn;
            if (isCut) { // 照截图文件卡：🎵 文件名 ›，点可换文件
                pickBtn.setText("🎵 点击导入音乐  ›");
                pickBtn.setTextColor(cText);
                pickBtn.setTextSize(16);
                pickBtn.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
                pickBtn.setSingleLine(true);
                GradientDrawable fg = round(cCard, 12);
                fg.setStroke(dp(1), cAccent);
                pickBtn.setBackground(fg);
                pickBtn.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(52)));
            }
            c.addView(pickBtn);
            slotInfo[i] = tv("未选择", 13, cSub, false);
            if (isCut) slotInfo[i].setVisibility(View.GONE);
            c.addView(slotInfo[i]);
            if (isMulti) {
                c.addView(tv("已选文件可单独试听/预览、↑↓调顺序、删除，顺序就是处理顺序：",
                        13, cAccent, false));
                c.addView(multiHost);
            }
            // 第二槽位单独试听（混音/闪避/植入/换音轨的第二首）
            if (idx == 1) {
                Button audition = btn("▶ 试听第二首", false);
                audition.setOnClickListener(v -> {
                    if (slotUris.size() < 2 || slotUris.get(1) == null) { toast("先选第二首"); return; }
                    if (selector != null) selector.pausePlayback();
                    playUri(slotUris.get(1));
                });
                c.addView(audition);
            }
            pickBtn.setOnClickListener(v -> pick(s[1], "1".equals(s[2]), uris -> {
                if ("1".equals(s[2])) {
                    multiUris.clear(); multiUris.addAll(uris);
                    slotInfo[idx].setText("已选 " + uris.size() + " 个（顺序可调）");
                    if (renderMulti[0] != null) renderMulti[0].run();
                    if (selRef != null && !uris.isEmpty()) selRef.load(uris.get(0));
                } else {
                    while (slotUris.size() <= idx) slotUris.add(null);
                    slotUris.set(idx, uris.get(0));
                    slotInfo[idx].setText(describeUri(uris.get(0)));
                    if (isCut && idx == 0)
                        pickBtns[0].setText("🎵 " + fileName(uris.get(0)) + "  ›");
                    if (idx == 0 && selRef != null) selRef.load(uris.get(0));
                }
            }));
        }
        if (isMulti) {
            renderMulti[0] = () -> renderMultiList(f, multiHost, selRef, slotInfo[0]);
            renderMulti[0].run();
        }
        if (sel != null) c.addView(sel.rootView);
        if ("video_crop".equals(f.id) && onChoiceChanged != null) onChoiceChanged.run();
        java.util.Set<String> skip = null;
        if (isCut) skip = new java.util.HashSet<>(java.util.Arrays.asList(
                "start", "end", "cutmode", "fi_ms", "fo_ms")); // 模式/淡入淡出在选段器里照截图排
        else if (selMode == 1) skip = new java.util.HashSet<>(java.util.Arrays.asList("start", "end"));
        else if (selMode == 2) skip = new java.util.HashSet<>(java.util.Arrays.asList("at"));
        addParams(c, f, skip);
        // 音效/音频类：原声 vs 效果片段试听对比（非实时，渲染前20秒，界面明示）
        if (!isCut && ("A1".equals(f.input) || "A2".equals(f.input) || "AM".equals(f.input)))
            addEffectPreview(c, f, selRef);
        Button start = addProgressArea(c, isCut ? "保存" : "开始处理");
        if (isCut) { // 底部大粉红保存按钮（照截图）
            start.setTextSize(20);
            start.setLayoutParams(new LinearLayout.LayoutParams(0, dp(56), 3));
        }
        page.addView(c);
        start.setOnClickListener(v -> startGeneric(f));
        // 返回不丢：恢复上次已选文件时自动加载播放器
        if (sel != null && !slotUris.isEmpty() && slotUris.get(0) != null) {
            if (slotInfo.length > 0) slotInfo[0].setText(describeUri(slotUris.get(0)));
            if (isCut && pickBtns.length > 0)
                pickBtns[0].setText("🎵 " + fileName(slotUris.get(0)) + "  ›");
            sel.load(slotUris.get(0));
        } else if (sel != null && isMulti && !multiUris.isEmpty()) {
            sel.load(multiUris.get(0));
        }
        if (slotUris.size() > 1 && slotUris.get(1) != null && slotInfo.length > 1)
            slotInfo[1].setText(describeUri(slotUris.get(1)));
    }

    /** 多文件列表：每项试听/预览、上移、下移、删除（图片带缩略图点开大图）。 */
    void renderMultiList(Features.Feature f, LinearLayout host, RangeSelector sel, TextView info) {
        host.removeAllViews();
        if (info != null)
            info.setText(multiUris.isEmpty() ? "未选择" : "已选 " + multiUris.size() + " 个（顺序可调）");
        for (int i = 0; i < multiUris.size(); i++) {
            final int idx = i;
            Uri u = multiUris.get(i);
            LinearLayout r = row();
            r.setBackground(round(withAlpha(cAccent, 0x12), 10));
            r.setPadding(dp(6), dp(4), dp(6), dp(4));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.setMargins(0, dp(3), 0, dp(3));
            r.setLayoutParams(rlp);
            if ("IMG".equals(f.input)) {
                ImageView iv = new ImageView(this);
                iv.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                loadThumb(iv, u);
                iv.setOnClickListener(v -> showBigImage(u));
                r.addView(iv);
            }
            TextView name = tv((i + 1) + ". " + fileName(u), 14, cText, false);
            name.setMaxLines(2);
            r.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            if (!"IMG".equals(f.input)) {
                Button play = smallBtn2("▶试听");
                play.setOnClickListener(v -> {
                    if (sel != null) sel.load(u);
                    else playUri(u);
                });
                r.addView(play);
            }
            Button up = smallBtn2("↑");
            up.setOnClickListener(v -> {
                if (RangeSel.moveItem(multiUris, idx, idx - 1))
                    renderMultiList(f, host, sel, info);
            });
            r.addView(up);
            Button down = smallBtn2("↓");
            down.setOnClickListener(v -> {
                if (RangeSel.moveItem(multiUris, idx, idx + 1))
                    renderMultiList(f, host, sel, info);
            });
            r.addView(down);
            Button del = smallBtn2("删除");
            del.setOnClickListener(v -> {
                multiUris.remove(idx);
                renderMultiList(f, host, sel, info);
                toast("已删除，剩 " + multiUris.size() + " 个");
            });
            r.addView(del);
            host.addView(r);
        }
    }

    Button smallBtn2(String s) {
        Button b = btn(s, false);
        b.setTextSize(13);
        b.setPadding(dp(8), dp(6), dp(8), dp(6));
        return b;
    }

    void loadThumb(ImageView iv, Uri u) {
        new Thread(() -> {
            try (InputStream is = getContentResolver().openInputStream(u)) {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inSampleSize = 8;
                android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(is, null, o);
                if (bm != null) ui.post(() -> iv.setImageBitmap(bm));
            } catch (Exception ignored) {}
        }).start();
    }

    void showBigImage(Uri u) {
        ImageView iv = new ImageView(this);
        iv.setAdjustViewBounds(true);
        iv.setImageURI(u);
        new android.app.AlertDialog.Builder(this)
                .setTitle(fileName(u)).setView(iv)
                .setPositiveButton("关闭", null).show();
    }

    /** 原声 / 效果试听 A/B：效果为渲染片段（前20秒或选段附近），非实时，明示。 */
    void addEffectPreview(LinearLayout host, Features.Feature f, RangeSelector sel) {
        host.addView(tv("试听对比（效果是渲染一小段试听，不是实时；调完参数再点一次听新效果）：",
                13, cAccent, false));
        LinearLayout r = row();
        Button origBtn = btn("原声", true);
        Button effBtn = btn("🎧 试听效果", false);
        origBtn.setOnClickListener(v -> {
            styleAb(origBtn, effBtn, true);
            stopPlayer();
            if (sel != null && sel.uri != null) {
                if (!sel.playing) sel.togglePlay();
            } else if (!slotUris.isEmpty() && slotUris.get(0) != null) playUri(slotUris.get(0));
            else if (!multiUris.isEmpty()) playUri(multiUris.get(0));
            else toast("先导入音乐");
        });
        effBtn.setOnClickListener(v -> {
            styleAb(origBtn, effBtn, false);
            previewEffect(f, sel);
        });
        r.addView(origBtn, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(effBtn, new LinearLayout.LayoutParams(0, -2, 1));
        host.addView(r);
    }

    void styleAb(Button orig, Button eff, boolean origOn) {
        orig.setTextColor(origOn ? Color.WHITE : cAccent);
        orig.setBackground(round(origOn ? cAccent : cCard, 12));
        eff.setTextColor(origOn ? cAccent : Color.WHITE);
        eff.setBackground(round(origOn ? cCard : cAccent, 12));
    }

    void previewEffect(Features.Feature f, RangeSelector sel) {
        boolean hasInput = (!slotUris.isEmpty() && slotUris.get(0) != null) || !multiUris.isEmpty();
        if (!hasInput) { toast("先导入音乐"); return; }
        if (("A2".equals(f.input)) && (slotUris.size() < 2 || slotUris.get(1) == null)) {
            toast("两个文件都要选才能试听效果"); return;
        }
        if (sel != null) { sel.pausePlayback(); sel.syncParams(); }
        stopPlayer();
        final Map<String, Double> params = new HashMap<>(paramVals);
        final int choice = choiceIdx;
        final List<Uri> slots = new ArrayList<>(slotUris);
        final List<Uri> multi = new ArrayList<>(multiUris);
        final double selStart = sel != null ? sel.sel.start : 0;
        final double selEnd = sel != null ? sel.sel.end : 0;
        final double point = sel != null ? sel.pointSec : 5;
        final int selMode = sel != null ? sel.mode : 0;
        final List<File> outFile = new ArrayList<>();
        final String[] note = {""};
        runBg(() -> {
            List<Dsp.Pcm> pcms = new ArrayList<>();
            if ("AM".equals(f.input)) {
                for (Uri u : multi) pcms.add(AudioIO.decode(this, u, this::setProgress));
            } else {
                for (Uri u : slots) if (u != null) pcms.add(AudioIO.decode(this, u, this::setProgress));
            }
            // 只渲染一小段：普通取前20秒；选段类取选段附近；植入取插入点附近
            double dur = pcms.isEmpty() ? 0 : pcms.get(0).seconds();
            Map<String, Double> p = new HashMap<>(params);
            if (!pcms.isEmpty()) {
                if (selMode == 1) {
                    double[] w = RangeSel.previewWindow(dur, selStart, selEnd, 25);
                    pcms.set(0, Dsp.cut(pcms.get(0), w[0], Math.min(dur, w[0] + 25)));
                    p.put("start", w[1]); p.put("end", w[2]);
                    note[0] = "选段附近片段";
                } else if (selMode == 2) {
                    double[] w = RangeSel.previewPointWindow(dur, point, 25);
                    pcms.set(0, Dsp.cut(pcms.get(0), w[0], Math.min(dur, w[0] + 25)));
                    p.put("at", w[1]);
                    note[0] = "插入点附近片段";
                } else {
                    for (int i = 0; i < pcms.size(); i++)
                        if (pcms.get(i).seconds() > 20)
                            pcms.set(i, Dsp.cut(pcms.get(i), 0, 20));
                    note[0] = "前20秒片段";
                }
            }
            setProgress(92, "渲染试听片段…");
            List<Features.NamedPcm> outs = Features.processAudio(f, pcms, p, choice);
            // 分离类双版本：试听伴奏版；分割试听第一段
            Features.NamedPcm pick = outs.get(0);
            if ("vocal".equals(f.id) && outs.size() > 1) {
                pick = outs.get(1);
                note[0] += " · 伴奏版（人声版处理后在结果里切换试听）";
            } else if (outs.size() > 1) {
                note[0] += " · " + pick.name + "（共" + outs.size() + "个结果，处理后逐个试听）";
            }
            File file = new File(outDir(), "preview_effect.wav");
            try (FileOutputStream fos = new FileOutputStream(file)) {
                fos.write(Wav.encode(pick.pcm, "试听效果", MARK, "音乐剪辑工具", MARK));
            }
            outFile.add(file);
            setProgress(100, "完成");
        }, () -> {
            if (!outFile.isEmpty()) {
                toast("效果试听：" + note[0]);
                playFile(outFile.get(0));
            }
        });
    }

    void startGeneric(Features.Feature f) {
        // 校验输入
        boolean isVideo = f.input.startsWith("V") || "IMG".equals(f.input);
        if (("A1".equals(f.input) || "V1".equals(f.input))
                && (slotUris.isEmpty() || slotUris.get(0) == null)) { toast("先选择文件"); return; }
        if (("A2".equals(f.input) || "V2".equals(f.input))
                && (slotUris.size() < 2 || slotUris.get(0) == null || slotUris.get(1) == null)) {
            toast("两个文件都要选"); return;
        }
        if (("AM".equals(f.input) || "VM".equals(f.input)) && multiUris.size() < 2) {
            toast("至少选 2 个文件"); return;
        }
        if ("IMG".equals(f.input) && multiUris.isEmpty()) { toast("先选图片"); return; }

        // 处理开始先停选段播放，起止以选段器为准（精确 1 毫秒）
        if (selector != null) {
            selector.pausePlayback();
            String err = selector.syncAndValidate();
            if (err != null) {
                toast(err.contains("淡入") ? err : err + "，已自动纠正，请确认选段");
                return;
            }
        }
        final Map<String, Double> params = new HashMap<>(paramVals);
        final int choice = choiceIdx;
        final List<Uri> slots = new ArrayList<>(slotUris);
        final List<Uri> multi = new ArrayList<>(multiUris);
        final List<File> resultFiles = new ArrayList<>();
        final List<String> resultNames = new ArrayList<>();
        String srcName = !slots.isEmpty() && slots.get(0) != null ? fileName(slots.get(0))
                : (!multi.isEmpty() ? fileName(multi.get(0)) : f.name);

        runBg(() -> {
            AudioIO.Progress prog = this::setProgress;
            if (!isVideo) {
                List<Dsp.Pcm> pcms = new ArrayList<>();
                if ("NONE".equals(f.input)) {
                    // 无输入
                } else if ("AM".equals(f.input)) {
                    for (Uri u : multi) pcms.add(AudioIO.decode(this, u, prog));
                } else {
                    for (Uri u : slots) if (u != null) pcms.add(AudioIO.decode(this, u, prog));
                }
                setProgress(92, "处理中…");
                List<Features.NamedPcm> outs = Features.processAudio(f, pcms, params, choice);
                // 格式转换/Opus解码按页面选的目标格式，其余按设置里的保存格式（默认 MP3）
                String fmt = outFormat();
                if ("format".equals(f.id) || "opus".equals(f.id))
                    fmt = new String[]{"mp3", "wav", "m4a"}[Math.max(0, Math.min(2, choice))];
                for (Features.NamedPcm o : outs) {
                    String name = SaveNames.resultName(srcName, f.name,
                            outs.size() > 1 ? o.name : null, stampNow(), fmt);
                    File file = new File(outDir(), name);
                    encodeAudio(o.pcm, fmt, file, SaveNames.stripExt(name));
                    resultFiles.add(file);
                    resultNames.add(o.name + " · " + Features.fmtSec(o.pcm.seconds())
                            + " · " + o.pcm.sr + "Hz " + (o.pcm.ch == 1 ? "单声道" : "立体声")
                            + " · " + fmt.toUpperCase(Locale.ROOT)
                            + ("mp3".equals(fmt) ? " " + mp3Bitrate() + "kbps" : ""));
                }
            } else {
                File out;
                switch (f.id) {
                    case "video_extract":
                        out = AudioIO.extractAudio(this, slots.get(0), outDir(), prog); break;
                    case "video_mux":
                        out = AudioIO.muxAv(this, slots.get(0), slots.get(1), outDir(), prog); break;
                    case "video_reverse":
                        out = AudioIO.reverseVideo(this, slots.get(0), outDir(), prog); break;
                    case "video_speed":
                        out = AudioIO.trimOrSpeedVideo(this, slots.get(0), outDir(), 0, 0,
                                params.getOrDefault("speed", 1.5), choice == 0, prog); break;
                    case "video_cut":
                        out = AudioIO.trimOrSpeedVideo(this, slots.get(0), outDir(),
                                params.getOrDefault("start", 0.0), params.getOrDefault("end", 0.0),
                                1.0, true, prog); break;
                    case "video_crop": {
                        int[][] ratios = {{1, 1}, {9, 16}, {16, 9}, {4, 3}};
                        out = AudioIO.cropVideo(this, slots.get(0),
                                ratios[choice][0], ratios[choice][1], outDir(), prog); break;
                    }
                    case "video_concat":
                        out = AudioIO.concatVideos(this, multi, outDir(), prog); break;
                    case "video_album":
                        out = AudioIO.albumVideo(this, multi, params.getOrDefault("per", 3.0), outDir(), prog); break;
                    default: throw new Exception("未知视频功能");
                }
                // 改名为带记号的文件名
                String ext = out.getName().substring(out.getName().lastIndexOf('.') + 1);
                File renamed = new File(outDir(),
                        SaveNames.resultName(srcName, f.name, null, stampNow(), ext));
                if (out.renameTo(renamed)) out = renamed;
                resultFiles.add(out);
                resultNames.add(f.name + " · " + fmtSize(out.length()));
            }
            setProgress(100, "完成");
        }, () -> showResults(f, srcName, resultFiles, resultNames));
    }

    String stampName(String base, String ext) {
        String ts = new SimpleDateFormat("MMdd_HHmmss", Locale.CHINA).format(new Date());
        return base.replaceAll("[\\\\/:*?\"<>|]", "_") + "_" + ts + "_" + MARK + "." + ext;
    }

    /** 成功页：自动保存到 Music/Movies 公共文件夹，醒目显示完整保存位置。 */
    void showResults(Features.Feature f, String srcName, List<File> files, List<String> names) {
        if (resultHost == null) return;
        resultHost.removeAllViews();
        resultHost.addView(tv("✓ 处理完成，正在保存…", 20, cAccent, true));
        final TextView[] statusTvs = new TextView[files.size()];
        final SavedInfo[] saved = new SavedInfo[files.size()];
        final File[] finalFiles = new File[files.size()];
        for (int i = 0; i < files.size(); i++) {
            final int idx = i;
            File file = files.get(i);
            finalFiles[i] = file;
            LinearLayout rc = new LinearLayout(this);
            rc.setOrientation(LinearLayout.VERTICAL);
            rc.setBackground(round(withAlpha(cAccent, 0x18), 12));
            rc.setPadding(dp(10), dp(8), dp(10), dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, dp(4), 0, dp(4));
            rc.setLayoutParams(lp);
            rc.addView(tv(names.get(i), 16, cText, true));
            rc.addView(tv(file.getName() + " · " + fmtSize(file.length()), 12, cSub, false));
            TextView status = tv("⏳ 正在保存到 "
                    + (SaveNames.isVideoName(file.getName())
                        ? SaveNames.VIDEO_REL : SaveNames.AUDIO_REL) + " …", 17, cAccent, true);
            status.setTextIsSelectable(true);
            statusTvs[i] = status;
            rc.addView(status);
            if (file.getName().endsWith(".mp4")) {
                VideoView vv = new VideoView(this);
                vv.setVideoPath(file.getAbsolutePath());
                vv.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(220)));
                vv.setOnClickListener(v -> { if (vv.isPlaying()) vv.pause(); else vv.start(); });
                rc.addView(vv);
                rc.addView(tv("点画面播放/暂停", 12, cSub, false));
            }
            LinearLayout row1 = row();
            Button open = btn("打开文件", true);
            open.setOnClickListener(v -> {
                if (saved[idx] != null) openSavedUri(saved[idx].uri, saved[idx].name);
                else openSavedFile(finalFiles[idx]);
            });
            row1.addView(open);
            Button play = btn("▶ 试听/播放", false);
            play.setOnClickListener(v -> playFile(finalFiles[idx]));
            row1.addView(play);
            Button share = btn("分享", false);
            share.setOnClickListener(v -> {
                if (saved[idx] != null) shareUriExternal(saved[idx].uri, saved[idx].name);
                else shareFile(finalFiles[idx]);
            });
            row1.addView(share);
            rc.addView(row1);
            LinearLayout row2 = row();
            Button copyPath = btn("复制保存路径", false);
            copyPath.setOnClickListener(v -> copyText("保存路径",
                    saved[idx] != null ? saved[idx].displayPath : finalFiles[idx].getAbsolutePath()));
            row2.addView(copyPath);
            Button elsewhere = btn("换位置保存到…", false);
            elsewhere.setOnClickListener(v -> createDoc(finalFiles[idx].getName(),
                    mimeOf(finalFiles[idx].getName()), () -> runBg(
                            () -> AudioIO.copyTo(this, finalFiles[idx], exportUri),
                            () -> toast("已保存到你选的位置：" + finalFiles[idx].getName()))));
            row2.addView(elsewhere);
            Button retry = btn("重试保存", false);
            retry.setOnClickListener(v -> saveOneResult(f, srcName, files, idx, statusTvs, saved, finalFiles));
            row2.addView(retry);
            rc.addView(row2);
            resultHost.addView(rc);
        }
        resultHost.addView(tv("找文件：打开手机「文件管理器」→ Music → 音乐剪辑工具"
                + "（视频在 Movies → 音乐剪辑工具）。保存格式/码率在 ⚙设置 里改。", 13, cSub, false));
        LinearLayout doneRow = row();
        Button again = btn("再做一个", true);
        again.setOnClickListener(v -> openFeature(f));
        doneRow.addView(again, new LinearLayout.LayoutParams(0, -2, 1));
        Button home = btn("回首页", false);
        home.setOnClickListener(v -> showHome());
        doneRow.addView(home, new LinearLayout.LayoutParams(0, -2, 1));
        resultHost.addView(doneRow);
        // 自动保存全部结果到公共文件夹
        runBg(() -> {
            for (int i = 0; i < files.size(); i++)
                saveOneResultSync(f, srcName, files.get(i), i, statusTvs, saved, finalFiles);
        }, null);
    }

    void saveOneResult(Features.Feature f, String srcName, List<File> files, int idx,
                       TextView[] statusTvs, SavedInfo[] saved, File[] finalFiles) {
        runBg(() -> saveOneResultSync(f, srcName, files.get(idx), idx, statusTvs, saved, finalFiles), null);
    }

    /** 单个结果：WAV 临时结果先按保存格式转 MP3/M4A，再存公共目录；成败都写历史。 */
    void saveOneResultSync(Features.Feature f, String srcName, File file, int idx,
                           TextView[] statusTvs, SavedInfo[] saved, File[] finalFiles) {
        try {
            File toSave = file;
            String fmt = outFormat();
            if (file.getName().toLowerCase(Locale.ROOT).endsWith(".wav") && !"wav".equals(fmt)) {
                String name = SaveNames.resultName(srcName, f.name, null, stampNow(), fmt);
                File conv = new File(outDir(), name);
                setProgress(50, "转成 " + fmt.toUpperCase(Locale.ROOT) + " 保存…");
                String title = SaveNames.stripExt(file.getName())
                        .replace("_" + MARK, "").replaceAll("_\\d{4}_\\d{6}$", "");
                encodeAudio(Wav.decode(readFileBytes(file)), fmt, conv,
                        title.isEmpty() ? SaveNames.stripExt(name) : title);
                toSave = conv;
            }
            finalFiles[idx] = toSave;
            SavedInfo si = saveToPublic(toSave, toSave.getName());
            saved[idx] = si;
            addHistory(f.name, srcName, si.name, si.uri.toString(), si.displayPath);
            ui.post(() -> {
                if (idx < statusTvs.length && statusTvs[idx] != null)
                    statusTvs[idx].setText("✅ 已保存到 " + si.displayPath);
            });
        } catch (Exception e) {
            String msg = e.getMessage() == null ? String.valueOf(e) : e.getMessage();
            addHistory(f.name, srcName, file.getName(), file.getAbsolutePath(),
                    "未保存到公共目录（还在App缓存）：" + file.getAbsolutePath());
            ui.post(() -> {
                if (idx < statusTvs.length && statusTvs[idx] != null)
                    statusTvs[idx].setText("⚠️ 保存失败：" + msg
                            + "\n点「重试保存」或「换位置保存到…」自己选文件夹");
                toast("保存失败：" + msg);
            });
        }
    }

    byte[] readFileBytes(File f) throws Exception {
        try (InputStream is = new java.io.FileInputStream(f);
             java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream()) {
            byte[] buf = new byte[65536]; int r;
            while ((r = is.read(buf)) > 0) o.write(buf, 0, r);
            return o.toByteArray();
        }
    }

    // ---------------- v1.1 播放选段器 ----------------

    /**
     * 1=起止选段（剪切/分段变调/分段音量/视频剪切），2=单点（植入插入位置），
     * 3=播放器（其余全部导入类：边听边调/预览原视频），0=不用（空白音乐等无导入）。
     */
    static int selectorModeOf(Features.Feature f) {
        switch (f.id) {
            case "cut": case "segpitch": case "segvol": case "video_cut": return 1;
            case "insert": return 2;
            default:
                if ("A1".equals(f.input) || "A2".equals(f.input) || "AM".equals(f.input)
                        || "V1".equals(f.input) || "V2".equals(f.input) || "VM".equals(f.input))
                    return 3;
                return 0;
        }
    }

    /**
     * 边播边选（v1.4 照原版剪切页）：结束粉红针在波形上方、开始粉红针在下方，
     * 拖针定起止（毫秒精度），分/秒/毫秒加减，改动时间自动试听，播放卡只播选段。
     * 数值规则全在 RangeSel（纯 Java 单测覆盖），这里只管播放与绘制。
     * 原版 Cut 页交互可参考但代码是别人的且加了密，本组件为自研实现。
     */
    class RangeSelector {
        final Features.Feature feat;
        final int mode; // 1 起止 / 2 单点
        final LinearLayout rootView;
        final TextView fileTv, curTv, totalTv, selTv, startTv, endTv, statusTv;
        final Button playBtn, loopBtn, previewBtn, retryBtn;
        final SeekBar seek;
        final WaveView wave;
        final EditText startEt, endEt;
        // v1.4 原版剪切页控件
        final TextView elapsedTv, selLenTv, modeHintTv;
        final TextView[] startNum = new TextView[3], endNum = new TextView[3];
        final Button autoPlayBtn;
        final Button[] modeBtns = new Button[3];
        final EditText fadeInEt, fadeOutEt;
        boolean autoPlay = true;   // 改动时间自动播放（默认开启，记住选择）
        int cutMode = 0;           // 0正常 1快速 2高精度（仅剪切页）
        double fadeInMs = 0, fadeOutMs = 0;
        Runnable repeatRun;        // +/- 长按连加

        RangeSel sel = new RangeSel(0, 0, 0.1);
        double pointSec = 5;          // mode2 插入点
        double duration = 0;
        double playPos = 0;
        MediaPlayer mp;
        boolean prepared = false, playing = false, preview = false, loop = false;
        boolean draggingSeek = false, released = false, playFailed = false;
        final PlayState ps = new PlayState(); // 导入/准备/就绪/失败状态机+看门狗
        int gen = 0;                  // 与 ps.gen 同步，作废旧波形/复制线程
        Uri uri;
        File cacheFile;               // 导入后本地 cache 文件，播放/波形都用它
        String waveState = "导入音乐后这里显示波形";
        boolean pendingPreview = false; // 准备中点了试听选段：就绪后自动试听
        boolean pendingAuditionEnd = false; // 准备中松开结束针：就绪后播结束前3秒
        boolean endAudition = false;   // 正在播结束前2秒：到结束线自动停（不循环）
        final Runnable watchdog = new Runnable() {
            @Override public void run() {
                if (released) return;
                int act = ps.watchdog(gen, System.currentTimeMillis());
                if (act == 1) {
                    setStatus("播放器 5 秒没响应，正在自动重试…");
                    startPlayer(gen);
                } else if (act == 2) {
                    playFailed = true;
                    setStatus("播放失败：" + ps.error + "。点「重试播放」再试，或用数字输入选段，处理不受影响。");
                    updateAll();
                    return;
                }
                if (ps.isBusy()) ui.postDelayed(this, 500);
            }
        };
        SurfaceView surfaceView;      // 视频类内嵌预览画面
        CropOverlay cropOverlay;      // 视频裁剪比例框
        boolean isVideoFeat() {
            return feat.input.startsWith("V") || "video_stt".equals(feat.id);
        }

        final Runnable ticker = new Runnable() {
            @Override public void run() {
                if (released || mp == null) return;
                if (prepared) {
                    try {
                        if (playing) playPos = mp.getCurrentPosition() / 1000.0;
                    } catch (Exception ignored) {}
                    if (playing && preview && mode == 1 && sel.previewReachedEnd(playPos)) {
                        if (endAudition) {
                            endAudition = false;
                            pausePlayback();
                            playPos = sel.end;
                            setStatus("结束位置 " + RangeSel.fmtMs(sel.end)
                                    + "（选段 " + RangeSel.fmtMs(sel.start) + " → "
                                    + RangeSel.fmtMs(sel.end) + "）");
                        } else if (loop) {
                            seekTo(sel.previewLoopTarget(), true);
                        } else {
                            pausePlayback();
                            playPos = sel.end;
                            setStatus("试听选段结束（" + RangeSel.fmtMs(sel.start)
                                    + " → " + RangeSel.fmtMs(sel.end) + "）");
                        }
                    }
                    updateTimeUi();
                }
                ui.postDelayed(this, 50);
            }
        };

        RangeSelector(Features.Feature f, int mode) {
            this.feat = f; this.mode = mode;
            autoPlay = prefs.getBoolean("autoplay", true);
            cutMode = (int) Math.round(paramVals.containsKey("cutmode") ? paramVals.get("cutmode") : 0);
            fadeInMs = paramVals.containsKey("fi_ms") ? paramVals.get("fi_ms") : 0;
            fadeOutMs = paramVals.containsKey("fo_ms") ? paramVals.get("fo_ms") : 0;
            rootView = new LinearLayout(MainActivity.this);
            rootView.setOrientation(LinearLayout.VERTICAL);
            rootView.setBackground(round(withAlpha(cAccent, 0x14), 12));
            rootView.setPadding(dp(10), dp(6), dp(10), dp(6));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.setMargins(0, dp(6), 0, dp(6));
            rootView.setLayoutParams(rlp);

            if (mode == 3) {
                rootView.addView(tv(isVideoFeat() ? "🎬 预览原视频：边看边调参数"
                        : "🎧 边听边调：导入后先播放确认", 17, cAccent, true));
            }
            fileTv = tv("先在上面导入" + (isVideoFeat() ? "视频" : "音乐")
                    + "，导入后这里能播放" + (mode == 3 ? "预览" : "选段"), 12, cSub, false);
            if ("cut".equals(f.id)) fileTv.setVisibility(View.GONE); // 文件卡已显示文件名
            rootView.addView(fileTv);
            if (isVideoFeat()) {
                FrameLayout frame = new FrameLayout(MainActivity.this);
                frame.setBackgroundColor(Color.BLACK);
                LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, dp(200));
                flp.setMargins(0, dp(4), 0, dp(2));
                frame.setLayoutParams(flp);
                surfaceView = new SurfaceView(MainActivity.this);
                frame.addView(surfaceView, new FrameLayout.LayoutParams(-1, -1));
                cropOverlay = new CropOverlay();
                cropOverlay.setVisibility(View.GONE);
                frame.addView(cropOverlay, new FrameLayout.LayoutParams(-1, -1));
                surfaceView.getHolder().addCallback(new SurfaceHolder.Callback() {
                    public void surfaceCreated(SurfaceHolder h) {
                        if (mp != null) try { mp.setSurface(h.getSurface()); } catch (Exception ignored) {}
                    }
                    public void surfaceChanged(SurfaceHolder h, int fmt, int w, int ht) {}
                    public void surfaceDestroyed(SurfaceHolder h) {
                        if (mp != null) try { mp.setSurface(null); } catch (Exception ignored) {}
                    }
                });
                rootView.addView(frame);
            }

            // 信息行（照截图：已选 / 播放 / 全部，毫秒精度实时更新）
            LinearLayout infoRow = row();
            selTv = monoTv("", 13, cText, false);
            curTv = monoTv("", 13, cText, false);
            curTv.setGravity(Gravity.CENTER);
            totalTv = monoTv("", 13, cText, false);
            totalTv.setGravity(Gravity.END);
            infoRow.addView(selTv, new LinearLayout.LayoutParams(0, -2, 1));
            infoRow.addView(curTv, new LinearLayout.LayoutParams(0, -2, 1));
            infoRow.addView(totalTv, new LinearLayout.LayoutParams(0, -2, 1));
            rootView.addView(infoRow);

            // 波形 + 粉红针（结束针在上、开始针在下，照原版）
            wave = new WaveView();
            wave.owner = this;
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1,
                    dp(mode == 3 ? 96 : 150));
            wlp.setMargins(0, dp(2), 0, dp(2));
            wave.setLayoutParams(wlp);
            rootView.addView(wave);

            startTv = monoTv("", 15, cText, true);
            endTv = monoTv("", 15, cText, true);
            startEt = timeInput("开始"); endEt = timeInput("结束"); // 兼容旧数值同步，不上屏
            if (mode == 1) {
                LinearLayout cols = row();
                cols.addView(timeColumn(startTv, startNum, 1),
                        new LinearLayout.LayoutParams(0, -2, 1));
                cols.addView(timeColumn(endTv, endNum, 2),
                        new LinearLayout.LayoutParams(0, -2, 1));
                rootView.addView(cols);
                LinearLayout setRow = row();
                Button setStart = plainBtn("试听时间设置为开始");
                setStart.setOnClickListener(v -> setToPlayPos(1));
                setRow.addView(setStart, new LinearLayout.LayoutParams(0, -2, 1));
                Button setEnd = plainBtn("试听时间设置为结束");
                setEnd.setOnClickListener(v -> setToPlayPos(2));
                setRow.addView(setEnd, new LinearLayout.LayoutParams(0, -2, 1));
                rootView.addView(setRow);
            } else if (mode == 2) {
                LinearLayout cols = row();
                cols.addView(new View(MainActivity.this), new LinearLayout.LayoutParams(0, 1, 1));
                cols.addView(timeColumn(startTv, startNum, 1),
                        new LinearLayout.LayoutParams(0, -2, 2));
                cols.addView(new View(MainActivity.this), new LinearLayout.LayoutParams(0, 1, 1));
                rootView.addView(cols);
                Button setPoint = plainBtn("试听时间设置为插入位置");
                setPoint.setOnClickListener(v -> setToPlayPos(1));
                rootView.addView(setPoint);
            }

            // 播放卡（照截图：圆形播放/暂停 + 选段进度条 + 已播/已选时长）
            LinearLayout playCard = row();
            playCard.setGravity(Gravity.CENTER_VERTICAL);
            playBtn = new Button(MainActivity.this);
            playBtn.setAllCaps(false);
            playBtn.setTextColor(cAccent);
            playBtn.setTextSize(20);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(cCard);
            circle.setStroke(dp(3), cAccent);
            playBtn.setBackground(circle);
            playBtn.setPadding(0, 0, 0, 0);
            playBtn.setOnClickListener(v -> togglePlay());
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(54), dp(54));
            plp.setMargins(dp(2), dp(4), dp(8), dp(4));
            playCard.addView(playBtn, plp);
            LinearLayout seekCol = new LinearLayout(MainActivity.this);
            seekCol.setOrientation(LinearLayout.VERTICAL);
            seek = new SeekBar(MainActivity.this);
            seek.setMax(10000);
            seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar s, int prog, boolean user) {
                    if (user) {
                        playPos = seekProgToSec(prog);
                        updateTimeUi();
                    }
                }
                public void onStartTrackingTouch(SeekBar s) { draggingSeek = true; }
                public void onStopTrackingTouch(SeekBar s) {
                    draggingSeek = false;
                    seekTo(seekProgToSec(s.getProgress()), playing);
                }
            });
            seekCol.addView(seek);
            LinearLayout seekTimes = row();
            elapsedTv = monoTv("00:00.000", 12, cSub, false);
            selLenTv = monoTv("00:00.000", 12, cSub, false);
            selLenTv.setGravity(Gravity.END);
            seekTimes.addView(elapsedTv, new LinearLayout.LayoutParams(0, -2, 1));
            seekTimes.addView(selLenTv, new LinearLayout.LayoutParams(0, -2, 1));
            seekCol.addView(seekTimes);
            playCard.addView(seekCol, new LinearLayout.LayoutParams(0, -2, 1));
            if (mode == 3) {
                Button back5 = smallBtn("-5秒");
                back5.setOnClickListener(v -> seekTo(currentPos() - 5, playing));
                playCard.addView(back5);
                Button fwd5 = smallBtn("+5秒");
                fwd5.setOnClickListener(v -> seekTo(currentPos() + 5, playing));
                playCard.addView(fwd5);
            }
            rootView.addView(playCard);

            // 改动时间自动播放开关（照截图，默认开启）
            LinearLayout autoRow = row();
            autoRow.setGravity(Gravity.CENTER_VERTICAL);
            autoRow.addView(tv("改动时间自动播放", 15, cText, false));
            Button help = plainBtn("?");
            help.setOnClickListener(v -> toast("改开始时间自动从开始试听；"
                    + "改结束时间自动从结束前3秒试听。关掉则改时间不自动播放。"));
            autoRow.addView(help);
            autoRow.addView(new View(MainActivity.this), new LinearLayout.LayoutParams(0, 1, 1));
            autoPlayBtn = btn("", true);
            autoPlayBtn.setTextSize(15);
            autoPlayBtn.setOnClickListener(v -> {
                autoPlay = !autoPlay;
                prefs.edit().putBoolean("autoplay", autoPlay).apply();
                refreshAutoPlayBtn();
            });
            autoRow.addView(autoPlayBtn, new LinearLayout.LayoutParams(dp(104), dp(44)));
            if (mode != 3) rootView.addView(autoRow);
            refreshAutoPlayBtn();

            // 剪切页：正常/快速/高精度 + 淡入/淡出 ms（照截图）
            modeHintTv = tv("", 12, cSub, false);
            fadeInEt = msInput(fadeInMs);
            fadeOutEt = msInput(fadeOutMs);
            if ("cut".equals(f.id)) {
                LinearLayout modeRow = row();
                modeRow.setBackground(round(withAlpha(cSub, 0x22), 10));
                modeRow.setPadding(dp(4), dp(4), dp(4), dp(4));
                String[] names = {"正常模式", "快速模式", "高精度"};
                for (int i = 0; i < 3; i++) {
                    final int idx = i;
                    Button b = plainBtn(names[i]);
                    b.setTextSize(16);
                    modeBtns[i] = b;
                    b.setOnClickListener(v -> {
                        cutMode = idx;
                        syncParams();
                        refreshModeBtns();
                    });
                    modeRow.addView(b, new LinearLayout.LayoutParams(0, dp(44), 1));
                }
                rootView.addView(modeRow);
                rootView.addView(modeHintTv);
                LinearLayout fadeRow = row();
                fadeRow.setGravity(Gravity.CENTER_VERTICAL);
                fadeRow.addView(tv("淡入", 15, cText, false));
                fadeRow.addView(fadeInEt, new LinearLayout.LayoutParams(0, -2, 1));
                fadeRow.addView(tv("ms", 14, cSub, false));
                fadeRow.addView(tv("  淡出", 15, cText, false));
                fadeRow.addView(fadeOutEt, new LinearLayout.LayoutParams(0, -2, 1));
                fadeRow.addView(tv("ms", 14, cSub, false));
                rootView.addView(fadeRow);
                fadeInEt.addTextChangedListener(msWatcher(true));
                fadeOutEt.addTextChangedListener(msWatcher(false));
                refreshModeBtns();
            }

            loopBtn = smallBtn("循环:关");      // 兼容旧字段，不上屏（原版无循环钮）
            previewBtn = smallBtn("试听选段");  // 兼容旧字段，播放卡即试听选段
            statusTv = tv(mode == 1 ? "导入后：拖上方粉红针定结束、拖下方粉红针定开始，"
                    + "或用分/秒/毫秒加减；改动时间自动试听，点圆形按钮播选段。"
                    : mode == 2 ? "导入后：拖下方粉红针定插入位置，或用分/秒/毫秒加减。"
                    : "导入后先播放确认是这首/这个视频，再调下面参数；音效类可点「试听效果」听片段对比。",
                    12, cSub, false);
            LinearLayout statusRow = row();
            statusRow.addView(statusTv, new LinearLayout.LayoutParams(0, -2, 1));
            retryBtn = smallBtn("↻ 重试播放");
            retryBtn.setSingleLine(true);
            retryBtn.setVisibility(View.GONE);
            retryBtn.setOnClickListener(v -> retryPlay());
            statusRow.addView(retryBtn, new LinearLayout.LayoutParams(dp(104), -2));
            rootView.addView(statusRow);
            updateAll();
        }

        TextView monoTv(String s, int sp, int color, boolean bold) {
            TextView t = tv(s, sp, color, bold);
            t.setTypeface(bold ? Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    : Typeface.MONOSPACE);
            t.setSingleLine(true);
            return t;
        }

        Button plainBtn(String s) {
            Button b = btn(s, false);
            b.setTextSize(14);
            b.setPadding(dp(6), dp(8), dp(6), dp(8));
            return b;
        }

        /** 开始/结束一栏：标题 + 分/秒/毫秒三组（上+ 下-，长按连加）。handle 1=开始/插入 2=结束 */
        LinearLayout timeColumn(TextView titleTv, TextView[] nums, int handle) {
            LinearLayout col = new LinearLayout(MainActivity.this);
            col.setOrientation(LinearLayout.VERTICAL);
            titleTv.setGravity(Gravity.CENTER);
            col.addView(titleTv);
            LinearLayout groups = row();
            String[] units = {"分", "秒", ""};
            for (int u = 0; u < 3; u++) {
                final int unit = u;
                LinearLayout g = new LinearLayout(MainActivity.this);
                g.setOrientation(LinearLayout.VERTICAL);
                g.setGravity(Gravity.CENTER_HORIZONTAL);
                Button plus = stepBtn("+");
                plus.setOnTouchListener(stepTouch(handle, unit, 1));
                g.addView(plus, new LinearLayout.LayoutParams(-1, dp(38)));
                LinearLayout numRow = row();
                numRow.setGravity(Gravity.CENTER);
                nums[u] = monoTv(u == 2 ? "000" : "00", 20, cText, true);
                numRow.addView(nums[u]);
                if (!units[u].isEmpty()) numRow.addView(tv(units[u], 13, cSub, false));
                g.addView(numRow);
                Button minus = stepBtn("-");
                minus.setOnTouchListener(stepTouch(handle, unit, -1));
                g.addView(minus, new LinearLayout.LayoutParams(-1, dp(38)));
                groups.addView(g, new LinearLayout.LayoutParams(0, -2, 1));
            }
            col.addView(groups);
            return col;
        }

        Button stepBtn(String s) {
            Button b = new Button(MainActivity.this);
            b.setText(s);
            b.setAllCaps(false);
            b.setTextSize(18);
            b.setTextColor(cAccent);
            b.setBackground(round(withAlpha(cSub, 0x1A), 8));
            b.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(38));
            lp.setMargins(dp(3), dp(2), dp(3), dp(2));
            b.setLayoutParams(lp);
            return b;
        }

        /** +/- 触摸：按下先走一格，长按连加，松手按自动播放开关试听。 */
        View.OnTouchListener stepTouch(int handle, int unit, int delta) {
            return (v, ev) -> {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        v.setPressed(true);
                        stepTime(handle, unit, delta);
                        repeatRun = new Runnable() {
                            int n = 0;
                            @Override public void run() {
                                stepTime(handle, unit, delta);
                                n++;
                                ui.postDelayed(this, n > 12 ? 40 : 90);
                            }
                        };
                        ui.postDelayed(repeatRun, 420);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.setPressed(false);
                        if (repeatRun != null) ui.removeCallbacks(repeatRun);
                        repeatRun = null;
                        if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                            v.performClick();
                            autoAudition(handle);
                        }
                        return true;
                }
                return false;
            };
        }

        void stepTime(int handle, int unit, int delta) {
            if (uri == null) { toast("先导入" + (isVideoFeat() ? "视频" : "音乐")); return; }
            if (mode == 2) setPointSec(RangeSel.addUnit(pointSec, unit, delta));
            else if (handle == 1) sel.dragStartTo(RangeSel.addUnit(sel.start, unit, delta));
            else sel.dragEndTo(RangeSel.addUnit(sel.end, unit, delta));
            syncParams();
            updateAll();
        }

        /** 把当前播放位置设为开始/结束/插入位置（照截图按钮）。 */
        void setToPlayPos(int handle) {
            if (uri == null) { toast("先导入" + (isVideoFeat() ? "视频" : "音乐")); return; }
            double pos = currentPos();
            if (mode == 2) setPointSec(pos);
            else if (handle == 1) sel.dragStartTo(pos);
            else sel.dragEndTo(pos);
            syncParams();
            updateAll();
            setStatus((mode == 2 ? "插入位置定在 " : handle == 1 ? "开始定在 " : "结束定在 ")
                    + RangeSel.fmtMs(mode == 2 ? pointSec : handle == 1 ? sel.start : sel.end));
            autoAudition(handle);
        }

        /** 改动时间后按开关自动试听（改开始从开始播、改结束从结束前3秒播）。 */
        void autoAudition(int handle) {
            double pos = RangeSel.autoPlayPos(autoPlay, handle,
                    mode == 2 ? pointSec : sel.start, sel.end);
            if (pos < 0) return; // 开关关：不自动播
            if (mode == 2) auditionPoint();
            else if (handle == 1) auditionFromStart();
            else auditionToEnd();
        }

        void refreshAutoPlayBtn() {
            if (autoPlayBtn == null) return;
            autoPlayBtn.setText(autoPlay ? "已开启" : "已关闭");
            autoPlayBtn.setTextColor(autoPlay ? cAccent : cSub);
            GradientDrawable g = round(autoPlay ? withAlpha(cAccent, 0x22) : cCard, 10);
            g.setStroke(dp(1), autoPlay ? cAccent : cSub);
            autoPlayBtn.setBackground(g);
        }

        void refreshModeBtns() {
            String[] hints = {
                    "正常模式：毫秒精确剪切，线性淡入淡出。",
                    "快速模式：按帧块对齐剪切，起止可能差约23毫秒，淡入淡出按10毫秒。",
                    "高精度：采样级精确剪切，等功率淡入淡出，两端0.5毫秒防咔哒声。"};
            for (int i = 0; i < 3; i++) {
                if (modeBtns[i] == null) continue;
                boolean on = i == cutMode;
                modeBtns[i].setTextColor(on ? cAccent : cText);
                modeBtns[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                GradientDrawable g = round(on ? withAlpha(cAccent, 0x22) : Color.TRANSPARENT, 8);
                if (on) g.setStroke(dp(1), cAccent);
                modeBtns[i].setBackground(g);
            }
            if (modeHintTv != null) modeHintTv.setText(hints[Math.max(0, Math.min(2, cutMode))]);
        }

        EditText msInput(double val) {
            EditText et = new EditText(MainActivity.this);
            et.setText(String.valueOf((int) Math.round(val)));
            et.setTextColor(cText);
            et.setTextSize(16);
            et.setGravity(Gravity.CENTER);
            et.setSingleLine(true);
            et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            et.setBackground(round(withAlpha(cSub, 0x1A), 8));
            et.setPadding(dp(6), dp(8), dp(6), dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(6), dp(2), dp(6), dp(2));
            et.setLayoutParams(lp);
            return et;
        }

        TextWatcher msWatcher(boolean isIn) {
            return new TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                public void onTextChanged(CharSequence s, int a, int b, int c) {}
                public void afterTextChanged(Editable s) {
                    double v = 0;
                    try { v = Double.parseDouble(s.toString().trim()); } catch (Exception ignored) {}
                    if (isIn) fadeInMs = Math.max(0, v); else fadeOutMs = Math.max(0, v);
                    syncParams();
                }
            };
        }

        /** 播放卡进度条位置→秒：mode1 是选段内进度，其余是全长进度。 */
        double seekProgToSec(int prog) {
            if (mode == 1) return sel.start + sel.length() * prog / 10000.0;
            return duration > 0 ? duration * prog / 10000.0 : 0;
        }

        void refreshPlayBtn() {
            if (playBtn == null) return;
            if (ps.state == PlayState.IMPORTING) playBtn.setText("…");
            else if (ps.state == PlayState.FAILED) playBtn.setText("↻");
            else playBtn.setText(playing ? "⏸" : "▶");
        }

        Button smallBtn(String s) {
            Button b = btn(s, false);
            b.setTextSize(14);
            b.setPadding(dp(6), dp(8), dp(6), dp(8));
            return b;
        }

        void styleToggle(Button b, boolean on) {
            b.setTextColor(on ? Color.WHITE : cAccent);
            GradientDrawable g = round(on ? cAccent : cCard, 12);
            if (!on) g.setStroke(dp(1), cAccent);
            b.setBackground(g);
        }

        EditText timeInput(String hint) {
            EditText et = new EditText(MainActivity.this);
            et.setHint(hint);
            et.setTextColor(cText); et.setHintTextColor(cSub);
            et.setTextSize(15);
            et.setSingleLine(true);
            et.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
            et.setBackground(round(cCard, 10));
            et.setPadding(dp(10), dp(8), dp(10), dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            et.setLayoutParams(lp);
            return et;
        }

        void setPointSec(double v) {
            double hi = duration > 0 ? duration : Math.max(0, v);
            pointSec = RangeSel.snap(RangeSel.clamp(v, 0, hi));
        }

        double currentPos() {
            if (mp != null && prepared) {
                try { return mp.getCurrentPosition() / 1000.0; } catch (Exception ignored) {}
            }
            return playPos;
        }

        void load(Uri u) {
            released = false; // 防御：被释放过的选段器重新导入时复活，不卡死
            uri = u;
            gen = ps.beginImport();
            final int myGen = gen;
            releasePlayer();
            playing = false; preview = false; playFailed = false; pendingPreview = false;
            pendingAuditionEnd = false; endAudition = false;
            playPos = 0;
            cacheFile = null;
            wave.peaks = null;
            waveState = "导入中，波形马上生成…";
            // 时长先用原 Uri 探（只读元数据，不阻塞播放准备）
            AudioIO.Info in = AudioIO.probe(MainActivity.this, u);
            duration = in.durationMs > 0 ? in.durationMs / 1000.0 : 0;
            double s0 = paramVals.containsKey("start") ? paramVals.get("start") : 0;
            double e0 = paramVals.containsKey("end") ? paramVals.get("end") : 0;
            if (mode == 1) {
                if (e0 <= 0) e0 = duration > 0 ? duration : s0 + 10;
                sel = new RangeSel(duration, s0, e0);
            } else if (mode == 2) {
                setPointSec(paramVals.containsKey("at") ? paramVals.get("at") : 5);
                sel = new RangeSel(duration, 0, duration > 0 ? duration : 0.1);
            } else {
                sel = new RangeSel(duration, 0, duration > 0 ? duration : 0.1);
            }
            fileTv.setText(fileName(u) + (duration > 0
                    ? " · 总时长 " + RangeSel.fmtMs(duration) : " · 时长读取中…"));
            setStatus("导入中：正在复制到本地缓存，好了自动可以播放…");
            updateAll();
            ui.removeCallbacks(watchdog);
            // v1.2：先复制到 cache，播放器与波形都用本地文件，绕开 SAF provider 卡 prepare
            copyToCache(u, pct -> ui.post(() -> {
                if (released || gen != myGen || ps.state != PlayState.IMPORTING) return;
                setStatus(pct >= 0 ? "导入中 " + pct + "%：复制到本地缓存…"
                        : "导入中：复制到本地缓存…");
            }), (f, err) -> {
                if (released || gen != myGen) return;
                if (f == null) {
                    ps.failed(myGen, "导入失败：" + err);
                    playFailed = true;
                    waveState = "导入失败，波形未生成";
                    setStatus("导入失败：" + err + "。点「重试播放」重新导入，或换个文件；数字输入选段仍可用。");
                    updateAll();
                    return;
                }
                cacheFile = f;
                // 本地文件再探一次时长（更准）
                AudioIO.Info ci = AudioIO.probeFile(f);
                if (ci.durationMs > 0) {
                    duration = ci.durationMs / 1000.0;
                    sel.setDuration(duration);
                    if (mode == 2) setPointSec(pointSec);
                    fileTv.setText(fileName(u) + " · 总时长 " + RangeSel.fmtMs(duration));
                }
                if (!ps.imported(myGen, System.currentTimeMillis())) return;
                setStatus("导入好了，正在准备播放…（几秒内应能播，超时会自动重试）");
                updateAll();
                startPlayer(myGen);
                startWaveform(myGen);
                ui.removeCallbacks(watchdog);
                ui.postDelayed(watchdog, 500);
            });
        }

        /** 用本地 cache 文件建播放器（重试时也走这里，旧播放器先释放）。 */
        void startPlayer(final int myGen) {
            releasePlayer();
            if (cacheFile == null) return;
            try {
                mp = new MediaPlayer();
                mp.setAudioAttributes(musicAttrs());
                if (surfaceView != null && surfaceView.getHolder().getSurface() != null
                        && surfaceView.getHolder().getSurface().isValid()) {
                    try { mp.setSurface(surfaceView.getHolder().getSurface()); } catch (Exception ignored) {}
                }
                mp.setDataSource(cacheFile.getAbsolutePath());
                mp.setOnPreparedListener(p -> {
                    if (released || !ps.prepared(myGen)) return;
                    prepared = true;
                    playFailed = false;
                    double d = p.getDuration() > 0 ? p.getDuration() / 1000.0 : duration;
                    if (d > 0) {
                        duration = d;
                        sel.setDuration(d);
                        if (mode == 2) setPointSec(pointSec);
                        fileTv.setText(fileName(uri) + " · 总时长 " + RangeSel.fmtMs(duration));
                    }
                    setStatus(mode == 3 ? "可以播放预览了，边听/边看边调参数。"
                            : mode == 2 ? "可以播放了：拖下方粉红针定插入位置。"
                            : "可以播放了：拖上方针定结束、拖下方针定开始，改动时间自动试听。");
                    updateAll();
                    ui.removeCallbacks(ticker);
                    ui.post(ticker);
                    if (pendingAuditionEnd) { pendingAuditionEnd = false; ps.wantPlay = false; auditionToEnd(); }
                    else if (pendingPreview) { pendingPreview = false; ps.wantPlay = false; previewRange(); }
                    else if (ps.wantPlay) { ps.wantPlay = false; togglePlay(); }
                });
                mp.setOnCompletionListener(p -> {
                    if (released || gen != myGen) return;
                    playing = false;
                    if (preview && loop && mode == 1 && prepared) {
                        seekTo(sel.previewLoopTarget(), true);
                        return;
                    }
                    preview = false;
                    playPos = duration;
                    updateAll();
                });
                mp.setOnErrorListener((p, what, extra) -> {
                    if (released || gen != myGen) return true;
                    String msg = PlayState.errorText(what, extra);
                    if (ps.failed(myGen, msg)) {
                        playFailed = true; prepared = false; playing = false;
                        setStatus("播放失败：" + msg + "。点「重试播放」再试，或用数字输入选段，处理不受影响。");
                    } else {
                        setStatus("播放出错：" + msg);
                    }
                    updateAll();
                    return true;
                });
                mp.prepareAsync();
            } catch (Exception e) {
                if (ps.failed(myGen, e.getMessage())) {
                    playFailed = true;
                    setStatus("播放准备失败（" + e.getMessage() + "）。点「重试播放」再试，或用数字输入选段。");
                }
                updateAll();
            }
        }

        void startWaveform(final int myGen) {
            if (cacheFile == null) return;
            if (duration > 600) {
                waveState = "超过10分钟，波形已跳过，用进度条选段";
                setStatus("文件超过10分钟，波形已跳过（防卡顿），用进度条+播放选段一样准。");
                wave.invalidate();
                return;
            }
            waveState = "波形生成中 0%（可先播放）";
            wave.invalidate();
            final File f = cacheFile;
            new Thread(() -> {
                try {
                    float[] peaks = AudioIO.waveformPeaksFile(f, 240,
                            () -> released || gen != myGen,
                            (pct, msg) -> ui.post(() -> {
                                if (released || gen != myGen) return;
                                waveState = "波形生成中 " + pct + "%（可先播放）";
                                wave.invalidate();
                            }));
                    ui.post(() -> {
                        if (released || gen != myGen) return;
                        wave.peaks = peaks;
                        waveState = "";
                        wave.invalidate();
                        if (ps.isReady())
                            setStatus(mode == 1 ? "波形好了：拖上方针定结束、拖下方针定开始，点波形空白处跳播。"
                                    : mode == 2 ? "波形好了：拖下方粉红针定插入位置，点波形空白处跳播。"
                                    : "波形好了：点波形跳到该处播放。");
                    });
                } catch (Exception e) {
                    ui.post(() -> {
                        if (released || gen != myGen) return;
                        String m = e.getMessage() == null ? "未知原因" : e.getMessage();
                        if ("已取消".equals(m)) return;
                        waveState = "波形失败：" + m;
                        wave.invalidate();
                        setStatus("波形生成失败（" + m + "），用进度条选段不受影响，播放不受影响。");
                    });
                }
            }).start();
        }

        /** 点「重试播放」/失败时点播放：重新导入或重建播放器，不只 toast。 */
        void retryPlay() {
            if (uri == null) { toast("先导入音乐"); return; }
            ps.wantPlay = true;
            if (cacheFile == null || ps.state == PlayState.FAILED && cacheFile == null) {
                load(uri);
                ps.wantPlay = true;
                return;
            }
            if (ps.userRetry(gen, System.currentTimeMillis())) {
                playFailed = false;
                setStatus("正在重试播放…");
                updateAll();
                startPlayer(gen);
                ui.removeCallbacks(watchdog);
                ui.postDelayed(watchdog, 500);
            } else if (ps.state == PlayState.IMPORTING) {
                setStatus("还在导入中，好了会自动播放…");
            } else if (ps.state == PlayState.PREPARING) {
                setStatus("播放器准备中，好了会自动播放（超时会自动重试）…");
            }
        }

        void togglePlay() {
            if (uri == null) { toast("先导入音乐"); return; }
            if (!prepared) {
                // 准备中点播放：记下意图，就绪自动播；失败/超时触发重试
                retryPlay();
                return;
            }
            if (playing) { pausePlayback(); return; }
            stopPlayer();
            endAudition = false;
            if (mode == 1) {
                // 播放卡只播选段：位置在选段外或已到结束就从开始播
                preview = true;
                if (playPos < sel.start || playPos >= sel.end - 0.03) playPos = sel.start;
            } else {
                preview = false;
                if (duration > 0 && playPos >= duration - 0.05) playPos = 0;
            }
            try {
                mp.seekTo((int) Math.round(playPos * 1000));
                mp.start();
                playing = true;
            } catch (Exception e) {
                setStatus("播放失败：" + e.getMessage());
            }
            updateAll();
        }

        void previewRange() {
            if (uri == null) { toast("先导入音乐"); return; }
            if (!prepared) {
                pendingPreview = true;
                retryPlay();
                return;
            }
            stopPlayer();
            endAudition = false;
            if (mode == 3) {
                preview = false;
                seekTo(0, true);
                setStatus("从头播放预览");
            } else if (mode == 1) {
                preview = true;
                seekTo(sel.start, true);
                setStatus("试听选段 " + RangeSel.fmtMs(sel.start) + " → "
                        + RangeSel.fmtMs(sel.end) + (loop ? "（循环）" : ""));
            } else {
                preview = false;
                seekTo(pointSec, true);
                setStatus("从插入点 " + RangeSel.fmtMs(pointSec) + " 播放");
            }
        }

        /** 拖针中（WaveView 回调）：只动被拖那根针，不交叉；状态区同步显示时间。 */
        void onDragHandle(int handle, double sec) {
            if (mode == 2) {
                setPointSec(sec);
                syncParams();
                updateAll();
                setStatus("插入位置 " + RangeSel.fmtMs(pointSec) + (autoPlay ? "（松手从这里播放）" : ""));
            } else if (handle == 1) {
                sel.dragStartTo(sec);
                syncParams();
                updateAll();
                setStatus(sel.dragBubbleText(1) + (autoPlay ? "（松手从开始处播放）" : ""));
            } else if (handle == 2) {
                sel.dragEndTo(sec);
                syncParams();
                updateAll();
                setStatus(sel.dragBubbleText(2) + (autoPlay ? "（松手播结束前3秒）" : ""));
            }
        }

        /** 松开粉红针：自动播放开则跳到该针位置试听，关则只定位不播。 */
        void onDragRelease(int handle) {
            if (!autoPlay) {
                pausePlayback();
                playPos = mode == 2 ? pointSec : handle == 1 ? sel.start : sel.end;
                updateAll();
                setStatus("已定在 " + RangeSel.fmtMs(playPos) + "（自动播放已关闭，点播放按钮试听）");
                return;
            }
            autoAudition(handle);
        }

        void auditionFromStart() {
            endAudition = false;
            if (!prepared) {
                playPos = sel.auditionStartPos();
                updateTimeUi();
                if (uri != null) { ps.wantPlay = true; retryPlay(); }
                setStatus("开始定在 " + RangeSel.fmtMs(sel.start) + "，准备好自动从这里播放…");
                return;
            }
            stopPlayer();
            preview = true;
            seekTo(sel.auditionStartPos(), true);
            setStatus("开始 " + RangeSel.fmtMs(sel.start) + "，从这里播放确认（选段 "
                    + RangeSel.fmtMs(sel.start) + " → " + RangeSel.fmtMs(sel.end) + "）");
        }

        void auditionToEnd() {
            if (!prepared) {
                playPos = sel.auditionEndPos();
                updateTimeUi();
                if (uri != null) { pendingAuditionEnd = true; retryPlay(); }
                setStatus("结束定在 " + RangeSel.fmtMs(sel.end) + "，准备好自动播结束前3秒…");
                return;
            }
            stopPlayer();
            preview = true;
            endAudition = true;
            seekTo(sel.auditionEndPos(), true);
            setStatus("结束 " + RangeSel.fmtMs(sel.end) + "，播最后3秒到结束停…");
        }

        void auditionPoint() {
            endAudition = false;
            if (!prepared) {
                playPos = pointSec;
                updateTimeUi();
                if (uri != null) { ps.wantPlay = true; retryPlay(); }
                setStatus("插入位置定在 " + RangeSel.fmtMs(pointSec) + "，准备好自动从这里播放…");
                return;
            }
            stopPlayer();
            preview = false;
            seekTo(pointSec, true);
            setStatus("插入位置 " + RangeSel.fmtMs(pointSec) + "，从这里播放确认");
        }

        void seekTo(double sec, boolean autoplay) {
            double hi = duration > 0 ? duration : Math.max(0, sec);
            playPos = RangeSel.clamp(sec, 0, hi);
            if (mp != null && prepared) {
                try { mp.seekTo((int) Math.round(playPos * 1000)); } catch (Exception ignored) {}
                if (autoplay && !playing) {
                    stopPlayer();
                    try { mp.start(); playing = true; } catch (Exception ignored) {}
                }
            }
            updateTimeUi();
            refreshPlayBtn();
        }

        void pausePlayback() {
            if (mp != null && prepared && playing) {
                try { mp.pause(); } catch (Exception ignored) {}
                playPos = currentPos();
            }
            playing = false;
            preview = false;
            refreshPlayBtn();
        }

        void releasePlayer() {
            ui.removeCallbacks(ticker);
            if (mp != null) {
                try { mp.stop(); } catch (Exception ignored) {}
                mp.release();
                mp = null;
            }
            prepared = false; playing = false; preview = false;
        }

        void release() {
            released = true;
            ps.invalidate();
            gen = ps.gen;
            ui.removeCallbacks(watchdog);
            releasePlayer();
        }

        void applyNumeric() {
            double s = RangeSel.parseTime(startEt.getText().toString());
            if (s < 0) { toast("开始时间格式不对，如 83.5 或 1:23.5"); return; }
            if (mode == 2) {
                setPointSec(s);
                afterRangeChange("插入位置定在 " + RangeSel.fmtMs(pointSec));
                return;
            }
            double e = RangeSel.parseTime(endEt.getText().toString());
            if (e < 0) { toast("结束时间格式不对，如 120 或 2:00.0"); return; }
            RangeSel ns = new RangeSel(duration, s, e);
            boolean fixed = Math.abs(ns.start - RangeSel.snap(s)) > 0.001
                    || Math.abs(ns.end - RangeSel.snap(e)) > 0.001;
            sel = ns;
            afterRangeChange(fixed ? "已自动纠正到合法选段" : "选段已更新");
        }

        void afterRangeChange(String msg) {
            syncParams();
            updateAll();
            if (sel.corrected && mode == 1)
                setStatus("已自动纠正：选段 " + RangeSel.fmtMs(sel.start)
                        + " → " + RangeSel.fmtMs(sel.end) + "（至少0.1秒、不超总时长）");
            else if (msg != null) setStatus(msg);
        }

        void syncParams() {
            if (mode == 3) {
                // 纯播放器不写参数
            } else if (mode == 1) {
                paramVals.put("start", sel.start);
                paramVals.put("end", sel.end);
                if ("cut".equals(feat.id)) {
                    paramVals.put("cutmode", (double) cutMode);
                    paramVals.put("fi_ms", fadeInMs);
                    paramVals.put("fo_ms", fadeOutMs);
                }
            } else {
                paramVals.put("at", pointSec);
            }
        }

        /** 处理前调用：同步参数并校验；不合法先纠正并返回提示（界面拦截这一次）。 */
        String syncAndValidate() {
            if (mode == 3) return null;
            if (mode == 2) { syncParams(); return null; }
            String err = sel.validate();
            sel.normalize();
            syncParams();
            updateAll();
            if (err == null && "cut".equals(feat.id))
                err = RangeSel.fadeError(fadeInMs, fadeOutMs, sel.length());
            return err;
        }

        void setCropRatio(int rw, int rh) {
            if (cropOverlay != null) {
                cropOverlay.ratioW = rw; cropOverlay.ratioH = rh;
                cropOverlay.setVisibility(View.VISIBLE);
                cropOverlay.invalidate();
                setStatus("裁剪框预览 " + rw + ":" + rh + "（框内保留，框外裁掉；示意框，实际居中裁剪）");
            }
        }

        void setStatus(String s) { if (statusTv != null) statusTv.setText(s); }

        void updateTimeUi() {
            if (mode == 1) {
                selTv.setText("已选:" + RangeSel.fmtMs(sel.length()));
                curTv.setText("播放:" + RangeSel.fmtMs(playPos));
                totalTv.setText("全部:" + RangeSel.fmtMs(duration));
                if (!draggingSeek && sel.length() > 0)
                    seek.setProgress((int) Math.round(
                            RangeSel.clamp((playPos - sel.start) / sel.length(), 0, 1) * 10000));
                elapsedTv.setText(RangeSel.fmtMs(
                        RangeSel.clamp(playPos - sel.start, 0, sel.length())));
                selLenTv.setText(RangeSel.fmtMs(sel.length()));
            } else if (mode == 2) {
                selTv.setText("插入点:" + RangeSel.fmtMs(pointSec));
                curTv.setText("播放:" + RangeSel.fmtMs(playPos));
                totalTv.setText("全部:" + RangeSel.fmtMs(duration));
                if (!draggingSeek && duration > 0)
                    seek.setProgress((int) Math.round(playPos * 10000 / duration));
                elapsedTv.setText(RangeSel.fmtMs(playPos));
                selLenTv.setText(RangeSel.fmtMs(duration));
            } else {
                selTv.setText("剩余:" + RangeSel.fmtMs(Math.max(0, duration - playPos)));
                curTv.setText("播放:" + RangeSel.fmtMs(playPos));
                totalTv.setText("全部:" + RangeSel.fmtMs(duration));
                if (!draggingSeek && duration > 0)
                    seek.setProgress((int) Math.round(playPos * 10000 / duration));
                elapsedTv.setText(RangeSel.fmtMs(playPos));
                selLenTv.setText(RangeSel.fmtMs(duration));
            }
            wave.invalidate();
        }

        void fillNums(TextView[] nums, double sec) {
            int[] pt = RangeSel.parts(sec);
            if (nums[0] != null) nums[0].setText(String.format(Locale.ROOT, "%02d", pt[0]));
            if (nums[1] != null) nums[1].setText(String.format(Locale.ROOT, "%02d", pt[1]));
            if (nums[2] != null) nums[2].setText(String.format(Locale.ROOT, "%03d", pt[2]));
        }

        void updateAll() {
            updateTimeUi();
            refreshPlayBtn();
            if (retryBtn != null)
                retryBtn.setVisibility(ps.state == PlayState.FAILED ? View.VISIBLE : View.GONE);
            if (mode == 1) {
                startTv.setText("开始:" + RangeSel.fmtMs(sel.start));
                endTv.setText("结束:" + RangeSel.fmtMs(sel.end));
                fillNums(startNum, sel.start);
                fillNums(endNum, sel.end);
                startEt.setText(RangeSel.fmtMs(sel.start));
                endEt.setText(RangeSel.fmtMs(sel.end));
            } else if (mode == 2) {
                startTv.setText("插入点:" + RangeSel.fmtMs(pointSec));
                fillNums(startNum, pointSec);
                startEt.setText(RangeSel.fmtMs(pointSec));
            }
            wave.invalidate();
        }
    }

    /**
     * 波形图（v1.4 照原版剪切页，自己画）：深灰底、粉红波形，选段内亮粉、选段外暗色；
     * 结束是粉红定位针在波形上方朝下，开始是粉红水滴针在波形下方朝上，
     * 起止各一条白竖线贯穿波形，播放线一条细白线移动。拖上方针改结束、拖下方针改开始。
     * 植入广告（mode2）下方一根针；纯播放器（mode3）无针。点波形空白处跳播。
     */
    class WaveView extends View {
        RangeSelector owner;
        float[] peaks;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        int dragHandle = 0; // 0 无/点选，1 开始针（mode2=插入针），2 结束针
        boolean scrubbing = false;
        float downX = 0;
        double dragOffsetSec = 0; // 抓针时手指与针的偏差，拖动不跳针
        static final int WAVE_BG = 0xFF33333B;    // 深灰底
        static final int WAVE_PINK = 0xFFE84A6F;  // 选段内亮粉
        static final int WAVE_DIM = 0xFF74304A;   // 选段外暗粉灰
        static final int PIN_PINK = 0xFFE84A6F;   // 粉红针

        WaveView() { super(MainActivity.this); }

        float waveTop() { return owner != null && owner.mode == 3 ? dp(4) : dp(30); }
        float waveBottom() {
            return getHeight() - (owner != null && owner.mode == 3 ? dp(4) : dp(30));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0 || owner == null) return;
            float top = waveTop(), bottom = waveBottom();
            float mid = (top + bottom) / 2f;
            // 深灰底波形区
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(WAVE_BG);
            canvas.drawRoundRect(0, top, w, bottom, dp(4), dp(4), paint);
            double dur = owner.duration;
            if (peaks != null && peaks.length > 0) {
                float bw = (float) w / peaks.length;
                for (int i = 0; i < peaks.length; i++) {
                    double sec = dur > 0 ? dur * (i + 0.5) / peaks.length : 0;
                    boolean inSel = owner.mode == 1
                            ? owner.sel.inRange(sec)
                            : owner.mode == 2 ? sec <= owner.pointSec : true;
                    paint.setColor(inSel ? WAVE_PINK : WAVE_DIM);
                    float bh = Math.max(dp(2), peaks[i] * (bottom - top - dp(8)));
                    float x = i * bw;
                    canvas.drawRect(x + 0.5f, mid - bh / 2,
                            x + Math.max(1.5f, bw - 1), mid + bh / 2, paint);
                }
            } else {
                paint.setColor(0xFF8A8A96);
                canvas.drawRect(dp(8), mid - 1, w - dp(8), mid + 1, paint);
                paint.setTextSize(dp(12));
                paint.setTextAlign(Paint.Align.CENTER);
                String wt = owner.waveState == null || owner.waveState.isEmpty()
                        ? "波形生成中（可先播放）" : owner.waveState;
                if (wt.length() > 30) wt = wt.substring(0, 30) + "…";
                canvas.drawText(wt, w / 2f, mid - dp(8), paint);
            }
            if (dur <= 0) return;
            // 起止白竖线贯穿波形
            if (owner.mode != 3) {
                paint.setColor(Color.WHITE);
                paint.setStrokeWidth(dp(2));
                float sx = (float) RangeSel.secToX(
                        owner.mode == 1 ? owner.sel.start : owner.pointSec, w, dur);
                canvas.drawLine(sx, top, sx, bottom, paint);
                if (owner.mode == 1) {
                    float ex = (float) RangeSel.secToX(owner.sel.end, w, dur);
                    canvas.drawLine(ex, top, ex, bottom, paint);
                }
            }
            // 播放线：细白线（带一点阴影，深灰底上看得清）
            float px = (float) RangeSel.secToX(owner.playPos, w, dur);
            paint.setColor(0x66000000);
            paint.setStrokeWidth(dp(3));
            canvas.drawLine(px, top, px, bottom, paint);
            paint.setColor(Color.WHITE);
            paint.setStrokeWidth(Math.max(1.5f, dp(1)));
            canvas.drawLine(px, top, px, bottom, paint);
            // 粉红针：结束在上朝下，开始/插入在下朝上
            if (owner.mode == 1) {
                drawPin(canvas, (float) RangeSel.secToX(owner.sel.end, w, dur),
                        top, true, dragHandle == 2);
                drawPin(canvas, (float) RangeSel.secToX(owner.sel.start, w, dur),
                        bottom, false, dragHandle == 1);
            } else if (owner.mode == 2) {
                drawPin(canvas, (float) RangeSel.secToX(owner.pointSec, w, dur),
                        bottom, false, dragHandle == 1);
            }
            // 拖针时的时间气泡（毫秒）
            if (dragHandle != 0) {
                String txt = owner.mode == 2
                        ? "插入 " + RangeSel.fmtMs(owner.pointSec)
                        : owner.sel.dragBubbleText(dragHandle);
                float lx = (float) RangeSel.secToX(owner.mode == 2 ? owner.pointSec
                        : dragHandle == 1 ? owner.sel.start : owner.sel.end, w, dur);
                paint.setTextSize(dp(14));
                paint.setFakeBoldText(true);
                float tw = paint.measureText(txt) + dp(18);
                float bx = Math.max(dp(2), Math.min(w - tw - dp(2), lx - tw / 2));
                float by = dragHandle == 2 ? bottom - dp(28) : top + dp(4);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xE6222222);
                canvas.drawRoundRect(bx, by, bx + tw, by + dp(24), dp(8), dp(8), paint);
                paint.setColor(Color.WHITE);
                paint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(txt, bx + tw / 2, by + dp(17), paint);
                paint.setFakeBoldText(false);
            }
        }

        /** 粉红针：above=true 针在波形上方朝下（结束），false 在下方朝上（开始/插入）。 */
        void drawPin(Canvas canvas, float x, float waveEdge, boolean above, boolean dragging) {
            float cx = Math.max(dp(12), Math.min(getWidth() - dp(12), x));
            float r = dp(dragging ? 13 : 11);
            float cy = above ? waveEdge - dp(19) : waveEdge + dp(19);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(PIN_PINK);
            // 针尖三角
            Path tip = new Path();
            if (above) {
                tip.moveTo(cx - r * 0.72f, cy + r * 0.55f);
                tip.lineTo(cx + r * 0.72f, cy + r * 0.55f);
                tip.lineTo(cx, waveEdge);
            } else {
                tip.moveTo(cx - r * 0.72f, cy - r * 0.55f);
                tip.lineTo(cx + r * 0.72f, cy - r * 0.55f);
                tip.lineTo(cx, waveEdge);
            }
            tip.close();
            canvas.drawPath(tip, paint);
            // 针头圆 + 白色圆心
            canvas.drawCircle(cx, cy, r, paint);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(cx, cy, r * 0.42f, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            if (owner == null || owner.duration <= 0) return super.onTouchEvent(ev);
            float x = ev.getX(), y = ev.getY();
            int w = getWidth();
            double sec = RangeSel.xToSec(x, w, owner.duration);
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    downX = x;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    float sx = owner.mode == 3 ? -9999 : (float) RangeSel.secToX(
                            owner.mode == 1 ? owner.sel.start : owner.pointSec, w, owner.duration);
                    float ex = owner.mode == 1
                            ? (float) RangeSel.secToX(owner.sel.end, w, owner.duration) : -9999;
                    // 针命中：上方条只抓结束针，下方条只抓开始针，波形内抓近的线
                    dragHandle = RangeSel.hitPin(x, y, sx, ex, dp(28),
                            waveTop(), waveBottom(), owner.mode);
                    if (dragHandle != 0) {
                        scrubbing = false;
                        owner.pausePlayback();
                        double lineSec = owner.mode == 2 ? owner.pointSec
                                : dragHandle == 1 ? owner.sel.start : owner.sel.end;
                        dragOffsetSec = lineSec - sec;
                        owner.onDragHandle(dragHandle, lineSec);
                    } else if (y >= waveTop() && y <= waveBottom()) {
                        scrubbing = true;
                        owner.playPos = sec;
                        owner.updateTimeUi();
                    } else {
                        scrubbing = false; // 针条空白处不跳播，防误触
                    }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (dragHandle != 0) {
                        owner.onDragHandle(dragHandle, sec + dragOffsetSec);
                    } else if (scrubbing) {
                        owner.playPos = sec;
                        owner.preview = false;
                        owner.updateTimeUi();
                    }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    getParent().requestDisallowInterceptTouchEvent(false);
                    if (dragHandle != 0) {
                        int handle = dragHandle;
                        dragHandle = 0;
                        invalidate();
                        owner.onDragRelease(handle);
                    } else if (scrubbing) {
                        scrubbing = false;
                        owner.seekTo(sec, owner.prepared);
                        if (!owner.prepared && owner.uri != null) {
                            owner.ps.wantPlay = true;
                            owner.retryPlay();
                            owner.setStatus("已定位到 " + RangeSel.fmtMs(sec)
                                    + "，准备好自动从这里播放…");
                        }
                    }
                    performClick();
                    return true;
                }
                case MotionEvent.ACTION_CANCEL: {
                    getParent().requestDisallowInterceptTouchEvent(false);
                    dragHandle = 0;
                    scrubbing = false;
                    invalidate();
                    return true;
                }
            }
            return super.onTouchEvent(ev);
        }

        @Override public boolean performClick() {
            super.performClick();
            return true;
        }
    }


    /** 视频裁剪比例预览框：框外压暗、框边醒目。 */
    class CropOverlay extends View {
        int ratioW = 9, ratioH = 16;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        CropOverlay() { super(MainActivity.this); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float[] r = RangeSel.cropRect(w, h, ratioW, ratioH);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x99000000);
            canvas.drawRect(0, 0, w, r[1], paint);
            canvas.drawRect(0, r[1] + r[3], w, h, paint);
            canvas.drawRect(0, r[1], r[0], r[1] + r[3], paint);
            canvas.drawRect(r[0] + r[2], r[1], w, r[1] + r[3], paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(3));
            paint.setColor(cAccent);
            canvas.drawRect(r[0], r[1], r[0] + r[2], r[1] + r[3], paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(dp(15));
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(ratioW + ":" + ratioH, r[0] + r[2] / 2, r[1] + dp(20), paint);
        }
    }

    // ---------------- 专用页 ----------------

    void buildSpecial(Features.Feature f, LinearLayout page) {
        switch (f.id) {
            case "tts": buildTts(f, page); break;
            case "stt": buildStt(f, page, false); break;
            case "video_stt": buildStt(f, page, true); break;
            case "record": buildRecord(f, page); break;
            case "share": buildShare(f, page); break;
            case "metadata": buildMetadata(f, page); break;
            case "lrc": buildLrc(f, page); break;
            case "compose": buildCompose(f, page); break;
            case "cover": buildCover(f, page); break;
            case "m3u8": buildM3u8(f, page); break;
            default: {
                LinearLayout c = card();
                c.addView(tv("该功能建设中", 16, cText, false));
                page.addView(c);
            }
        }
    }

    EditText editBox(String hint, int lines) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setTextColor(cText); et.setHintTextColor(cSub);
        et.setBackground(round(withAlpha(cAccent, 0x14), 10));
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (lines > 1) { et.setMinLines(lines); et.setGravity(Gravity.TOP); }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        et.setLayoutParams(lp);
        return et;
    }

    // ---- 文字转音频 ----
    TextToSpeech tts;
    void buildTts(Features.Feature f, LinearLayout page) {
        LinearLayout c = card();
        c.addView(tv("输入文字，系统语音朗读并合成 WAV。无中文语音包时系统会提示，"
                + "可到手机设置-语言-文字转语音里下载。", 14, cSub, false));
        EditText et = editBox("在这里输入要朗读的文字…", 4);
        c.addView(et);
        addParams(c, f);
        Button audition = btn("▶ 试听朗读", false);
        audition.setTextSize(17);
        c.addView(audition);
        Button init = addProgressArea(c, "合成音频文件");
        page.addView(c);
        java.util.function.Consumer<Boolean> go = synth -> {
            String text = et.getText().toString().trim();
            if (text.isEmpty()) { toast("先输入文字"); return; }
            if (tts == null) {
                toast("正在初始化语音引擎…");
                tts = new TextToSpeech(this, status -> {
                    if (status == TextToSpeech.SUCCESS) doTts(f, text, synth);
                    else toast("语音引擎初始化失败，手机可能没装 TTS 引擎");
                });
            } else doTts(f, text, synth);
        };
        audition.setOnClickListener(v -> go.accept(false));
        init.setOnClickListener(v -> go.accept(true));
    }

    void doTts(Features.Feature f, String text, boolean synth) {
        int r = tts.setLanguage(Locale.CHINA);
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            toast("系统没有中文语音包：请到设置里下载，或先试英文。仍尝试朗读。");
            tts.setLanguage(Locale.US);
        }
        File out = new File(outDir(), stampName("文字转音频", "wav"));
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            public void onStart(String id) {}
            public void onDone(String id) {
                if ("synth".equals(id)) ui.post(() -> {
                    if (out.exists() && out.length() > 44)
                        showResults(f, "文字输入", listOf(out),
                                listOf("合成音频 · " + fmtSize(out.length())));
                    else toast("合成文件失败，但朗读功能可用（部分系统不支持合成到文件）");
                });
            }
            public void onError(String id) {
                ui.post(() -> toast("语音合成出错"));
            }
        });
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "speak");
        if (!synth) return; // 只试听朗读
        Bundle params = new Bundle();
        int sr = tts.synthesizeToFile(text, params, out, "synth");
        if (sr != TextToSpeech.SUCCESS) toast("该系统不支持合成到文件，已朗读");
    }

    List<File> listOf(File f) { List<File> l = new ArrayList<>(); l.add(f); return l; }
    List<String> listOf(String s) { List<String> l = new ArrayList<>(); l.add(s); return l; }

    // ---- 音频/视频转文字 ----
    SpeechRecognizer recognizer;
    void buildStt(Features.Feature f, LinearLayout page, boolean isVideo) {
        LinearLayout c = card();
        c.addView(tv("系统语音识别：点「开始识别」对着手机说话/播放声音，转成文字可保存。"
                + "说明：安卓系统识别器听的是麦克风，不能直接把文件喂给它；"
                + (isVideo ? "先提取视频声音播放，再开识别对着扬声器，或自己跟读。"
                           : "可先选音频播放，再开识别；安静环境效果好。")
                + "识别可能联网（系统服务）。", 14, cSub, false));
        final Uri[] picked = {null};
        Button pickBtn = btn(isVideo ? "选择视频（预览播放）" : "选择音频（播放对照）", true);
        TextView info = tv("未选择", 13, cSub, false);
        c.addView(pickBtn); c.addView(info);
        RangeSelector sel = new RangeSelector(f, 3);
        selector = sel;
        c.addView(sel.rootView);
        pickBtn.setOnClickListener(v -> pick(isVideo ? "video/*" : "audio/*", false, uris -> {
            picked[0] = uris.get(0);
            info.setText(describeUri(picked[0]));
            sel.load(picked[0]);
        }));
        c.addView(tv("操作：先播放原" + (isVideo ? "视频" : "音频")
                + "听内容，再点开始识别跟读/对着扬声器，识别文字在下面校对保存。", 13, cAccent, false));
        EditText result = editBox("识别出的文字会出现在这里，可手动校对…", 5);
        Button recBtn = btn("🎙 开始识别（说话）", true);
        recBtn.setTextSize(18);
        c.addView(recBtn);
        c.addView(result);
        LinearLayout row = row();
        Button save = btn("保存文字到…", false);
        save.setOnClickListener(v -> {
            String text = result.getText().toString();
            if (text.trim().isEmpty()) { toast("还没有文字"); return; }
            createDoc(stampName(f.name, "txt"), "text/plain", () -> runBg(() -> {
                try (OutputStream os = getContentResolver().openOutputStream(exportUri)) {
                    os.write((text + "\n\n" + MARK).getBytes(StandardCharsets.UTF_8));
                }
            }, () -> toast("已保存文字")));
        });
        row.addView(save);
        Button shareTxt = btn("分享文字", false);
        shareTxt.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, result.getText().toString());
            startActivity(Intent.createChooser(i, "分享文字"));
        });
        row.addView(shareTxt);
        c.addView(row);
        addProgressArea(c, "（上方按钮操作）").setVisibility(View.GONE);
        page.addView(c);
        recBtn.setOnClickListener(v -> withMic(() -> startRecognize(result, recBtn)));
    }

    void startRecognize(EditText result, Button recBtn) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("本机没有可用的系统语音识别服务");
            return;
        }
        if (recognizer != null) recognizer.destroy();
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            public void onReadyForSpeech(Bundle p) { recBtn.setText("正在听…点此停止"); }
            public void onBeginningOfSpeech() {}
            public void onRmsChanged(float rms) {}
            public void onBufferReceived(byte[] b) {}
            public void onEndOfSpeech() { recBtn.setText("🎙 开始识别（说话）"); }
            public void onError(int e) {
                recBtn.setText("🎙 开始识别（说话）");
                toast("识别出错（代码" + e + "），检查网络/麦克风再试");
            }
            public void onResults(Bundle b) {
                ArrayList<String> list = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (list != null && !list.isEmpty()) {
                    String old = result.getText().toString();
                    result.setText(old.isEmpty() ? list.get(0) : old + "\n" + list.get(0));
                }
                recBtn.setText("🎙 开始识别（说话）");
            }
            public void onPartialResults(Bundle b) {
                ArrayList<String> list = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (list != null && !list.isEmpty()) recBtn.setText("听到：" + list.get(0));
            }
            public void onEvent(int t, Bundle p) {}
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        recognizer.startListening(i);
    }

    // ---- 录音 ----
    static final class Recorder {
        AudioRecord ar; Thread th; volatile boolean recording;
        final List<Short> data = new ArrayList<>();
        volatile float lastPeak = 0;
        int sr = 44100;
        void start() {
            int minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            ar = new AudioRecord(MediaRecorder.AudioSource.MIC, sr,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(minBuf, 8192));
            data.clear();
            recording = true;
            ar.startRecording();
            th = new Thread(() -> {
                short[] buf = new short[4096];
                while (recording) {
                    int n = ar.read(buf, 0, buf.length);
                    if (n > 0) lastPeak = RangeSel.peakOf(buf, n);
                    synchronized (data) {
                        if (data.size() < sr * 600) // 最长录10分钟防内存溢出
                            for (int i = 0; i < n; i++) data.add(buf[i]);
                    }
                }
            });
            th.start();
        }
        Dsp.Pcm stop() {
            recording = false;
            try { if (th != null) th.join(500); } catch (Exception ignored) {}
            if (ar != null) { try { ar.stop(); } catch (Exception ignored) {} ar.release(); ar = null; }
            float[] out;
            synchronized (data) {
                out = new float[data.size()];
                for (int i = 0; i < out.length; i++) out[i] = data.get(i) / 32768f;
            }
            return new Dsp.Pcm(out, 1, sr);
        }
        double seconds() { synchronized (data) { return data.size() / (double) sr; } }
    }

    void buildRecord(Features.Feature f, LinearLayout page) {
        LinearLayout c = card();
        c.addView(tv("点开始录音（这时才申请麦克风权限），再点停止，试听后按设置格式保存（默认 MP3）到 Music/音乐剪辑工具。", 14, cSub, false));
        TextView timer = tv("00:00.0", 40, cAccent, true);
        timer.setGravity(Gravity.CENTER);
        c.addView(timer);
        // 实时电平波形条
        final java.util.ArrayDeque<Float> levels = new java.util.ArrayDeque<>();
        View levelView = new View(this) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                int w = getWidth(), h = getHeight();
                paint.setColor(withAlpha(cAccent, 0x18));
                canvas.drawRoundRect(0, 0, w, h, dp(10), dp(10), paint);
                paint.setColor(cAccent);
                int i = 0;
                for (Float lv : levels) {
                    float bh = Math.max(dp(2), lv * (h - dp(10)));
                    float x = w - (levels.size() - i) * dp(5);
                    if (x >= 0) canvas.drawRoundRect(x, (h - bh) / 2, x + dp(3), (h + bh) / 2, 2, 2, paint);
                    i++;
                }
                if (levels.isEmpty()) {
                    paint.setColor(cSub);
                    paint.setTextSize(dp(13));
                    paint.setTextAlign(Paint.Align.CENTER);
                    canvas.drawText("录音时这里显示声音波形", w / 2f, h / 2f + dp(5), paint);
                }
            }
        };
        levelView.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(72)));
        c.addView(levelView);
        Recorder rec = new Recorder();
        final boolean[] on = {false};
        Button toggle = btn("● 开始录音", true);
        toggle.setTextSize(20);
        c.addView(toggle);
        addProgressArea(c, "（录完自动出结果）").setVisibility(View.GONE);
        page.addView(c);
        Handler h = new Handler(Looper.getMainLooper());
        Runnable tick = new Runnable() {
            public void run() {
                if (on[0]) {
                    timer.setText(RangeSel.fmtTime(rec.seconds()));
                    levels.addLast(rec.lastPeak);
                    while (levels.size() > 90) levels.removeFirst();
                    levelView.invalidate();
                    h.postDelayed(this, 100);
                }
            }
        };
        toggle.setOnClickListener(v -> {
            if (!on[0]) {
                withMic(() -> {
                    try {
                        levels.clear();
                        rec.start();
                        on[0] = true;
                        toggle.setText("■ 停止录音（停后试听，不满意点开始重录）");
                        h.post(tick);
                    } catch (Exception e) { toast("录音启动失败：" + e.getMessage()); }
                });
            } else {
                on[0] = false;
                toggle.setText("● 开始录音");
                Dsp.Pcm pcm = rec.stop();
                if (pcm.frames() < 4410) { toast("录得太短"); return; }
                File out = new File(outDir(), stampName("录音", "wav"));
                runBg(() -> {
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        fos.write(Wav.encode(pcm, "录音", MARK, "音乐剪辑工具", MARK));
                    }
                }, () -> showResults(f, "麦克风录音", listOf(out),
                        listOf("录音 · " + Features.fmtSec(pcm.seconds()))));
            }
        });
    }

    // ---- 大文件分享 ----
    void buildShare(Features.Feature f, LinearLayout page) {
        LinearLayout c = card();
        c.addView(tv("选任意文件（音频/视频/压缩包等），走系统分享发给微信、QQ、蓝牙等。"
                + "大文件能不能发取决于接收应用的限制。", 14, cSub, false));
        final Uri[] picked = {null};
        Button pickBtn = btn("选择文件", true);
        TextView info = tv("未选择", 14, cSub, false);
        c.addView(pickBtn); c.addView(info);
        RangeSelector shareSel = new RangeSelector(f, 3);
        selector = shareSel;
        c.addView(shareSel.rootView);
        pickBtn.setOnClickListener(v -> pick("*/*", false, uris -> {
            picked[0] = uris.get(0);
            info.setText(fileName(picked[0]) + " · " + fmtSize(fileSize(picked[0])));
            String type = getContentResolver().getType(picked[0]);
            if (type != null && (type.startsWith("audio/") || type.startsWith("video/")))
                shareSel.load(picked[0]);
            else shareSel.setStatus("这个文件不是音频/视频，不用预览，直接分享即可。");
        }));
        Button share = btn("分享这个文件", true);
        share.setTextSize(18);
        c.addView(share);
        share.setOnClickListener(v -> {
            if (picked[0] == null) { toast("先选择文件"); return; }
            shareUriExternal(picked[0], fileName(picked[0]));
        });
        page.addView(c);
    }

    // ---- 修改音乐信息 ----
    void buildMetadata(Features.Feature f, LinearLayout page) {
        LinearLayout c = card();
        c.addView(tv("读出原文件标题/歌手/专辑，改完按设置格式保存（默认 MP3，标题写入 ID3；选 WAV 时写入 LIST INFO），存到 Music/音乐剪辑工具。", 14, cSub, false));
        final Uri[] picked = {null};
        Button pickBtn = btn("选择音频", true);
        TextView info = tv("未选择", 13, cSub, false);
        c.addView(pickBtn); c.addView(info);
        RangeSelector metaSel = new RangeSelector(f, 3);
        selector = metaSel;
        c.addView(metaSel.rootView);
        EditText titleEt = editBox("标题", 1);
        EditText artistEt = editBox("歌手", 1);
        EditText albumEt = editBox("专辑", 1);
        c.addView(tv("标题", 15, cText, true)); c.addView(titleEt);
        c.addView(tv("歌手", 15, cText, true)); c.addView(artistEt);
        c.addView(tv("专辑", 15, cText, true)); c.addView(albumEt);
        pickBtn.setOnClickListener(v -> pick("audio/*", false, uris -> {
            picked[0] = uris.get(0);
            info.setText(describeUri(picked[0]));
            metaSel.load(picked[0]);
            AudioIO.Info in = AudioIO.probe(this, picked[0]);
            if (in.title != null) titleEt.setText(in.title);
            if (in.artist != null) artistEt.setText(in.artist);
            if (in.album != null) albumEt.setText(in.album);
        }));
        Button start = addProgressArea(c, "保存带新信息的文件");
        page.addView(c);
        start.setOnClickListener(v -> {
            if (picked[0] == null) { toast("先选择音频"); return; }
            String title = titleEt.getText().toString().trim();
            String artist = artistEt.getText().toString().trim();
            String album = albumEt.getText().toString().trim();
            List<File> files = new ArrayList<>();
            runBg(() -> {
                Dsp.Pcm pcm = AudioIO.decode(this, picked[0], this::setProgress);
                String base = title.isEmpty() ? "音乐信息" : title;
                File out = new File(outDir(), stampName(base, "wav"));
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    fos.write(Wav.encode(pcm, title, artist, album, MARK));
                }
                files.add(out);
            }, () -> showResults(f, fileName(picked[0]), files,
                    listOf("新信息 WAV · " + (title.isEmpty() ? "无标题" : title))));
        });
    }

    // ---- LRC 歌词编辑 ----
    void buildLrc(Features.Feature f, LinearLayout page) {
        LinearLayout c = card();
        c.addView(tv("新建/打开 LRC，播放歌曲时点「插入时间标签」打轴，保存导出 .lrc。", 14, cSub, false));
        EditText et = editBox("[00:00.00]歌词第一行\n[00:05.00]歌词第二行", 8);
        et.setText("[ti:歌名]\n[ar:歌手]\n" + MARK + "\n");
        final Uri[] song = {null};
        RangeSelector lrcSel = new RangeSelector(f, 3);
        selector = lrcSel;
        c.addView(lrcSel.rootView);
        LinearLayout row1 = row();
        Button openLrc = btn("打开 LRC", false);
        openLrc.setOnClickListener(v -> pick("*/*", false, uris -> runBg(() -> {
            byte[] b = AudioIO.readAll(this, uris.get(0), 5 * 1024 * 1024);
            String text = new String(b, StandardCharsets.UTF_8);
            ui.post(() -> et.setText(text));
        }, () -> toast("已打开"))));
        row1.addView(openLrc);
        Button pickSong = btn("选歌曲播放", false);
        pickSong.setOnClickListener(v -> pick("audio/*", false, uris -> {
            song[0] = uris.get(0);
            lrcSel.load(song[0]);
        }));
        row1.addView(pickSong);
        c.addView(row1);
        Button tag = btn("⏱ 在光标处插入当前时间标签", true);
        tag.setOnClickListener(v -> {
            long ms = (long) (lrcSel.currentPos() * 1000);
            String t = String.format(Locale.CHINA, "[%02d:%02d.%02d]",
                    ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10);
            int pos = Math.max(0, et.getSelectionStart());
            et.getText().insert(pos, t);
            et.setSelection(pos + t.length());
        });
        c.addView(tag);
        c.addView(et);
        LinearLayout row2 = row();
        Button save = btn("保存 LRC 到…", true);
        save.setOnClickListener(v -> createDoc(stampName("歌词", "lrc"), "text/plain", () -> runBg(() -> {
            try (OutputStream os = getContentResolver().openOutputStream(exportUri)) {
                os.write(et.getText().toString().getBytes(StandardCharsets.UTF_8));
            }
        }, () -> toast("已保存 LRC"))));
        row2.addView(save);
        Button share = btn("分享歌词", false);
        share.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, et.getText().toString());
            startActivity(Intent.createChooser(i, "分享歌词"));
        });
        row2.addView(share);
        c.addView(row2);
        page.addView(c);
    }

    // ---- 简易编曲 ----
    void buildCompose(Features.Feature f, LinearLayout page) {
        LinearLayout c = card();
        c.addView(tv("点钢琴键发声。点「开始录制」后弹的音会被记下（带节奏），"
                + "停止后试听/导出旋律 WAV。", 14, cSub, false));
        String[] names = {"C4", "D4", "E4", "F4", "G4", "A4", "B4", "C5", "D5", "E5", "F5", "G5", "A5", "B5", "C6"};
        double[] freqs = {261.63, 293.66, 329.63, 349.23, 392.00, 440.00, 493.88,
                523.25, 587.33, 659.25, 698.46, 783.99, 880.00, 987.77, 1046.50};
        String[] sharpNames = {"C#4", "D#4", "", "F#4", "G#4", "A#4", "", "C#5", "D#5", "", "F#5", "G#5", "A#5"};
        double[] sharpFreqs = {277.18, 311.13, 0, 369.99, 415.30, 466.16, 0,
                554.37, 622.25, 0, 739.99, 830.61, 932.33};
        final List<double[]> notes = new ArrayList<>(); // freq, startSec
        final boolean[] recording = {false};
        final long[] recStart = {0};
        TextView status = tv("已录 0 个音", 15, cAccent, true);
        GridLayout keys = new GridLayout(this);
        keys.setColumnCount(5);
        for (int i = 0; i < names.length; i++) {
            final double fq = freqs[i];
            Button k = btn(names[i], false);
            k.setTextSize(15);
            k.setOnClickListener(v -> {
                playNote(fq);
                if (recording[0]) {
                    notes.add(new double[]{fq, (System.currentTimeMillis() - recStart[0]) / 1000.0});
                    status.setText("录制中…已录 " + notes.size() + " 个音");
                }
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0; lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            k.setLayoutParams(lp);
            keys.addView(k);
        }
        c.addView(keys);
        GridLayout sharps = new GridLayout(this);
        sharps.setColumnCount(5);
        for (int i = 0; i < sharpNames.length; i++) {
            if (sharpNames[i].isEmpty()) { sharps.addView(tv("", 10, cText, false)); continue; }
            final double fq = sharpFreqs[i];
            Button k = btn(sharpNames[i], true);
            k.setTextSize(13);
            k.setOnClickListener(v -> {
                playNote(fq);
                if (recording[0]) {
                    notes.add(new double[]{fq, (System.currentTimeMillis() - recStart[0]) / 1000.0});
                    status.setText("录制中…已录 " + notes.size() + " 个音");
                }
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0; lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            k.setLayoutParams(lp);
            sharps.addView(k);
        }
        c.addView(sharps);
        c.addView(status);
        LinearLayout row = row();
        Button recBtn = btn("● 开始录制", true);
        recBtn.setOnClickListener(v -> {
            if (!recording[0]) {
                notes.clear();
                recording[0] = true;
                recStart[0] = System.currentTimeMillis();
                recBtn.setText("■ 停止录制");
                status.setText("录制中…点琴键弹旋律");
            } else {
                recording[0] = false;
                recBtn.setText("● 开始录制");
                status.setText("已录 " + notes.size() + " 个音，可试听/导出");
            }
        });
        row.addView(recBtn);
        Button clear = btn("清空", false);
        clear.setOnClickListener(v -> { notes.clear(); status.setText("已录 0 个音"); });
        row.addView(clear);
        c.addView(row);
        Button replay = btn("▶ 回放录制", false);
        replay.setTextSize(16);
        c.addView(replay);
        Button start = addProgressArea(c, "合成旋律（试听/导出）");
        page.addView(c);
        replay.setOnClickListener(v -> start.performClick());
        start.setOnClickListener(v -> {
            if (notes.isEmpty()) { toast("先录几个音"); return; }
            List<File> files = new ArrayList<>();
            runBg(() -> {
                int n = notes.size();
                double[] fq = new double[n], st = new double[n], du = new double[n];
                for (int i = 0; i < n; i++) {
                    fq[i] = notes.get(i)[0]; st[i] = notes.get(i)[1];
                    du[i] = i + 1 < n ? Math.max(0.25, notes.get(i + 1)[1] - st[i]) : 0.8;
                }
                Dsp.Pcm pcm = Dsp.synthNotes(fq, st, du, 44100);
                File out = new File(outDir(), stampName("简易编曲", "wav"));
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    fos.write(Wav.encode(pcm, "简易编曲", MARK, "音乐剪辑工具", MARK));
                }
                files.add(out);
            }, () -> showResults(f, "钢琴编曲", files, listOf("旋律 · " + notes.size() + " 个音")));
        });
    }

    void playNote(double freq) {
        new Thread(() -> {
            try {
                Dsp.Pcm pcm = Dsp.synthNotes(new double[]{freq}, new double[]{0}, new double[]{0.7}, 44100);
                File tmp = new File(outDir(), "note.wav");
                try (FileOutputStream fos = new FileOutputStream(tmp)) {
                    fos.write(Wav.encode(pcm));
                }
                ui.post(() -> playFile(tmp));
            } catch (Exception ignored) {}
        }).start();
    }

    // ---- 音乐翻唱 ----
    void buildCover(Features.Feature f, LinearLayout page) {
        LinearLayout c = card();
        c.addView(tv("本地翻唱（不是AI换声）：①选原曲分离伴奏 ②录自己唱 ③混音合成导出。"
                + "伴奏用中置声道法，原曲人声居中时效果好。", 14, cSub, false));
        final Dsp.Pcm[] accomp = {null};
        final Dsp.Pcm[] vocal = {null};
        final Dsp.Pcm[] voice = {null};
        RangeSelector coverSel = new RangeSelector(f, 3);
        selector = coverSel;
        c.addView(coverSel.rootView);
        TextView step1 = tv("第1步：未选原曲", 15, cText, true);
        c.addView(step1);
        Button pickBtn = btn("① 选择原曲并分离伴奏", true);
        c.addView(pickBtn);
        pickBtn.setOnClickListener(v -> pick("audio/*", false, uris -> {
            coverSel.load(uris.get(0)); // 先播原曲确认
            runBg(() -> {
            Dsp.Pcm pcm = AudioIO.decode(this, uris.get(0), this::setProgress);
            if (pcm.ch < 2) throw new Exception("原曲是单声道，分离不了伴奏");
            accomp[0] = Dsp.centerExtract(pcm, 1);
            vocal[0] = Dsp.centerExtract(pcm, 0);
            ui.post(() -> step1.setText("第1步完成 ✓ 伴奏 " + Features.fmtSec(accomp[0].seconds())
                    + "（" + fileName(uris.get(0)) + "），下面可切换试听人声版/伴奏版"));
            }, null);
        }));
        TextView step2 = tv("第2步：未录唱", 15, cText, true);
        c.addView(step2);
        Recorder rec = new Recorder();
        final boolean[] on = {false};
        Button recBtn = btn("② 开始录自己唱（可先放伴奏）", true);
        c.addView(recBtn);
        Button playAccomp = btn("▶ 播放伴奏", false);
        c.addView(playAccomp);
        playAccomp.setOnClickListener(v -> {
            if (accomp[0] == null) { toast("先完成第1步"); return; }
            runBg(() -> {
                File tmp = new File(outDir(), "accomp.wav");
                try (FileOutputStream fos = new FileOutputStream(tmp)) {
                    fos.write(Wav.encode(accomp[0]));
                }
                ui.post(() -> playFile(tmp));
            }, null);
        });
        LinearLayout auditionRow = row();
        Button playVocal = btn("▶ 试听人声版", false);
        playVocal.setOnClickListener(v -> playPcmTmp(vocal[0], "vocal.wav", "先完成第1步"));
        auditionRow.addView(playVocal, new LinearLayout.LayoutParams(0, -2, 1));
        Button playVoice = btn("▶ 试听我的录唱", false);
        playVoice.setOnClickListener(v -> playPcmTmp(voice[0], "voice.wav", "先录自己唱"));
        auditionRow.addView(playVoice, new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(auditionRow);
        recBtn.setOnClickListener(v -> {
            if (!on[0]) {
                withMic(() -> {
                    try {
                        if (selector != null) selector.pausePlayback();
                        rec.start(); on[0] = true;
                        recBtn.setText("■ 停止录唱");
                    } catch (Exception e) { toast("录音失败：" + e.getMessage()); }
                });
            } else {
                on[0] = false;
                recBtn.setText("② 重新录自己唱");
                voice[0] = rec.stop();
                step2.setText("第2步完成 ✓ 录唱 " + Features.fmtSec(voice[0].seconds()));
            }
        });
        addParams(c, f);
        // 翻唱混音音量滑杆（复用 paramVals）
        paramVals.put("gv", 100.0); paramVals.put("ga", 80.0);
        addSlider(c, "人声音量", "gv", 0, 150, 100, "%");
        addSlider(c, "伴奏音量", "ga", 0, 150, 80, "%");
        Button start = addProgressArea(c, "③ 混音合成翻唱");
        page.addView(c);
        start.setOnClickListener(v -> {
            if (accomp[0] == null) { toast("先完成第1步分离伴奏"); return; }
            if (voice[0] == null) { toast("先完成第2步录唱"); return; }
            double gv = paramVals.getOrDefault("gv", 100.0) / 100;
            double ga = paramVals.getOrDefault("ga", 80.0) / 100;
            List<File> files = new ArrayList<>();
            runBg(() -> {
                Dsp.Pcm mixed = Dsp.mix(
                        Dsp.conform(voice[0], accomp[0].sr, accomp[0].ch),
                        accomp[0], gv, ga);
                File out = new File(outDir(), stampName("音乐翻唱", "wav"));
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    fos.write(Wav.encode(mixed, "音乐翻唱", MARK, "音乐剪辑工具", MARK));
                }
                files.add(out);
            }, () -> showResults(f, "翻唱合成", files,
                    listOf("翻唱成品 · " + Features.fmtSec(
                            Math.max(accomp[0].seconds(), voice[0].seconds())))));
        });
    }

    void playPcmTmp(Dsp.Pcm pcm, String tmpName, String emptyHint) {
        if (pcm == null) { toast(emptyHint); return; }
        if (selector != null) selector.pausePlayback();
        runBg(() -> {
            File tmp = new File(outDir(), tmpName);
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(Wav.encode(pcm));
            }
            ui.post(() -> playFile(tmp));
        }, null);
    }

    void addSlider(LinearLayout host, String label, String key,
                   double min, double max, double def, String unit) {
        LinearLayout prow = row();
        prow.addView(tv(label, 16, cText, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView val = tv(((int) def) + unit, 20, cAccent, true);
        prow.addView(val);
        host.addView(prow);
        SeekBar sb = new SeekBar(this);
        sb.setMax(1000);
        sb.setProgress((int) ((def - min) * 1000 / (max - min)));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int prog, boolean user) {
                double v = min + (max - min) * prog / 1000.0;
                paramVals.put(key, v);
                val.setText(((int) Math.round(v)) + unit);
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });
        host.addView(sb);
    }

    // ---- m3u8 ----
    void buildM3u8(Features.Feature f, LinearLayout page) {
        LinearLayout c = card();
        c.addView(tv("填 m3u8 链接，下载分片合并成 TS（不转码，可用播放器打开或再提取音频）。"
                + "只下载你填的链接，需要联网。加密流（带KEY）不支持。", 14, cSub, false));
        EditText url = editBox("https://…/xxx.m3u8", 2);
        c.addView(url);
        Button start = addProgressArea(c, "开始下载");
        page.addView(c);
        start.setOnClickListener(v -> {
            String u = url.getText().toString().trim();
            if (!u.startsWith("http")) { toast("请输入 http 开头的 m3u8 链接"); return; }
            List<File> files = new ArrayList<>();
            runBg(() -> {
                File out = AudioIO.downloadM3u8(u, outDir(), this::setProgress);
                File renamed = new File(outDir(), stampName("m3u8下载", "ts"));
                if (out.renameTo(renamed)) out = renamed;
                files.add(out);
            }, () -> showResults(f, u, files,
                    listOf("TS 文件 · " + fmtSize(files.get(0).length()))));
        });
    }
}
