package com.fbi.musiceditor;

import java.util.Locale;

/**
 * 播放选段器核心逻辑（纯 Java，可桌面单测）。
 * 负责：起止钳制/自动纠正、1 毫秒吸附、时间格式/解析、波形峰值、试听段边界、坐标换算。
 * 界面层（MainActivity）只负责播放与绘制，所有数值规则都在这里，保证处理参数与选段一致。
 */
public final class RangeSel {
    public static final double MIN_LEN = 0.1;   // 选段最短 0.1 秒
    public static final double STEP = 0.001;    // 吸附精度 1 毫秒（v1.4 照原版剪切页）

    public double duration;  // 总时长（秒），0=未知
    public double start;     // 开始（秒）
    public double end;       // 结束（秒）
    public boolean corrected; // 上次操作发生过自动纠正（界面据此提示）

    public RangeSel(double duration, double start, double end) {
        this.duration = Math.max(0, duration);
        this.start = start;
        this.end = end;
        normalize();
    }

    /** 吸附到 1 毫秒。 */
    public static double snap(double v) {
        return Math.round(v * 1000) / 1000.0;
    }

    public static double clamp(double v, double lo, double hi) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return lo;
        return Math.max(lo, Math.min(hi, v));
    }

    /** 把 start/end 拉回合法范围：0<=start<end<=duration，长度>=MIN_LEN（时长足够时）。 */
    public void normalize() {
        corrected = false;
        double dur = duration;
        if (dur <= 0) { // 时长未知：只保证 start>=0 且 end>start
            if (start < 0) { start = 0; corrected = true; }
            start = snap(start);
            if (end <= start) { end = snap(start + MIN_LEN); corrected = true; }
            end = snap(end);
            return;
        }
        double s = clamp(snap(clamp(start, 0, dur)), 0, dur);
        double e = clamp(snap(clamp(end, 0, dur)), 0, dur);
        if (e - s < MIN_LEN - 1e-9) {
            corrected = true;
            // 优先把 end 往后推；推不动（贴尾）就把 start 往前拉
            e = snap(Math.min(dur, s + MIN_LEN));
            if (e - s < MIN_LEN - 1e-9) s = snap(Math.max(0, e - MIN_LEN));
            // 整首比 MIN_LEN 还短：整首就是选段
            if (dur < MIN_LEN) { s = 0; e = dur; }
        }
        if (s != start || e != end) corrected = true;
        start = s; end = e;
    }

    /** 更新总时长（如播放器准备好后拿到真实时长），并重新钳制。end 原先贴尾则继续贴尾。 */
    public void setDuration(double dur) {
        boolean wasAtTail = duration > 0 && Math.abs(end - duration) < 0.05;
        duration = Math.max(0, dur);
        if (wasAtTail) end = duration;
        normalize();
    }

    /** 设开始（播放中点「设为开始」/拖手柄/微调/数字输入都走这里）。 */
    public void setStart(double v) {
        double oldS = start, oldE = end;
        start = v;
        if (duration > 0 && clamp(snap(clamp(v, 0, duration)), 0, duration) >= end - MIN_LEN + 1e-9) {
            // 开始追上/越过结束：把结束一起往后推（贴尾则开始停在尾-MIN_LEN）
            start = clamp(snap(clamp(v, 0, duration)), 0, duration);
            end = snap(Math.min(duration, start + MIN_LEN));
            if (end - start < MIN_LEN - 1e-9) start = snap(Math.max(0, end - MIN_LEN));
            corrected = true;
            return;
        }
        normalize();
        if (start != snap(clamp(v, 0, duration > 0 ? duration : v))) corrected = true;
        if (oldS == start && oldE == end) { /* 无变化不算纠正 */ }
    }

    /** 设结束。 */
    public void setEnd(double v) {
        end = v;
        if (duration > 0 && clamp(snap(clamp(v, 0, duration)), 0, duration) <= start + MIN_LEN - 1e-9) {
            end = clamp(snap(clamp(v, 0, duration)), 0, duration);
            start = snap(Math.max(0, end - MIN_LEN));
            if (end - start < MIN_LEN - 1e-9) end = snap(Math.min(duration, start + MIN_LEN));
            corrected = true;
            return;
        }
        normalize();
    }

    public void nudgeStart(double delta) { setStart(start + delta); }
    public void nudgeEnd(double delta) { setEnd(end + delta); }

    // ---- 两条黑线拖动选段（v1.3，照原软件操作：黑线拖选段、红线是播放头） ----

    /** 黑线触摸热区半径（dp）：判定宽 2*24=48dp，手指好抓。 */
    public static final int HANDLE_GRAB_DP = 24;

    /**
     * 黑线命中判定：x 落在哪条黑线的热区内返回哪条（1=开始/插入点，2=结束，0=没抓到走点波形跳播）。
     * 两条都命中（选段很短、黑线挨着）时抓离手指近的那条；mode2 只有一条黑线，mode3 无黑线。
     */
    public static int hitHandle(double x, double startX, double endX, double grabPx, int mode) {
        if (mode == 3 || grabPx < 0) return 0;
        double ds = Math.abs(x - startX);
        if (mode == 2) return ds <= grabPx ? 1 : 0;
        double de = Math.abs(x - endX);
        if (ds <= grabPx && ds <= de) return 1;
        if (de <= grabPx) return 2;
        return 0;
    }

    /**
     * 拖开始黑线：只动开始线，钳制在 [0, end-MIN_LEN]，不交叉、不推结束线（与点「设为开始」不同）。
     * 返回拖完的开始秒。
     */
    public double dragStartTo(double sec) {
        double hi = end - MIN_LEN;
        if (duration > 0) hi = Math.min(hi, duration - MIN_LEN);
        start = snap(clamp(sec, 0, Math.max(0, hi)));
        corrected = Math.abs(start - snap(sec)) > 1e-9;
        return start;
    }

    /** 拖结束黑线：只动结束线，钳制在 [start+MIN_LEN, duration]，不交叉、不推开始线。 */
    public double dragEndTo(double sec) {
        double hi = duration > 0 ? duration : Math.max(sec, start + MIN_LEN);
        end = snap(clamp(sec, start + MIN_LEN, hi));
        if (duration > 0 && end > duration) end = snap(duration);
        corrected = Math.abs(end - snap(sec)) > 1e-9;
        return end;
    }

    /** 松手试听位置：拖开始线从开始处播。 */
    public double auditionStartPos() { return start; }

    /** 松手试听位置：拖结束针播结束前 3 秒（原版行为；选段不足 3 秒从开始播），播到结束自动停。 */
    public double auditionEndPos() { return Math.max(start, end - 3); }

    /** 拖动时间气泡文字：开始/结束 + mm:ss.mmm。 */
    public String dragBubbleText(int handle) {
        if (handle == 2) return "结束 " + fmtMs(end);
        return "开始 " + fmtMs(start);
    }

    // ---- v1.4 原版剪切页：粉红针 + 分/秒/毫秒 + 改动时间自动播放 ----

    /**
     * 针命中判定（照原版：结束针在波形上方、开始针在下方）：
     * y 在波形上沿之上只抓结束针（2），y 在波形下沿之下只抓开始/插入针（1），
     * 波形内按 hitHandle 抓近的线。mode2 只有下方一根针，mode3 无针。
     */
    public static int hitPin(double x, double y, double startX, double endX,
                             double grabPx, double waveTop, double waveBottom, int mode) {
        if (mode == 3 || grabPx < 0) return 0;
        if (y < waveTop) {
            if (mode != 1) return 0;
            return Math.abs(x - endX) <= grabPx ? 2 : 0;
        }
        if (y > waveBottom) {
            return Math.abs(x - startX) <= grabPx ? 1 : 0;
        }
        return hitHandle(x, startX, endX, grabPx, mode);
    }

    /** 分/秒/毫秒拆分：{分, 秒, 毫秒}（毫秒 0..999，秒 0..59）。 */
    public static int[] parts(double sec) {
        long ms = Math.max(0, Math.round(sec * 1000));
        return new int[]{(int) (ms / 60000), (int) (ms % 60000 / 1000), (int) (ms % 1000)};
    }

    /** 分/秒/毫秒合成秒（自动进位：90 秒=1 分 30 秒）。 */
    public static double fromParts(int min, int sec, int ms) {
        return Math.max(0, (min * 60L + sec) * 1000L + ms) / 1000.0;
    }

    /** 分(0)/秒(1)/毫秒(2) 加减 delta 个单位，自动进位借位，结果吸附到毫秒。 */
    public static double addUnit(double sec, int unit, int delta) {
        long stepMs = unit == 0 ? 60000L : unit == 1 ? 1000L : 1L;
        long ms = Math.round(sec * 1000) + stepMs * delta;
        return Math.max(0, ms) / 1000.0;
    }

    /**
     * 「改动时间自动播放」试听位置：关=返回 -1 不播；
     * 改开始从开始播，改结束从结束前 3 秒播（原版字符串确证），单点从插入点播。
     */
    public static double autoPlayPos(boolean enabled, int handle, double start, double end) {
        if (!enabled) return -1;
        if (handle == 2) return Math.max(start, end - 3);
        return start;
    }

    /** 剪切淡入/淡出校验：合法返回 null，否则提示语（原版：不能超过剪切片段总时长）。 */
    public static String fadeError(double fadeInMs, double fadeOutMs, double selLenSec) {
        if (fadeInMs < 0 || fadeOutMs < 0) return "淡入/淡出不能是负数";
        if ((fadeInMs + fadeOutMs) / 1000.0 > selLenSec + 1e-9)
            return "淡入淡出时间不能超过剪切片段的总时长";
        return null;
    }

    public double length() { return Math.max(0, end - start); }

    /** 校验：合法返回 null，否则返回提示语。 */
    public String validate() {
        if (duration > 0 && start >= duration) return "开始位置超过总时长";
        if (end <= start) return "结束要大于开始";
        if (length() < MIN_LEN - 1e-9 && duration >= MIN_LEN) return "选段太短，至少 0.1 秒";
        return null;
    }

    // ---- 试听选段边界 ----

    /** 试听中播放位置是否已到/越过结束点（留 30ms 容差防抖）。 */
    public boolean previewReachedEnd(double posSec) {
        return posSec >= end - 0.03;
    }

    /** 试听循环时跳回哪里。 */
    public double previewLoopTarget() { return start; }

    public boolean inRange(double posSec) {
        return posSec >= start - 1e-9 && posSec <= end + 1e-9;
    }

    // ---- 时间格式/解析 ----

    /** mm:ss.s（分钟可超 59，如 75:03.2）。 */
    public static String fmtTime(double sec) {
        if (Double.isNaN(sec) || sec < 0) sec = 0;
        long tenths = Math.round(sec * 10);
        long m = tenths / 600;
        long s = (tenths % 600) / 10;
        long t = tenths % 10;
        return String.format(Locale.ROOT, "%02d:%02d.%d", m, s, t);
    }

    /** mm:ss.mmm（原版剪切页毫秒格式，分钟可超 59）。 */
    public static String fmtMs(double sec) {
        if (Double.isNaN(sec) || sec < 0) sec = 0;
        long ms = Math.round(sec * 1000);
        return String.format(Locale.ROOT, "%02d:%02d.%03d",
                ms / 60000, ms % 60000 / 1000, ms % 1000);
    }

    /**
     * 解析用户输入：支持 "83.5"（秒）、"1:23.5"、"01:23"、"1:02:03.5"（时:分:秒）。
     * 非法返回 -1。
     */
    public static double parseTime(String text) {
        if (text == null) return -1;
        String s = text.trim();
        if (s.isEmpty()) return -1;
        try {
            if (!s.contains(":")) {
                double v = Double.parseDouble(s);
                return (v < 0 || Double.isNaN(v) || Double.isInfinite(v)) ? -1 : v;
            }
            String[] parts = s.split(":");
            if (parts.length < 2 || parts.length > 3) return -1;
            double total = 0;
            for (int i = 0; i < parts.length; i++) {
                String p = parts[i].trim();
                if (p.isEmpty()) return -1;
                boolean last = i == parts.length - 1;
                double v = Double.parseDouble(p);
                if (v < 0 || Double.isNaN(v) || Double.isInfinite(v)) return -1;
                if (!last && v != Math.floor(v)) return -1; // 分/时必须是整数
                if (i > 0 && v >= 60) return -1;            // 分/秒位不能 >=60
                total = total * 60 + v;
            }
            return total;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ---- 波形峰值 ----

    /** 从 PCM 算 buckets 个峰值（每桶最大绝对值，0..1），供波形绘制。 */
    public static float[] peaks(Dsp.Pcm p, int buckets) {
        if (buckets <= 0) return new float[0];
        float[] out = new float[buckets];
        if (p == null || p.frames() == 0) return out;
        int frames = p.frames();
        for (int i = 0; i < frames; i++) {
            int b = (int) ((long) i * buckets / frames);
            if (b >= buckets) b = buckets - 1;
            for (int c = 0; c < p.ch; c++) {
                float v = Math.abs(p.d[i * p.ch + c]);
                if (v > out[b]) out[b] = v;
            }
        }
        for (int i = 0; i < buckets; i++) if (out[i] > 1f) out[i] = 1f;
        return out;
    }

    /** 把任意数量的峰值重采样到 buckets 个（流式解码先粗算、再对齐显示宽度时用）。 */
    public static float[] resamplePeaks(float[] src, int buckets) {
        if (buckets <= 0) return new float[0];
        float[] out = new float[buckets];
        if (src == null || src.length == 0) return out;
        for (int i = 0; i < src.length; i++) {
            int b = (int) ((long) i * buckets / src.length);
            if (b >= buckets) b = buckets - 1;
            float v = Math.abs(src[i]);
            if (v > out[b]) out[b] = Math.min(1f, v);
        }
        return out;
    }

    // ---- 效果试听片段窗口 ----

    /**
     * 试听效果只渲染一小段：普通功能取开头 maxLen 秒；
     * 选段功能取选段前后各留 2 秒上下文（总长封顶 maxLen），并把起止换算到片段内坐标。
     * 返回 {片段起始秒, 片段内开始, 片段内结束}。
     */
    public static double[] previewWindow(double duration, double start, double end, double maxLen) {
        double dur = Math.max(0, duration);
        double winStart = Math.max(0, start - 2);
        if (dur > 0 && winStart + maxLen > dur) winStart = Math.max(0, dur - maxLen);
        // 选段本身超长时从选段开始截 maxLen
        if (end - start > maxLen - 2) winStart = Math.max(0, start);
        double adjStart = clamp(start - winStart, 0, maxLen);
        double adjEnd = clamp(end - winStart, adjStart + MIN_LEN, maxLen);
        if (dur > 0) adjEnd = Math.min(adjEnd, Math.max(adjStart + MIN_LEN, dur - winStart));
        return new double[]{winStart, adjStart, adjEnd};
    }

    /** 插入点试听窗口：{片段起始, 片段内插入点}。 */
    public static double[] previewPointWindow(double duration, double at, double maxLen) {
        double[] w = previewWindow(duration, at, at + MIN_LEN, maxLen);
        return new double[]{w[0], w[1]};
    }

    // ---- 视频裁剪预览框 ----

    /** 在容器里按比例居中算裁剪框 {x,y,w,h}。 */
    public static float[] cropRect(float cw, float ch, int ratioW, int ratioH) {
        if (cw <= 0 || ch <= 0 || ratioW <= 0 || ratioH <= 0) return new float[]{0, 0, cw, ch};
        float target = (float) ratioW / ratioH;
        float w = cw, h = cw / target;
        if (h > ch) { h = ch; w = ch * target; }
        return new float[]{(cw - w) / 2, (ch - h) / 2, w, h};
    }

    // ---- 多文件列表顺序 ----

    /** 把列表第 from 项移到 to（越界钳制），返回是否真的移动了。 */
    public static <T> boolean moveItem(java.util.List<T> list, int from, int to) {
        if (list == null || from < 0 || from >= list.size()) return false;
        int t = Math.max(0, Math.min(list.size() - 1, to));
        if (t == from) return false;
        T item = list.remove(from);
        list.add(t, item);
        return true;
    }

    /** 录音电平：一段 16bit 采样峰值 0..1。 */
    public static float peakOf(short[] buf, int n) {
        float m = 0;
        int len = Math.min(n, buf == null ? 0 : buf.length);
        for (int i = 0; i < len; i++) {
            float v = Math.abs(buf[i] / 32768f);
            if (v > m) m = v;
        }
        return Math.min(1f, m);
    }

    // ---- 坐标换算（波形/进度条） ----

    /** 横坐标 x（0..width）→ 秒。 */
    public static double xToSec(double x, double width, double duration) {
        if (width <= 0 || duration <= 0) return 0;
        return clamp(x / width, 0, 1) * duration;
    }

    /** 秒 → 横坐标 x（0..width）。 */
    public static double secToX(double sec, double width, double duration) {
        if (width <= 0 || duration <= 0) return 0;
        return clamp(sec / duration, 0, 1) * width;
    }
}
