package com.fbi.musiceditor;

import java.util.Set;

/**
 * 保存命名/路径纯逻辑（可桌面单测）。
 * 保存位置：音频 手机存储/Music/音乐剪辑工具/，视频 手机存储/Movies/音乐剪辑工具/
 * （MediaStore RELATIVE_PATH，安卓10+ 免权限，文件管理器里直接能找到）。
 */
public final class SaveNames {
    private SaveNames() {}

    public static final String FOLDER = "音乐剪辑工具";
    public static final String AUDIO_REL = "Music/" + FOLDER;
    public static final String VIDEO_REL = "Movies/" + FOLDER;

    public static String relativePath(boolean video) { return video ? VIDEO_REL : AUDIO_REL; }

    public static String displayPath(boolean video, String fileName) {
        return "手机存储/" + relativePath(video) + "/" + fileName;
    }

    public static boolean isVideoName(String name) {
        String n = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(".mp4") || n.endsWith(".ts") || n.endsWith(".mov") || n.endsWith(".mkv");
    }

    public static String mimeOf(String name) {
        String n = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".wav")) return "audio/wav";
        if (n.endsWith(".m4a")) return "audio/mp4";
        if (n.endsWith(".aac")) return "audio/aac";
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".ts")) return "video/mp2t";
        if (n.endsWith(".lrc") || n.endsWith(".txt")) return "text/plain";
        return "*/*";
    }

    /** 去掉扩展名。 */
    public static String stripExt(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** 文件名清洗：非法字符换 _，去掉首尾点/空格，限长防超长。 */
    public static String sanitize(String s) {
        if (s == null) return "音乐";
        String r = s.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        while (r.startsWith(".") || r.startsWith(" ")) r = r.substring(1);
        while (r.endsWith(".") || r.endsWith(" ")) r = r.substring(0, r.length() - 1);
        if (r.isEmpty()) r = "音乐";
        if (r.length() > 60) r = r.substring(0, 60);
        return r;
    }

    /**
     * 结果文件名：原名-功能-20261226-0930.mp3（时间由调用方格式化传入，便于单测）。
     * extra 非空时插在功能后（如人声版/第1段）。
     */
    public static String resultName(String srcName, String feature, String extra,
                                    String stamp, String ext) {
        String base = sanitize(stripExt(srcName == null || srcName.isEmpty() ? feature : srcName));
        StringBuilder sb = new StringBuilder(base);
        sb.append('-').append(sanitize(feature));
        if (extra != null && !extra.isEmpty() && !extra.equals(feature))
            sb.append('-').append(sanitize(extra));
        sb.append('-').append(stamp).append('.').append(ext);
        return sb.toString();
    }

    /** 同名防覆盖：name.mp3 -> name(1).mp3 -> name(2).mp3 … */
    public static String uniqueName(String name, Set<String> existing) {
        if (existing == null || !existing.contains(name)) return name;
        String base = stripExt(name);
        String ext = name.length() > base.length() ? name.substring(base.length()) : "";
        for (int i = 1; i < 10000; i++) {
            String cand = base + "(" + i + ")" + ext;
            if (!existing.contains(cand)) return cand;
        }
        return base + "(" + System.currentTimeMillis() + ")" + ext;
    }

    /** 保存格式：mp3（默认）/ wav / m4a，非法值回 mp3。 */
    public static String normFormat(String f) {
        if ("wav".equals(f) || "m4a".equals(f)) return f;
        return "mp3";
    }

    public static String formatLabel(String f) {
        switch (normFormat(f)) {
            case "wav": return "WAV（无损，大文件）";
            case "m4a": return "M4A/AAC";
            default: return "MP3（推荐，通用）";
        }
    }
}
