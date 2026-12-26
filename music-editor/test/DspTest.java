import com.fbi.musiceditor.Dsp;
import com.fbi.musiceditor.Features;
import com.fbi.musiceditor.PlayState;
import com.fbi.musiceditor.RangeSel;
import com.fbi.musiceditor.Mp3;
import com.fbi.musiceditor.SaveNames;
import com.fbi.musiceditor.Wav;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** DSP/功能分发桌面单测：合成信号逐功能断言。 */
public class DspTest {
    static int total = 0, failed = 0;

    static void check(String name, boolean cond) {
        total++;
        if (!cond) { failed++; System.out.println("FAIL: " + name); }
    }
    static void near(String name, double actual, double expect, double tol) {
        check(name + " actual=" + actual + " expect~" + expect, Math.abs(actual - expect) <= tol);
    }

    static Dsp.Pcm sine(double freq, double sec, int sr, int ch, double amp) {
        int f = (int) (sec * sr);
        float[] d = new float[f * ch];
        for (int i = 0; i < f; i++) {
            float v = (float) (amp * Math.sin(2 * Math.PI * freq * i / sr));
            for (int c = 0; c < ch; c++) d[i * ch + c] = v;
        }
        return new Dsp.Pcm(d, ch, sr);
    }
    /** 左右不同：左 freqL 右 freqR */
    static Dsp.Pcm stereoLR(double fl, double fr, double sec, int sr) {
        int f = (int) (sec * sr);
        float[] d = new float[f * 2];
        for (int i = 0; i < f; i++) {
            d[i * 2] = (float) (0.6 * Math.sin(2 * Math.PI * fl * i / sr));
            d[i * 2 + 1] = (float) (0.6 * Math.sin(2 * Math.PI * fr * i / sr));
        }
        return new Dsp.Pcm(d, 2, sr);
    }
    /** 估主频：过零率 */
    static double estFreq(Dsp.Pcm p, int channel) {
        int crossings = 0;
        float prev = p.d[channel];
        for (int i = 1; i < p.frames(); i++) {
            float v = p.d[i * p.ch + channel];
            if ((prev < 0 && v >= 0) || (prev >= 0 && v < 0)) crossings++;
            prev = v;
        }
        return crossings / 2.0 / p.seconds();
    }

    public static void main(String[] args) {
        int SR = 44100;
        Dsp.Pcm a = sine(440, 2, SR, 2, 0.5);
        Dsp.Pcm b = sine(880, 1, SR, 2, 0.5);

        // 剪切
        near("cut时长", Dsp.cut(a, 0.5, 1.5).seconds(), 1.0, 0.01);
        near("cut越界钳制", Dsp.cut(a, 0, 99).seconds(), 2.0, 0.01);
        check("cut空段不崩", Dsp.cut(a, 1, 1).frames() == 0);
        // 合成
        List<Dsp.Pcm> two = new ArrayList<>(); two.add(a); two.add(b);
        near("concat时长", Dsp.concat(two).seconds(), 3.0, 0.01);
        near("concat空", Dsp.concat(new ArrayList<>()).seconds(), 0, 0.001);
        // 混音
        Dsp.Pcm mixed = Dsp.mix(a, b, 1, 1);
        near("mix时长取长", mixed.seconds(), 2.0, 0.01);
        check("mix峰值钳制", Dsp.peak(mixed) <= 1.0);
        check("mix增益0等于a", Math.abs(Dsp.rms(Dsp.mix(a, b, 1, 0)) - Dsp.rms(a)) < 0.01);
        // 变速不变调 / 变调
        near("speedKeepPitch 2x时长", Dsp.speedKeepPitch(a, 2).seconds(), 1.0, 0.15);
        near("speedKeepPitch音调不变", estFreq(Dsp.speedKeepPitch(a, 2), 0), 440, 60);
        near("speedKeepPitch 0.5x时长", Dsp.speedKeepPitch(a, 0.5).seconds(), 4.0, 0.3);
        Dsp.Pcm up = Dsp.pitchShift(a, 12);
        near("pitch+12时长不变", up.seconds(), 2.0, 0.2);
        check("pitch+12频率升高", estFreq(up, 0) > 700);
        check("pitch-12频率降低", estFreq(Dsp.pitchShift(a, -12), 0) < 300);
        // 分段变调/音量
        near("segPitch时长", Dsp.segmentPitch(a, 0.5, 1.5, 12).seconds(), 2.0, 0.2);
        Dsp.Pcm sv = Dsp.segmentGain(a, 0, 1, -24);
        check("segVol前段变小", Dsp.rms(Dsp.cut(sv, 0, 1)) < Dsp.rms(Dsp.cut(sv, 1, 2)) * 0.3);
        // 淡入淡出
        Dsp.Pcm fd = Dsp.fade(a, 1, 1);
        check("fade开头近0", Math.abs(fd.d[0]) < 0.01);
        check("fade结尾近0", Math.abs(fd.d[fd.d.length - 1]) < 0.05);
        check("fade中间不衰减", Dsp.rms(Dsp.cut(fd, 0.9, 1.1)) > 0.2);
        // 音量
        near("gain+6dB约2倍", Dsp.rms(Dsp.gainDb(sine(440, 1, SR, 1, 0.2), 6)), Dsp.rms(sine(440, 1, SR, 1, 0.2)) * 2, 0.02);
        check("gain极端不崩", Dsp.peak(Dsp.gainDb(a, 24)) <= 1.0);
        // 去头尾
        Dsp.Pcm padded = Dsp.concat(java.util.Arrays.asList(
                Dsp.silence(0.5, SR, 2), a, Dsp.silence(0.5, SR, 2)));
        near("trim去静音", Dsp.trimSilence(padded, -45).seconds(), 2.0, 0.05);
        check("trim全静音不崩", Dsp.trimSilence(Dsp.silence(1, SR, 2), -45).frames() > 0);
        // 分割
        check("split按段数", Dsp.splitByCount(a, 4).size() == 4);
        near("split每段时长", Dsp.splitByCount(a, 4).get(0).seconds(), 0.5, 0.01);
        check("split按秒", Dsp.splitBySeconds(a, 0.7).size() == 3);
        // 空白/定制时长
        near("blank时长", Dsp.silence(3, SR, 2).seconds(), 3, 0.001);
        check("blank全静音", Dsp.rms(Dsp.silence(1, SR, 2)) == 0);
        near("fit循环补齐", Dsp.fitDuration(b, 2.5, true).seconds(), 2.5, 0.01);
        check("fit静音补齐尾部静音", Dsp.rms(Dsp.cut(Dsp.fitDuration(b, 2, false), 1.5, 2)) == 0);
        near("fit裁剪", Dsp.fitDuration(a, 1, false).seconds(), 1, 0.01);
        // 植入
        near("insert时长", Dsp.insertAt(a, b, 1).seconds(), 3.0, 0.01);
        check("insert内容在位", estFreq(Dsp.cut(Dsp.insertAt(a, b, 1), 1.1, 1.9), 0) > 700);
        // 去除停顿
        Dsp.Pcm withPause = Dsp.concat(java.util.Arrays.asList(a, Dsp.silence(1, SR, 2), b));
        near("removePauses时长", Dsp.removePauses(withPause, -45, 0.5).seconds(), 3.0, 0.1);
        check("removePauses无停顿不变", Math.abs(Dsp.removePauses(a, -45, 0.5).seconds() - 2) < 0.05);
        // 闪避：主轨有声段背景被压
        Dsp.Pcm main = Dsp.concat(java.util.Arrays.asList(sine(300, 1, SR, 2, 0.8), Dsp.silence(1, SR, 2)));
        Dsp.Pcm bg = sine(1000, 2, SR, 2, 0.5);
        Dsp.Pcm ducked = Dsp.duck(main, bg, 18, -40);
        double bgOnlyRms = Dsp.rms(sine(1000, 1, SR, 2, 0.5));
        check("duck后段背景恢复", Dsp.rms(Dsp.cut(ducked, 1.5, 2)) > bgOnlyRms * 0.7);
        // 均衡器
        Dsp.Pcm low = sine(100, 1, SR, 1, 0.4);
        check("eq低音+12增强", Dsp.rms(Dsp.eq(low, 12, 0, 0)) > Dsp.rms(low) * 1.5);
        check("eq低音-12减弱", Dsp.rms(Dsp.eq(low, -12, 0, 0)) < Dsp.rms(low) * 0.7);
        Dsp.Pcm high = sine(9000, 1, SR, 1, 0.4);
        check("eq高音+12增强", Dsp.rms(Dsp.eq(high, 0, 0, 12)) > Dsp.rms(high) * 1.5);
        // 环绕
        check("surround不崩有声", Dsp.rms(Dsp.surround(a, 0.6)) > 0.1);
        check("surround单声道转立体", Dsp.surround(sine(440, 1, SR, 1, 0.5), 0.6).ch == 2);
        // 立体声分离/合成
        Dsp.Pcm lr = stereoLR(440, 880, 1, SR);
        Dsp.Pcm[] split = Dsp.stereoSplit(lr);
        near("stSplit左频", estFreq(split[0], 0), 440, 30);
        near("stSplit右频", estFreq(split[1], 0), 880, 40);
        Dsp.Pcm merged = Dsp.stereoMerge(split[0], split[1]);
        near("stMerge左频", estFreq(merged, 0), 440, 30);
        near("stMerge右频", estFreq(merged, 1), 880, 40);
        // 降噪：安静噪声段被压、响段保留
        Dsp.Pcm noisy = Dsp.concat(java.util.Arrays.asList(
                sine(440, 1, SR, 1, 0.02), sine(440, 1, SR, 1, 0.6)));
        Dsp.Pcm dn = Dsp.denoise(noisy, 0.8);
        check("denoise压低噪声段", Dsp.rms(Dsp.cut(dn, 0.3, 1)) < 0.012);
        check("denoise保留响段", Dsp.rms(Dsp.cut(dn, 1.3, 2)) > 0.3);
        // 修复：削波+爆音
        float[] clip = new float[SR];
        for (int i = 0; i < SR; i++) clip[i] = (float) Math.max(-1, Math.min(1, 1.8 * Math.sin(2 * Math.PI * 440 * i / SR)));
        Dsp.Pcm fixed = Dsp.repair(new Dsp.Pcm(clip, 1, SR));
        check("repair削波峰值降低", Dsp.peak(fixed) < 1.0);
        float[] click = new float[SR];
        click[1000] = 0.95f;
        check("repair爆音平滑", Math.abs(Dsp.repair(new Dsp.Pcm(click, 1, SR)).d[1000]) < 0.3);
        // 回声/合唱/倒放/相位/收音机/混响
        Dsp.Pcm imp = Dsp.concat(java.util.Arrays.asList(sine(440, 0.1, SR, 1, 0.8), Dsp.silence(1, SR, 1)));
        check("echo有尾巴", Dsp.rms(Dsp.cut(Dsp.echo(imp, 200, 0.5), 0.35, 0.45)) > 0.02);
        check("echo变长", Dsp.echo(imp, 200, 0.5).seconds() > imp.seconds());
        check("chorus有声不崩", Dsp.rms(Dsp.chorus(a, 0.6)) > 0.1);
        Dsp.Pcm revSrc = Dsp.concat(java.util.Arrays.asList(sine(440, 0.5, SR, 1, 0.8), Dsp.silence(0.5, SR, 1)));
        check("reverse头尾互换", Dsp.rms(Dsp.cut(Dsp.reverse(revSrc), 0, 0.4)) < 0.01
                && Dsp.rms(Dsp.cut(Dsp.reverse(revSrc), 0.6, 1)) > 0.3);
        check("phase反转", Dsp.invertPhase(a).d[100] == -a.d[100]);
        check("radio带通衰减低频", Dsp.rms(Dsp.radio(sine(60, 1, SR, 1, 0.5))) < Dsp.rms(sine(60, 1, SR, 1, 0.5)) * 0.5);
        check("radio中频保留", Dsp.rms(Dsp.radio(sine(1000, 1, SR, 1, 0.3))) > 0.1);
        Dsp.Pcm rv = Dsp.reverb(imp, 0.7);
        check("reverb有尾巴", rv.seconds() > imp.seconds() && Dsp.rms(Dsp.cut(rv, 1.2, 1.8)) > 0.001);
        // 人声/伴奏中置法：中置人声+左右不同伴奏
        int f2 = SR;
        float[] song = new float[f2 * 2];
        for (int i = 0; i < f2; i++) {
            float vocal = (float) (0.6 * Math.sin(2 * Math.PI * 500 * i / SR));
            float accL = (float) (0.4 * Math.sin(2 * Math.PI * 200 * i / SR));
            float accR = (float) (0.4 * Math.sin(2 * Math.PI * 300 * i / SR));
            song[i * 2] = vocal + accL;
            song[i * 2 + 1] = vocal + accR;
        }
        Dsp.Pcm songPcm = new Dsp.Pcm(song, 2, SR);
        Dsp.Pcm vocalOnly = Dsp.centerExtract(songPcm, 0);
        Dsp.Pcm accompOnly = Dsp.centerExtract(songPcm, 1);
        check("伴奏版去人声(500Hz弱)", bandRms(accompOnly, 500) < bandRms(songPcm, 500) * 0.3);
        check("人声版保留人声", bandRms(vocalOnly, 500) > bandRms(songPcm, 500) * 0.6);
        // 频段隔离
        check("band低频留低去高", Dsp.rms(Dsp.bandIsolate(sine(100, 1, SR, 1, 0.5), 0)) > 0.2
                && Dsp.rms(Dsp.bandIsolate(sine(8000, 1, SR, 1, 0.5), 0)) < 0.05);
        check("band高频留高去低", Dsp.rms(Dsp.bandIsolate(sine(8000, 1, SR, 1, 0.5), 2)) > 0.2
                && Dsp.rms(Dsp.bandIsolate(sine(100, 1, SR, 1, 0.5), 2)) < 0.05);
        check("band中频", Dsp.rms(Dsp.bandIsolate(sine(1000, 1, SR, 1, 0.5), 1)) > 0.2);
        // 编曲合成
        Dsp.Pcm melody = Dsp.synthNotes(new double[]{440, 523.25}, new double[]{0, 0.5},
                new double[]{0.5, 0.5}, SR);
        check("synthNotes有声", Dsp.rms(melody) > 0.05);
        near("synthNotes时长", melody.seconds(), 1.3, 0.05);
        // conform
        check("conform声道", Dsp.conform(a, SR, 1).ch == 1 && Dsp.conform(b, SR, 2).ch == 2);
        near("conform采样率时长", Dsp.conform(a, 22050, 2).seconds(), 2.0, 0.05);
        // WAV 往返 + 元数据
        byte[] wav = Wav.encode(a, "测试歌", "歌手", "专辑", Features.MARK);
        check("wav带记号", new String(wav, java.nio.charset.StandardCharsets.UTF_8).contains(Features.MARK));
        Dsp.Pcm back = Wav.decode(wav);
        near("wav往返时长", back.seconds(), 2.0, 0.01);
        check("wav往返声道采样率", back.ch == 2 && back.sr == SR);
        near("wav往返RMS", Dsp.rms(back), Dsp.rms(a), 0.01);
        boolean threw = false;
        try { Wav.decode(new byte[]{1, 2, 3}); } catch (Exception e) { threw = true; }
        check("wav非法文件抛错", threw);

        // 功能分发全覆盖（音频类每个 id 至少跑通一次）
        Map<String, Double> p = new HashMap<>();
        for (Features.Feature feat : Features.ALL) {
            if ("SPECIAL".equals(feat.input) || feat.input.startsWith("V") || "IMG".equals(feat.input)) continue;
            for (Features.Param param : feat.params) p.put(param.key, param.def);
            p.put("at", 1.0); // 植入位置须在2秒测试音频内
            List<Dsp.Pcm> in = new ArrayList<>();
            if ("A2".equals(feat.input)) { in.add(a); in.add(b); }
            else if ("AM".equals(feat.input)) { in.add(a); in.add(b); }
            else if ("A1".equals(feat.input)) in.add(a);
            try {
                List<Features.NamedPcm> outs = Features.processAudio(feat, in, p, feat.choiceDef);
                check("分发 " + feat.name, !outs.isEmpty() && outs.get(0).pcm.frames() > 0);
            } catch (Exception e) {
                check("分发 " + feat.name + " 异常:" + e.getMessage(), false);
            }
        }
        // 非法参数拦截
        check("cut倒置拦截", throwsIAE(() -> {
            Map<String, Double> m = new HashMap<>(); m.put("start", 1.5); m.put("end", 0.5);
            Features.processAudio(Features.byId("cut"), one(a), m, 0);
        }));
        check("vocal单声道拦截", throwsIAE(() ->
                Features.processAudio(Features.byId("vocal"), one(sine(440, 1, SR, 1, 0.5)), new HashMap<>(), 0)));
        check("insert越界拦截", throwsIAE(() -> {
            Map<String, Double> m = new HashMap<>(); m.put("at", 99.0);
            List<Dsp.Pcm> in = new ArrayList<>(); in.add(a); in.add(b);
            Features.processAudio(Features.byId("insert"), in, m, 0);
        }));
        // 极端参数不崩
        check("极端:空pcm各功能", noCrashEmpty());
        // ---- v1.1 播放选段器逻辑 ----
        RangeSel rs = new RangeSel(180, 10, 60);
        near("选段长度", rs.length(), 50, 0.001);
        check("选段合法", rs.validate() == null);
        rs.setStart(83.54); near("设开始吸附毫秒", rs.start, 83.54, 0.0001);
        rs.setEnd(83.5); check("结束追上开始自动纠正", rs.end > rs.start && rs.length() >= 0.1 - 1e-9);
        rs.setStart(179.95); check("开始贴尾纠正", rs.end <= 180 && rs.length() >= 0.1 - 1e-9);
        rs.setEnd(999); near("结束超时长钳制", rs.end, 180, 0.001);
        rs.setStart(-5); near("开始负数钳制", rs.start, 0, 0.001);
        RangeSel rs2 = new RangeSel(100, 90, 10);
        check("起止倒置纠正", rs2.end > rs2.start && rs2.validate() == null);
        RangeSel rs3 = new RangeSel(0.05, 0, 0.05);
        check("超短音频整首选段", rs3.start == 0 && Math.abs(rs3.end - 0.05) < 1e-9);
        RangeSel rs4 = new RangeSel(60, 10, 20);
        rs4.nudgeStart(-1); near("微调开始-1", rs4.start, 9, 0.001);
        rs4.nudgeEnd(0.1); near("微调结束+0.1", rs4.end, 20.1, 0.001);
        rs4.setDuration(15); check("时长变短重新钳制", rs4.end <= 15 && rs4.validate() == null);
        RangeSel rs5 = new RangeSel(60, 10, 60);
        rs5.setDuration(90); near("贴尾选段跟随新时长", rs5.end, 90, 0.001);
        check("试听到达结束", rs4.previewReachedEnd(rs4.end) && !rs4.previewReachedEnd(rs4.start));
        near("试听循环回开始", rs4.previewLoopTarget(), rs4.start, 0.001);
        check("inRange", rs4.inRange(12) && !rs4.inRange(1));
        // 时间格式/解析
        check("fmtTime", RangeSel.fmtTime(83.54).equals("01:23.5"));
        check("fmtTime超1小时分钟", RangeSel.fmtTime(4503.2).equals("75:03.2"));
        check("fmtTime零", RangeSel.fmtTime(0).equals("00:00.0"));
        near("parse秒", RangeSel.parseTime("83.5"), 83.5, 0.001);
        near("parse分秒", RangeSel.parseTime("1:23.5"), 83.5, 0.001);
        near("parse时分秒", RangeSel.parseTime("1:02:03.5"), 3723.5, 0.001);
        check("parse非法", RangeSel.parseTime("abc") < 0 && RangeSel.parseTime("1:99") < 0
                && RangeSel.parseTime("") < 0 && RangeSel.parseTime("-3") < 0);
        near("fmt/parse往返", RangeSel.parseTime(RangeSel.fmtTime(754.3)), 754.3, 0.001);
        // 波形峰值
        Dsp.Pcm half = Dsp.concat(java.util.Arrays.asList(
                Dsp.silence(1, SR, 1), sine(440, 1, SR, 1, 0.8)));
        float[] pk = RangeSel.peaks(half, 10);
        check("波形前半静音", pk[0] < 0.01 && pk[4] < 0.01);
        check("波形后半有峰", pk[9] > 0.7);
        check("波形空pcm", RangeSel.peaks(new Dsp.Pcm(new float[0], 1, SR), 8).length == 8);
        float[] rp = RangeSel.resamplePeaks(new float[]{0.1f, 0.9f, 0.2f, 0.3f}, 2);
        check("波形重采样取峰", rp[0] > 0.85 && rp[1] > 0.25);
        // 坐标换算
        near("xToSec", RangeSel.xToSec(50, 100, 200), 100, 0.001);
        near("secToX", RangeSel.secToX(100, 100, 200), 50, 0.001);
        near("xToSec钳制", RangeSel.xToSec(999, 100, 200), 200, 0.001);
        // 试听片段窗口
        double[] w1 = RangeSel.previewWindow(180, 60, 80, 25);
        near("预览窗口起始留上下文", w1[0], 58, 0.001);
        near("预览窗口内开始", w1[1], 2, 0.001);
        near("预览窗口内结束", w1[2], 22, 0.001);
        double[] w2 = RangeSel.previewWindow(180, 10, 100, 25);
        check("预览长选段截25秒", w2[2] - w2[1] <= 25 && w2[1] >= 0);
        double[] w3 = RangeSel.previewPointWindow(180, 5, 25);
        near("插入点预览窗口", w3[0], 3, 0.001);
        near("插入点窗口内位置", w3[1], 2, 0.001);
        // 裁剪框
        float[] cr = RangeSel.cropRect(900, 1600, 9, 16);
        check("裁剪框9:16贴合", Math.abs(cr[2] - 900) < 1 && Math.abs(cr[3] - 1600) < 1);
        float[] cr2 = RangeSel.cropRect(1600, 900, 1, 1);
        check("裁剪框1:1居中", Math.abs(cr2[2] - 900) < 1 && Math.abs(cr2[0] - 350) < 1);
        // 多文件顺序
        List<String> order = new ArrayList<>(java.util.Arrays.asList("a", "b", "c"));
        check("列表上移", RangeSel.moveItem(order, 2, 1) && order.get(1).equals("c"));
        check("列表越界不动", !RangeSel.moveItem(order, 0, -1) || order.get(0).equals("a"));
        check("列表非法下标", !RangeSel.moveItem(order, 9, 0));
        // 录音电平
        check("电平峰值", RangeSel.peakOf(new short[]{0, 16384, -8192}, 3) > 0.49
                && RangeSel.peakOf(new short[0], 0) == 0);
        // 选段参数与处理一致：按选段切的时长精确
        RangeSel rs6 = new RangeSel(10, 1.3, 4.7);
        Map<String, Double> cm = new HashMap<>();
        cm.put("start", rs6.start); cm.put("end", rs6.end);
        near("剪切用选段参数时长",
                Features.processAudio(Features.byId("cut"), one(sine(440, 10, SR, 1, 0.5)), cm, 0)
                        .get(0).pcm.seconds(), 3.4, 0.01);
        // ---- v1.2 播放状态机/看门狗/缓存/布局 ----
        PlayState ps = new PlayState();
        int g1 = ps.beginImport();
        check("状态机导入中", ps.state == PlayState.IMPORTING && ps.isBusy());
        check("导入中按钮文案", ps.playButtonText(false).contains("导入中"));
        check("旧gen不接受", !ps.accept(g1 - 1) && !ps.prepared(g1 - 1));
        check("复制完进准备", ps.imported(g1, 1000) && ps.state == PlayState.PREPARING);
        check("看门狗未超时不动", ps.watchdog(g1, 1000 + 4999) == 0);
        check("准备中点播放记wantPlay不重建", !ps.userRetry(g1, 2000) && ps.wantPlay);
        check("看门狗超时重试一次", ps.watchdog(g1, 1000 + 5000) == 1 && ps.attempt == 2);
        check("重试后prepared就绪", ps.prepared(g1) && ps.isReady());
        check("就绪按钮文案", ps.playButtonText(false).contains("播放")
                && ps.playButtonText(true).contains("暂停"));
        PlayState ps2 = new PlayState();
        int g2 = ps2.beginImport();
        ps2.imported(g2, 0);
        check("超时第一次重试", ps2.watchdog(g2, 5000) == 1);
        check("重试再超时判失败", ps2.watchdog(g2, 10000) == 2
                && ps2.state == PlayState.FAILED && ps2.error.contains("超时"));
        check("失败按钮重试文案", ps2.playButtonText(false).contains("重试"));
        check("失败点播放重建", ps2.userRetry(g2, 20000)
                && ps2.state == PlayState.PREPARING && ps2.attempt == 1);
        check("换文件作废旧回调", ps2.beginImport() != g2 && !ps2.prepared(g2)
                && ps2.watchdog(g2, 999999) == 0);
        PlayState ps3 = new PlayState();
        int g3 = ps3.beginImport();
        check("导入失败进FAILED", ps3.failed(g3, "导入失败：打不开")
                && ps3.state == PlayState.FAILED);
        ps3.invalidate();
        check("释放后回调全作废", !ps3.accept(g3) && ps3.state == PlayState.IDLE);
        check("错误码人话IO", PlayState.errorText(1, -1004).contains("IO"));
        check("错误码人话不支持", PlayState.errorText(1, -1010).contains("不支持")
                && PlayState.errorText(1, -1010).contains("-1010"));
        check("复制进度", PlayState.copyPercent(50, 200) == 25
                && PlayState.copyPercent(10, -1) == -1 && PlayState.copyPercent(999, 100) == 100);
        check("缓存上限", PlayState.overCopyLimit(PlayState.COPY_LIMIT_BYTES + 1)
                && !PlayState.overCopyLimit(1024)
                && PlayState.needPrune(PlayState.CACHE_LIMIT_BYTES + 1));
        check("缓存名清洗路径", PlayState.sanitizeName("/a/b/天煞财主 3.mp3").endsWith(".mp3")
                && !PlayState.sanitizeName("/a/b/x.mp3").contains("/"));
        check("缓存名空兜底", PlayState.sanitizeName("").equals("import.bin")
                && PlayState.sanitizeName(null).equals("import.bin"));
        check("微调按钮宽够用", PlayState.adjustBtnWidthDp(360) >= PlayState.ADJUST_BTN_MIN_DP);
        check("时间单行放得下", PlayState.timeFitsSingleLine(RangeSel.fmtTime(146)));
        check("准备超时5秒", PlayState.PREPARE_TIMEOUT_MS == 5000 && PlayState.MAX_ATTEMPTS == 2);
        // v1.3 两条黑线拖动选段
        check("黑线热区48dp", RangeSel.HANDLE_GRAB_DP * 2 == 48);
        check("抓开始黑线", RangeSel.hitHandle(105, 100, 300, 24, 1) == 1);
        check("抓结束黑线", RangeSel.hitHandle(290, 100, 300, 24, 1) == 2);
        check("热区边缘内抓到", RangeSel.hitHandle(124, 100, 300, 24, 1) == 1
                && RangeSel.hitHandle(276, 100, 300, 24, 1) == 2);
        check("空白处不抓线走跳播", RangeSel.hitHandle(200, 100, 300, 24, 1) == 0
                && RangeSel.hitHandle(130, 100, 300, 24, 1) == 0);
        check("两线挨着抓近的", RangeSel.hitHandle(108, 100, 120, 24, 1) == 1
                && RangeSel.hitHandle(116, 100, 120, 24, 1) == 2);
        check("单点一条黑线", RangeSel.hitHandle(100, 100, -9999, 24, 2) == 1
                && RangeSel.hitHandle(200, 100, -9999, 24, 2) == 0);
        check("纯播放器无黑线", RangeSel.hitHandle(100, 100, 300, 24, 3) == 0);
        RangeSel drag = new RangeSel(146, 20, 60);
        drag.dragStartTo(30.04);
        near("拖开始针吸附毫秒", drag.start, 30.04, 1e-9);
        check("拖开始不推结束", drag.end == 60);
        drag.dragStartTo(80);
        near("拖开始不交叉停在结束-0.1", drag.start, 59.9, 1e-9);
        check("拖开始交叉时结束不动", drag.end == 60 && drag.length() >= 0.1 - 1e-9);
        drag.dragStartTo(-5);
        near("拖开始钳制到0", drag.start, 0, 1e-9);
        drag.dragEndTo(10);
        check("拖结束不交叉", drag.end > drag.start && drag.start == 0);
        RangeSel drag2 = new RangeSel(146, 20, 60);
        drag2.dragEndTo(25);
        near("拖结束正常", drag2.end, 25, 1e-9);
        check("拖结束不推开始", drag2.start == 20);
        drag2.dragEndTo(999);
        near("拖结束钳制总时长", drag2.end, 146, 1e-9);
        drag2.dragEndTo(20.05);
        near("拖结束最小间隔0.1", drag2.end, 20.1, 1e-9);
        check("拖完选段合法", drag2.validate() == null);
        RangeSel aud = new RangeSel(146, 34.4, 68.8);
        near("松开始线从开始播", aud.auditionStartPos(), 34.4, 1e-9);
        near("松结束针播结束前3秒", aud.auditionEndPos(), 65.8, 1e-9);
        RangeSel audShort = new RangeSel(146, 10, 11);
        near("选段不足3秒松结束从开始播", audShort.auditionEndPos(), 10, 1e-9);
        check("拖动气泡开始毫秒", aud.dragBubbleText(1).equals("开始 00:34.400"));
        check("拖动气泡结束毫秒", aud.dragBubbleText(2).equals("结束 01:08.800"));

        // ---- v1.4 原版剪切页：毫秒精度/分秒毫秒/针/自动播放/三模式/淡入淡出 ----
        check("fmtMs", RangeSel.fmtMs(45.266).equals("00:45.266")
                && RangeSel.fmtMs(100.848).equals("01:40.848")
                && RangeSel.fmtMs(0).equals("00:00.000"));
        RangeSel ms1 = new RangeSel(100.848, 16.214, 61.480);
        near("毫秒选段长度", ms1.length(), 45.266, 1e-9);
        near("毫秒吸附", RangeSel.snap(16.2144), 16.214, 1e-9);
        int[] pt = RangeSel.parts(61.480);
        check("分秒毫秒拆分", pt[0] == 1 && pt[1] == 1 && pt[2] == 480);
        near("分秒毫秒合成进位", RangeSel.fromParts(0, 90, 1500), 91.5, 1e-9);
        near("毫秒加1进位到秒", RangeSel.addUnit(59.999, 2, 1), 60.0, 1e-9);
        near("秒加1进位到分", RangeSel.addUnit(119, 1, 1), 120, 1e-9);
        near("分减1借位", RangeSel.addUnit(90, 0, -1), 30, 1e-9);
        near("毫秒减到0不负", RangeSel.addUnit(0.000, 2, -5), 0, 1e-9);
        near("旧0.1参数兼容", new RangeSel(60, 10.1, 20.2).start, 10.1, 1e-9);
        // 针命中：上方条只抓结束针，下方条只抓开始针，波形内抓近线
        check("上方针抓结束", RangeSel.hitPin(300, 10, 100, 300, 28, 30, 120, 1) == 2);
        check("上方条不抓开始", RangeSel.hitPin(100, 10, 100, 300, 28, 30, 120, 1) == 0);
        check("下方针抓开始", RangeSel.hitPin(100, 140, 100, 300, 28, 30, 120, 1) == 1);
        check("下方条不抓结束", RangeSel.hitPin(300, 140, 100, 300, 28, 30, 120, 1) == 0);
        check("波形内抓近线", RangeSel.hitPin(105, 75, 100, 300, 28, 30, 120, 1) == 1
                && RangeSel.hitPin(200, 75, 100, 300, 28, 30, 120, 1) == 0);
        check("单针下方抓插入", RangeSel.hitPin(100, 140, 100, -9999, 28, 30, 120, 2) == 1
                && RangeSel.hitPin(100, 10, 100, -9999, 28, 30, 120, 2) == 0);
        // 改动时间自动播放
        near("自动播放改开始从开始", RangeSel.autoPlayPos(true, 1, 16.214, 61.480), 16.214, 1e-9);
        near("自动播放改结束前3秒", RangeSel.autoPlayPos(true, 2, 16.214, 61.480), 58.480, 1e-9);
        check("自动播放关不播", RangeSel.autoPlayPos(false, 1, 16, 61) == -1
                && RangeSel.autoPlayPos(false, 2, 16, 61) == -1);
        // 淡入淡出校验
        check("淡入淡出合法", RangeSel.fadeError(500, 500, 45.266) == null);
        check("淡入淡出超选段拦截", RangeSel.fadeError(30000, 20000, 45.266) != null);
        check("淡入淡出负数拦截", RangeSel.fadeError(-1, 0, 10) != null);
        // 三模式真实差别
        Dsp.Pcm tone = sine(440, 10, SR, 1, 0.8);
        Dsp.Pcm cutN = Dsp.cutMode(tone, 1.234, 3.456, Dsp.CUT_NORMAL, 0, 0);
        check("正常模式毫秒精确帧数", Math.abs(cutN.frames() - Math.round(2.222 * SR)) <= 1);
        Dsp.Pcm cutF = Dsp.cutMode(tone, 1.234, 3.456, Dsp.CUT_FAST, 0, 0);
        check("快速模式帧块对齐", cutF.frames() % Dsp.FAST_BLOCK == 0
                && cutF.frames() >= cutN.frames()
                && cutF.frames() - cutN.frames() < 2 * Dsp.FAST_BLOCK);
        Dsp.Pcm cutH = Dsp.cutMode(tone, 1.2345, 3.4565, Dsp.CUT_HI, 0, 0);
        check("高精度采样级帧数", Math.abs(cutH.frames() - Math.round(2.222 * SR)) <= 1);
        // 淡入曲线：线性中点0.5，等功率中点约0.707（用直流信号测增益）
        float[] dc = new float[SR]; java.util.Arrays.fill(dc, 1f);
        Dsp.Pcm dcP = new Dsp.Pcm(dc, 1, SR);
        Dsp.Pcm lin = Dsp.fadeMs(dcP, 1000, 0, false);
        Dsp.Pcm eqp = Dsp.fadeMs(dcP, 1000, 0, true);
        near("线性淡入中点增益", lin.d[SR / 2], 0.5, 0.01);
        near("等功率淡入中点增益", eqp.d[SR / 2], 0.707, 0.01);
        check("淡入起点为0终点满", lin.d[0] == 0 && Math.abs(lin.d[SR - 1] - 1) < 0.01);
        Dsp.Pcm cutFade = Dsp.cutMode(tone, 1, 3, Dsp.CUT_NORMAL, 500, 500);
        check("剪切真加淡入淡出", Math.abs(cutFade.d[0]) < 0.01
                && Math.abs(cutFade.d[cutFade.d.length - 1]) < 0.01);
        // Features 剪切带模式/淡入淡出参数，超长淡入抛错
        Map<String, Double> cm2 = new HashMap<>();
        cm2.put("start", 1.0); cm2.put("end", 3.0);
        cm2.put("cutmode", 1.0); cm2.put("fi_ms", 200.0); cm2.put("fo_ms", 200.0);
        check("剪切快速模式经Features", Features.processAudio(
                Features.byId("cut"), one(tone), cm2, 0).get(0).pcm.frames() % Dsp.FAST_BLOCK == 0);
        Map<String, Double> cm3 = new HashMap<>(cm2);
        cm3.put("fi_ms", 1500.0); cm3.put("fo_ms", 1000.0);
        check("剪切淡入超选段抛错", throwsIAE(() ->
                Features.processAudio(Features.byId("cut"), one(tone), cm3, 0)));

        // ---- v1.5 MP3 真编码（jump3r/LAME）----
        try {
            int[][] mp3Cases = {{44100, 2, 192}, {48000, 2, 320}, {44100, 1, 128}, {22050, 1, 128}};
            for (int[] c : mp3Cases) {
                byte[] mp3 = Mp3.encode(sine(440, 1, c[0], c[1], 0.6), c[2],
                        "天煞财主-剪切", Features.MARK, null, null);
                int[] info = Mp3.firstFrameInfo(mp3);
                check("MP3帧头 sr=" + c[0] + " ch=" + c[1] + " br=" + c[2],
                        info != null && info[0] == c[0] && info[1] == c[2]
                                && (c[1] == 1 ? info[2] == 3 : info[2] != 3));
                double expectBytes = c[2] * 1000.0 / 8; // 1秒
                check("MP3大小约码率x时长 sr=" + c[0],
                        mp3.length > expectBytes * 0.8 && mp3.length < expectBytes * 1.35);
                check("MP3 ID3标题+记号 sr=" + c[0],
                        contains(mp3, "天煞财主-剪切".getBytes("UTF-16LE"))
                                && contains(mp3, Features.MARK.getBytes("UTF-16LE"))
                                && mp3[0] == 'I' && mp3[1] == 'D' && mp3[2] == '3');
            }
            // 不支持采样率自动重采样到44100
            byte[] rsMp3 = Mp3.encode(sine(440, 0.5, 37800, 2, 0.5), 192, "t", Features.MARK, null, null);
            int[] rsInfo = Mp3.firstFrameInfo(rsMp3);
            check("MP3怪采样率重采样44100", rsInfo != null && rsInfo[0] == 44100);
            check("MP3码率钳制", Mp3.clampBitrate(96) == 128 && Mp3.clampBitrate(192) == 192
                    && Mp3.clampBitrate(999) == 320);
            boolean cancelled = false;
            try {
                Mp3.encode(sine(440, 2, SR, 2, 0.5), 192, "t", Features.MARK, null, () -> true);
            } catch (Exception e) { cancelled = "已取消".equals(e.getMessage()); }
            check("MP3编码可取消", cancelled);
            final int[] progMax = {0};
            Mp3.encode(sine(440, 0.5, SR, 2, 0.5), 128, "t", Features.MARK,
                    (pct, msg) -> progMax[0] = Math.max(progMax[0], pct), null);
            check("MP3编码进度到100", progMax[0] == 100);
        } catch (Exception e) {
            check("MP3编码异常: " + e, false);
        }
        // ---- v1.5 保存命名/路径 ----
        check("保存名原名-功能-时间", SaveNames.resultName("天煞财主（国语版）3.mp3", "剪切", null,
                "20261226-0930", "mp3").equals("天煞财主（国语版）3-剪切-20261226-0930.mp3"));
        check("保存名带版本段", SaveNames.resultName("歌.mp3", "伴奏/人声分离", "伴奏版",
                "20261226-0930", "mp3").equals("歌-伴奏_人声分离-伴奏版-20261226-0930.mp3"));
        check("保存名清洗非法字符", SaveNames.sanitize("a/b:c*d?e").equals("a_b_c_d_e"));
        java.util.Set<String> exist = new java.util.HashSet<>(
                java.util.Arrays.asList("a.mp3", "a(1).mp3"));
        check("同名防覆盖序号", SaveNames.uniqueName("a.mp3", exist).equals("a(2).mp3")
                && SaveNames.uniqueName("b.mp3", exist).equals("b.mp3"));
        check("音频保存路径", SaveNames.displayPath(false, "x.mp3")
                .equals("手机存储/Music/音乐剪辑工具/x.mp3")
                && SaveNames.relativePath(false).equals("Music/音乐剪辑工具"));
        check("视频保存路径", SaveNames.displayPath(true, "x.mp4")
                .equals("手机存储/Movies/音乐剪辑工具/x.mp4")
                && SaveNames.isVideoName("x.mp4") && !SaveNames.isVideoName("x.mp3"));
        check("格式归一默认mp3", SaveNames.normFormat(null).equals("mp3")
                && SaveNames.normFormat("wav").equals("wav")
                && SaveNames.normFormat("flac").equals("mp3"));
        check("mime mp3", SaveNames.mimeOf("x.mp3").equals("audio/mpeg")
                && SaveNames.mimeOf("x.m4a").equals("audio/mp4"));
        check("格式转换含MP3选项", Features.byId("format").choices != null
                && Features.byId("format").choices[0].equals("MP3"));
        check("功能总数>=44", Features.ALL.size() >= 44);
        System.out.println("功能总数=" + Features.ALL.size());
        System.out.println("TESTS total=" + total + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }

    static boolean contains(byte[] hay, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= hay.length; i++) {
            for (int j = 0; j < needle.length; j++)
                if (hay[i + j] != needle[j]) continue outer;
            return true;
        }
        return false;
    }
    static List<Dsp.Pcm> one(Dsp.Pcm p) { List<Dsp.Pcm> l = new ArrayList<>(); l.add(p); return l; }
    interface Run { void run(); }
    static boolean throwsIAE(Run r) {
        try { r.run(); return false; } catch (IllegalArgumentException e) { return true; }
    }
    static boolean noCrashEmpty() {
        Dsp.Pcm empty = new Dsp.Pcm(new float[0], 2, 44100);
        try {
            Dsp.cut(empty, 0, 1); Dsp.reverse(empty); Dsp.fade(empty, 1, 1);
            Dsp.gainDb(empty, 6); Dsp.eq(empty, 1, 1, 1); Dsp.reverb(empty, 0.5);
            Dsp.echo(empty, 100, 0.5); Dsp.trimSilence(empty, -45);
            Dsp.splitByCount(empty, 3); Dsp.fitDuration(empty, 1, true);
            return true;
        } catch (Exception e) {
            System.out.println("empty crash: " + e);
            return false;
        }
    }
    /** Goertzel 估某频率能量 */
    static double bandRms(Dsp.Pcm p, double freq) {
        double w = 2 * Math.PI * freq / p.sr;
        double cw = Math.cos(w), coeff = 2 * cw;
        double s0, s1 = 0, s2 = 0;
        for (int i = 0; i < p.frames(); i++) {
            s0 = p.d[i * p.ch] + coeff * s1 - s2;
            s2 = s1; s1 = s0;
        }
        double power = s1 * s1 + s2 * s2 - coeff * s1 * s2;
        return Math.sqrt(Math.max(0, power)) / p.frames() * 2;
    }
}
