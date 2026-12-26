package com.fbi.musiceditor;

/**
 * 播放器准备状态机（纯 Java，可桌面单测）。
 * v1.2 修复：导入先复制到 cache 再播；prepareAsync 永不回调时看门狗超时重试一次，
 * 仍失败进入 FAILED 显示错误 + 重试按钮，绝不永远停在「准备中」。
 * gen 作废旧文件回调：换文件/释放后旧 gen 的 prepared/error/watchdog 一律不接受。
 */
public final class PlayState {
    public static final int IDLE = 0, IMPORTING = 1, PREPARING = 2, READY = 3, FAILED = 4;
    public static final long PREPARE_TIMEOUT_MS = 5000;
    public static final int MAX_ATTEMPTS = 2; // 首次 + 看门狗重试一次
    public static final long CACHE_LIMIT_BYTES = 800L * 1024 * 1024; // 导入缓存总上限
    public static final long COPY_LIMIT_BYTES = 800L * 1024 * 1024;  // 单文件复制上限

    public int state = IDLE;
    public int gen = 0;
    public int attempt = 0;
    public long deadlineMs = 0;
    public String error = "";
    public boolean wantPlay = false; // 准备中点了播放：就绪后自动播，不让用户白等

    /** 开始导入新文件，返回新 gen（旧回调全部作废）。 */
    public int beginImport() {
        gen++;
        state = IMPORTING;
        attempt = 0;
        deadlineMs = 0;
        error = "";
        wantPlay = false;
        return gen;
    }

    public boolean accept(int g) { return g == gen && state != IDLE; }

    /** 复制完成，开始准备播放器。 */
    public boolean imported(int g, long nowMs) {
        if (!accept(g) || state != IMPORTING) return false;
        state = PREPARING;
        attempt = 1;
        deadlineMs = nowMs + PREPARE_TIMEOUT_MS;
        return true;
    }

    public boolean prepared(int g) {
        if (!accept(g) || state != PREPARING) return false;
        state = READY;
        deadlineMs = 0;
        error = "";
        return true;
    }

    public boolean failed(int g, String msg) {
        if (!accept(g)) return false;
        if (state == READY) return false; // 已就绪后的迟到错误不翻状态（界面另行提示）
        state = FAILED;
        deadlineMs = 0;
        error = msg == null ? "" : msg;
        return true;
    }

    /**
     * 看门狗检查：0=不用管，1=超时重试一次，2=重试也超时判失败。
     * 界面每 500ms 或到 deadline 时调用。
     */
    public int watchdog(int g, long nowMs) {
        if (!accept(g) || state != PREPARING) return 0;
        if (nowMs < deadlineMs) return 0;
        if (attempt < MAX_ATTEMPTS) {
            attempt++;
            deadlineMs = nowMs + PREPARE_TIMEOUT_MS;
            return 1;
        }
        state = FAILED;
        deadlineMs = 0;
        error = "播放器准备超时（已自动重试仍无响应）";
        return 2;
    }

    /** 用户点播放/重试：失败或准备超时立即重新准备；准备中未超时只记 wantPlay。返回是否要真正重建播放器。 */
    public boolean userRetry(int g, long nowMs) {
        if (!accept(g)) return false;
        wantPlay = true;
        if (state == FAILED || (state == PREPARING && nowMs >= deadlineMs)) {
            state = PREPARING;
            attempt = 1;
            deadlineMs = nowMs + PREPARE_TIMEOUT_MS;
            error = "";
            return true;
        }
        return false;
    }

    /** 离开页面/换功能：作废一切回调。 */
    public void invalidate() {
        gen++;
        state = IDLE;
        attempt = 0;
        deadlineMs = 0;
        wantPlay = false;
    }

    public boolean isReady() { return state == READY; }
    public boolean isBusy() { return state == IMPORTING || state == PREPARING; }

    /** 播放按钮文案（状态驱动，不靠猜）。 */
    public String playButtonText(boolean playing) {
        if (playing) return "⏸ 暂停";
        switch (state) {
            case IMPORTING: return "导入中…";
            case PREPARING: return "准备中…";
            case FAILED: return "↻ 重试播放";
            default: return "▶ 播放";
        }
    }

    /** MediaPlayer onError 的 what/extra 转人话（保留原始码方便反馈）。 */
    public static String errorText(int what, int extra) {
        String base;
        switch (extra) {
            case -1004: base = "读不到文件内容（IO 错误）"; break;
            case -1007: base = "文件格式损坏或不完整"; break;
            case -1010: base = "系统不支持这个编码格式"; break;
            case -110: base = "播放器响应超时"; break;
            default:
                if (what == 100) base = "系统播放服务中断";
                else if (what == 1) base = "播放器未知错误";
                else base = "播放器错误";
        }
        return base + "（what=" + what + " extra=" + extra + "）";
    }

    // ---- 导入缓存策略（纯逻辑单测） ----

    /** 复制进度百分比；总大小未知返回 -1（界面显示已复制 MB）。 */
    public static int copyPercent(long copied, long total) {
        if (total <= 0) return -1;
        if (copied <= 0) return 0;
        return (int) Math.min(100, copied * 100 / total);
    }

    public static boolean overCopyLimit(long bytes) { return bytes > COPY_LIMIT_BYTES; }
    public static boolean needPrune(long totalCacheBytes) { return totalCacheBytes > CACHE_LIMIT_BYTES; }

    /** 缓存文件名清洗：保留扩展名，去路径与特殊字符，限长。 */
    public static String sanitizeName(String name) {
        if (name == null || name.trim().isEmpty()) return "import.bin";
        String n = name.trim();
        int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        if (slash >= 0) n = n.substring(slash + 1);
        n = n.replaceAll("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]", "_");
        if (n.length() > 80) {
            int dot = n.lastIndexOf('.');
            String ext = dot > 0 ? n.substring(dot) : "";
            n = n.substring(0, Math.max(1, 80 - ext.length())) + ext;
        }
        return n.isEmpty() || n.equals(".") || n.equals("..") ? "import.bin" : n;
    }

    // ---- 选段微调行布局（dp 逻辑，防时间被挤换行） ----

    public static final int ADJUST_LABEL_DP = 42;
    public static final int ADJUST_TIME_DP = 98;   // "00:00.0" 17sp 单行足够
    public static final int ADJUST_BTN_MIN_DP = 44;

    /** 给定行宽，四个微调按钮每个分到多少 dp（标签+时间固定宽，余下四等分）。 */
    public static int adjustBtnWidthDp(int rowWidthDp) {
        int rest = rowWidthDp - ADJUST_LABEL_DP - ADJUST_TIME_DP;
        return Math.max(0, rest / 4);
    }

    /** 时间文本是否能在固定宽单行放下（粗估 17sp 每字符约 11dp）。 */
    public static boolean timeFitsSingleLine(String text) {
        return text != null && text.length() * 11 <= ADJUST_TIME_DP + 10;
    }
}
