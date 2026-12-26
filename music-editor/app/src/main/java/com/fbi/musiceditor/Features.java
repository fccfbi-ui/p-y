package com.fbi.musiceditor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** 功能清单（照截图去重）+ 参数定义 + 音频处理分发。 */
public final class Features {
    private Features() {}

    public static final String MARK = "凡哥专用QQ.115522455";

    public static final class Param {
        public final String key, label, unit;
        public final double min, max, def;
        public final boolean integer;
        Param(String key, String label, double min, double max, double def, String unit) {
            this(key, label, min, max, def, unit, false);
        }
        Param(String key, String label, double min, double max, double def, String unit, boolean integer) {
            this.key = key; this.label = label; this.min = min; this.max = max;
            this.def = def; this.unit = unit; this.integer = integer;
        }
    }

    public static final class Feature {
        public final String id, name, cat, icon, desc;
        /** input: A1单音频 A2双音频 AM多音频 V1单视频 V2视频+音频 VM多视频 IMG多图 NONE无 SPECIAL专用页 */
        public final String input;
        public final List<Param> params = new ArrayList<>();
        public String choiceLabel; public String[] choices; public int choiceDef;
        Feature(String id, String name, String cat, String icon, String input, String desc) {
            this.id = id; this.name = name; this.cat = cat; this.icon = icon;
            this.input = input; this.desc = desc;
        }
        Feature p(Param... ps) { params.addAll(Arrays.asList(ps)); return this; }
        Feature choice(String label, int def, String... cs) {
            choiceLabel = label; choices = cs; choiceDef = def; return this;
        }
    }

    public static final class NamedPcm {
        public final String name; public final Dsp.Pcm pcm;
        NamedPcm(String name, Dsp.Pcm pcm) { this.name = name; this.pcm = pcm; }
    }

    static Param sec(String k, String l, double def) { return new Param(k, l, 0, 600, def, "秒"); }
    static Param db(String k, String l, double def) { return new Param(k, l, -24, 24, def, "dB"); }

    public static final List<Feature> ALL = build();
    public static final String[] CATS = {"剪辑功能", "常规功能", "音效处理", "视频处理"};
    public static final String[] DEFAULT_FAV = {
            "cut", "concat", "format", "speedpitch", "vocal", "instrument", "video_extract", "cover"};

    public static Feature byId(String id) {
        for (Feature f : ALL) if (f.id.equals(id)) return f;
        return null;
    }

    static List<Feature> build() {
        List<Feature> l = new ArrayList<>();
        String C1 = "剪辑功能", C2 = "常规功能", C3 = "音效处理", C4 = "视频处理";
        // ---- 剪辑功能 ----
        l.add(new Feature("cut", "剪切", C1, "✂", "A1", "截取一段音频。导入后拖粉红针选开始/结束（毫秒精度），分/秒/毫秒可加减，改动时间自动试听。")
                .p(sec("start", "开始", 0), sec("end", "结束(0=到尾)", 0),
                   new Param("cutmode", "剪切模式", 0, 2, 0, "", true),
                   new Param("fi_ms", "淡入", 0, 600000, 0, "ms", true),
                   new Param("fo_ms", "淡出", 0, 600000, 0, "ms", true)));
        l.add(new Feature("concat", "合成", C1, "▣", "AM", "多首音频按选择顺序首尾拼接成一首。"));
        l.add(new Feature("format", "格式转换", C1, "⇄", "A1",
                "把音频转成 MP3（真编码，码率在设置里选）/ WAV（无损）/ M4A(AAC)，保存到 Music/音乐剪辑工具。")
                .choice("目标格式", 0, "MP3", "WAV", "M4A"));
        l.add(new Feature("mix", "混音", C1, "⚘", "A2", "两首音频叠在一起同时响，分别调音量。")
                .p(new Param("ga", "第一首音量", 0, 150, 100, "%"), new Param("gb", "第二首音量", 0, 150, 80, "%")));
        l.add(new Feature("speedpitch", "变速变调", C1, "✦", "A1", "变速不变调（WSOLA）+ 变调不变时长，可单独用也可组合。")
                .p(new Param("speed", "速度倍数", 0.5, 2.0, 1.0, "倍"), new Param("semi", "音调升降", -12, 12, 0, "半音")));
        l.add(new Feature("segpitch", "分段变调", C1, "≣", "A1", "只把中间一段升/降调，其余不变。导入后边播边选那一段。")
                .p(sec("start", "开始", 0), sec("end", "结束", 10), new Param("semi", "音调升降", -12, 12, 2, "半音")));
        l.add(new Feature("segvol", "分段修改音量", C1, "◍", "A1", "只改中间一段的音量。导入后边播边选那一段。")
                .p(sec("start", "开始", 0), sec("end", "结束", 10), db("db", "音量增减", 6)));
        l.add(new Feature("fade", "淡入淡出", C1, "≋", "A1", "开头渐强、结尾渐弱。")
                .p(new Param("fi", "淡入时长", 0, 30, 2, "秒"), new Param("fo", "淡出时长", 0, 30, 3, "秒")));
        l.add(new Feature("volume", "修改音量", C1, "♪", "A1", "整体调大/调小音量（dB）。")
                .p(db("db", "音量增减", 3)));
        l.add(new Feature("trim", "去除头尾", C1, "✄", "A1", "自动去掉开头结尾的静音。门限越高切得越狠。")
                .p(new Param("th", "静音门限", -60, -20, -45, "dB")));
        l.add(new Feature("split", "音频分割", C1, "▥", "A1", "切成多段，每段单独导出。")
                .choice("分割方式", 0, "按段数", "按每段秒数")
                .p(new Param("parts", "段数", 2, 50, 3, "段", true), new Param("each", "每段秒数", 1, 600, 30, "秒")));
        // ---- 常规功能 ----
        l.add(new Feature("vocal", "伴奏/人声分离", C2, "⬆", "A1",
                "本地中置声道法（不是AI）：人声版=L+R、伴奏版=L-R。原曲人声在正中间时效果最好；"
                + "单声道或人声带混响时分离不干净，这是原理限制。一次导出两版。"));
        l.add(new Feature("instrument", "提取乐器声音", C2, "♬", "A1",
                "本地频段隔离（不是AI）：按频段提取。低频≈贝斯/鼓，中频≈人声/吉他，高频≈镲/齿音。")
                .choice("提取频段", 0, "低频(贝斯)", "中频", "高频"));
        l.add(new Feature("tts", "文字转音频", C2, "T", "SPECIAL", "系统语音朗读并合成音频文件。"));
        l.add(new Feature("stt", "音频转文字", C2, "A", "SPECIAL", "系统语音识别转文字。"));
        l.add(new Feature("blank", "空白音乐", C2, "—", "NONE", "生成一段静音音频。")
                .p(new Param("sec", "时长", 1, 600, 10, "秒"))
                .choice("声道", 1, "单声道", "立体声"));
        l.add(new Feature("record", "录音", C2, "🎙", "SPECIAL", "用麦克风录音，试听后导出。"));
        l.add(new Feature("share", "大文件分享", C2, "➤", "SPECIAL", "选任意文件，走系统分享发给微信/QQ等。"));
        l.add(new Feature("metadata", "修改音乐信息", C2, "≡", "SPECIAL", "查看并修改标题/歌手/专辑，导出带信息的新文件。"));
        l.add(new Feature("fitdur", "定制时长", C2, "◷", "A1", "把音频变成指定时长：循环补齐或裁剪。")
                .p(new Param("target", "目标时长", 1, 1800, 60, "秒"))
                .choice("不够长时", 0, "循环补齐", "后面留静音"));
        l.add(new Feature("insert", "植入广告", C2, "AD", "A2", "在第一首的指定位置插入第二段音频（广告/口播）。导入第一首后边播边定插入位置。")
                .p(sec("at", "插入位置", 5)));
        l.add(new Feature("pauses", "去除停顿", C2, "⏸", "A1", "删掉音频中间的长静音停顿。")
                .p(new Param("th", "静音门限", -60, -20, -45, "dB"),
                   new Param("min", "最短停顿", 0.2, 5, 0.8, "秒")));
        l.add(new Feature("duck", "音频闪避", C2, "⚡", "A2", "第一首（人声）响时自动压低第二首（背景乐），人声停时背景恢复。")
                .p(new Param("duckdb", "压低程度", 3, 24, 12, "dB")));
        l.add(new Feature("lrc", "Lrc歌词编辑", C2, "词", "SPECIAL", "打开/新建 LRC 歌词，边听边打时间标签，保存导出。"));
        l.add(new Feature("compose", "简易编曲", C2, "♩", "SPECIAL", "点钢琴键录旋律，合成音频试听导出。"));
        l.add(new Feature("cover", "音乐翻唱", C2, "◉", "SPECIAL",
                "本地翻唱流程（不是AI换声）：分离出伴奏→录自己唱→混音合成。"));
        l.add(new Feature("opus", "Opus解码", C2, "‹›", "A1", "把 Opus（微信语音等）解码保存为 MP3/WAV/M4A。选 opus 文件即可。")
                .choice("目标格式", 0, "MP3", "WAV", "M4A"));
        // ---- 音效处理 ----
        l.add(new Feature("eq", "均衡器", C3, "♯", "A1", "低/中/高三段均衡。")
                .p(db("low", "低音", 0), db("mid", "中音", 0), db("high", "高音", 0)));
        l.add(new Feature("surround", "立体声环绕", C3, "◎", "A1", "加宽声场，营造环绕感。")
                .p(new Param("amt", "环绕强度", 0, 100, 60, "%")));
        l.add(new Feature("stsplit", "立体声分离", C3, "◐", "A1", "左右声道拆成两个单声道文件。"));
        l.add(new Feature("stmerge", "立体声合成", C3, "⬡", "A2", "第一首做左声道、第二首做右声道，合成立体声。"));
        l.add(new Feature("denoise", "降噪", C3, "≋", "A1", "本地噪声门降噪：压低安静处的底噪。强降噪会吃掉弱声音，适度调。")
                .p(new Param("str", "降噪强度", 0, 100, 50, "%")));
        l.add(new Feature("repair", "音频修复", C3, "✚", "A1", "修复削波（爆音顶格）和单点咔哒声。修不了录坏的内容本身。"));
        l.add(new Feature("echo", "回声效果", C3, "()", "A1", "山谷回声。")
                .p(new Param("delay", "回声间隔", 50, 1000, 300, "毫秒"),
                   new Param("decay", "回声衰减", 0, 80, 40, "%")));
        l.add(new Feature("chorus", "合唱效果", C3, "👥", "A1", "调制延迟模拟多人合唱/加厚。")
                .p(new Param("depth", "合唱深度", 0, 100, 60, "%")));
        l.add(new Feature("reverse", "音频倒放", C3, "⇅", "A1", "整首倒着放。"));
        l.add(new Feature("phase", "反转相位", C3, "⟳", "A1", "波形上下翻转（相位反转180°）。"));
        l.add(new Feature("radio", "收音机音效", C3, "📻", "A1", "老收音机/电话音质。"));
        l.add(new Feature("reverb", "混响", C3, "⬢", "A1", "大厅混响。")
                .p(new Param("amt", "混响量", 0, 100, 50, "%")));
        // ---- 视频处理 ----
        l.add(new Feature("video_extract", "视频提取音频", C4, "▶", "V1", "把视频里的声音提取成 M4A。"));
        l.add(new Feature("video_mux", "音/视频合成", C4, "▤", "V2", "给视频换一条音轨（选视频+选音频）。"));
        l.add(new Feature("video_reverse", "视频倒放", C4, "⇄", "V1", "画面倒放。逐帧重编码，限30秒内、结果无声。"));
        l.add(new Feature("video_speed", "视频加/减速", C4, "🚀", "V1", "视频变速。保留原声时声音时长同步缩放（音调不变，靠时间戳）。")
                .p(new Param("speed", "速度倍数", 0.25, 4, 1.5, "倍"))
                .choice("原声", 0, "保留原声", "去除原声"));
        l.add(new Feature("video_album", "视频相册", C4, "🖼", "IMG", "多张图片合成视频相册（720p）。")
                .p(new Param("per", "每张停留", 1, 10, 3, "秒")));
        l.add(new Feature("m3u8", "m3u8下载", C4, "⬇", "SPECIAL", "填 m3u8 链接下载合并成 TS 文件（不转码）。只下你填的链接。"));
        l.add(new Feature("video_stt", "视频提取文字", C4, "⇪", "SPECIAL", "提取视频声音后转文字（系统识别）。"));
        l.add(new Feature("video_cut", "视频剪切", C4, "✂", "V1", "截取视频一段（关键帧对齐，起点可能差1-2秒）。导入后边播声音边选开始/结束。")
                .p(sec("start", "开始", 0), sec("end", "结束(0=到尾)", 0)));
        l.add(new Feature("video_crop", "视频裁剪", C4, "▣", "V1", "画面裁剪成指定比例。逐帧重编码，限30秒内、结果无声。")
                .choice("裁剪比例", 1, "1:1", "9:16竖屏", "16:9横屏", "4:3"));
        l.add(new Feature("video_concat", "视频拼接", C4, "▦", "VM", "多个视频首尾拼接。要求编码/分辨率一致（同一手机拍的一般可以）。"));
        return l;
    }

    static double v(Map<String, Double> m, String k, double def) {
        Double d = m.get(k); return d == null ? def : d;
    }

    /** 音频类功能分发。pcms 按 input 顺序。返回 1..N 个结果。 */
    public static List<NamedPcm> processAudio(Feature f, List<Dsp.Pcm> pcms,
                                              Map<String, Double> p, int choice) {
        List<NamedPcm> out = new ArrayList<>();
        Dsp.Pcm a = pcms.isEmpty() ? null : pcms.get(0);
        Dsp.Pcm b = pcms.size() > 1 ? pcms.get(1) : null;
        switch (f.id) {
            case "cut": {
                double s = v(p, "start", 0), e = v(p, "end", 0);
                if (e <= 0) e = a.seconds();
                if (s >= a.seconds()) throw new IllegalArgumentException("开始时间超过音频时长 " + fmtSec(a.seconds()));
                if (e <= s) throw new IllegalArgumentException("结束时间要大于开始时间");
                double fiMs = v(p, "fi_ms", 0), foMs = v(p, "fo_ms", 0);
                String fe = RangeSel.fadeError(fiMs, foMs, Math.min(e, a.seconds()) - s);
                if (fe != null) throw new IllegalArgumentException(fe);
                int cm = (int) Math.round(v(p, "cutmode", 0));
                out.add(new NamedPcm("剪切", Dsp.cutMode(a, s, Math.min(e, a.seconds()), cm, fiMs, foMs)));
                break;
            }
            case "concat":
                if (pcms.size() < 2) throw new IllegalArgumentException("至少选 2 首音频");
                out.add(new NamedPcm("合成", Dsp.concat(pcms)));
                break;
            case "format": case "opus":
                out.add(new NamedPcm(f.name, a));
                break;
            case "mix":
                out.add(new NamedPcm("混音", Dsp.mix(a, b, v(p, "ga", 100) / 100, v(p, "gb", 80) / 100)));
                break;
            case "speedpitch": {
                Dsp.Pcm r = a;
                double speed = v(p, "speed", 1), semi = v(p, "semi", 0);
                if (Math.abs(speed - 1) > 0.01) r = Dsp.speedKeepPitch(r, speed);
                if (Math.abs(semi) > 0.01) r = Dsp.pitchShift(r, semi);
                out.add(new NamedPcm("变速变调", r));
                break;
            }
            case "segpitch": {
                double s = v(p, "start", 0), e = v(p, "end", 10);
                if (e <= s) throw new IllegalArgumentException("结束时间要大于开始时间");
                out.add(new NamedPcm("分段变调", Dsp.segmentPitch(a, s, Math.min(e, a.seconds()), v(p, "semi", 2))));
                break;
            }
            case "segvol": {
                double s = v(p, "start", 0), e = v(p, "end", 10);
                if (e <= s) throw new IllegalArgumentException("结束时间要大于开始时间");
                out.add(new NamedPcm("分段音量", Dsp.segmentGain(a, s, Math.min(e, a.seconds()), v(p, "db", 6))));
                break;
            }
            case "fade":
                out.add(new NamedPcm("淡入淡出", Dsp.fade(a, v(p, "fi", 2), v(p, "fo", 3))));
                break;
            case "volume":
                out.add(new NamedPcm("音量调整", Dsp.gainDb(a, v(p, "db", 3))));
                break;
            case "trim":
                out.add(new NamedPcm("去头尾", Dsp.trimSilence(a, v(p, "th", -45))));
                break;
            case "split": {
                List<Dsp.Pcm> parts = choice == 0
                        ? Dsp.splitByCount(a, (int) Math.round(v(p, "parts", 3)))
                        : Dsp.splitBySeconds(a, v(p, "each", 30));
                for (int i = 0; i < parts.size(); i++)
                    out.add(new NamedPcm("第" + (i + 1) + "段", parts.get(i)));
                break;
            }
            case "vocal":
                if (a.ch < 2) throw new IllegalArgumentException("这是单声道音频，中置声道法需要立体声原曲");
                out.add(new NamedPcm("人声版", Dsp.centerExtract(a, 0)));
                out.add(new NamedPcm("伴奏版", Dsp.centerExtract(a, 1)));
                break;
            case "instrument":
                out.add(new NamedPcm(new String[]{"低频提取", "中频提取", "高频提取"}[choice],
                        Dsp.bandIsolate(a, choice)));
                break;
            case "blank":
                out.add(new NamedPcm("空白音乐", Dsp.silence(v(p, "sec", 10), 44100, choice == 0 ? 1 : 2)));
                break;
            case "fitdur":
                out.add(new NamedPcm("定制时长", Dsp.fitDuration(a, v(p, "target", 60), choice == 0)));
                break;
            case "insert": {
                double at = v(p, "at", 5);
                if (at > a.seconds()) throw new IllegalArgumentException("插入位置超过第一首时长 " + fmtSec(a.seconds()));
                out.add(new NamedPcm("植入后", Dsp.insertAt(a, b, at)));
                break;
            }
            case "pauses":
                out.add(new NamedPcm("去停顿", Dsp.removePauses(a, v(p, "th", -45), v(p, "min", 0.8))));
                break;
            case "duck":
                out.add(new NamedPcm("闪避混音", Dsp.duck(a, b, v(p, "duckdb", 12), -40)));
                break;
            case "eq":
                out.add(new NamedPcm("均衡器", Dsp.eq(a, v(p, "low", 0), v(p, "mid", 0), v(p, "high", 0))));
                break;
            case "surround":
                out.add(new NamedPcm("环绕", Dsp.surround(a, v(p, "amt", 60) / 100)));
                break;
            case "stsplit": {
                Dsp.Pcm[] lr = Dsp.stereoSplit(a);
                out.add(new NamedPcm("左声道", lr[0]));
                out.add(new NamedPcm("右声道", lr[1]));
                break;
            }
            case "stmerge":
                out.add(new NamedPcm("立体声合成", Dsp.stereoMerge(a, b)));
                break;
            case "denoise":
                out.add(new NamedPcm("降噪", Dsp.denoise(a, v(p, "str", 50) / 100)));
                break;
            case "repair":
                out.add(new NamedPcm("修复", Dsp.repair(a)));
                break;
            case "echo":
                out.add(new NamedPcm("回声", Dsp.echo(a, v(p, "delay", 300), v(p, "decay", 40) / 100)));
                break;
            case "chorus":
                out.add(new NamedPcm("合唱", Dsp.chorus(a, v(p, "depth", 60) / 100)));
                break;
            case "reverse":
                out.add(new NamedPcm("倒放", Dsp.reverse(a)));
                break;
            case "phase":
                out.add(new NamedPcm("反转相位", Dsp.invertPhase(a)));
                break;
            case "radio":
                out.add(new NamedPcm("收音机", Dsp.radio(a)));
                break;
            case "reverb":
                out.add(new NamedPcm("混响", Dsp.reverb(a, v(p, "amt", 50) / 100)));
                break;
            default:
                throw new IllegalArgumentException("未知功能 " + f.id);
        }
        return out;
    }

    public static String fmtSec(double s) {
        int t = (int) Math.round(s);
        return (t / 60) + "分" + String.format("%02d", t % 60) + "秒";
    }
}
