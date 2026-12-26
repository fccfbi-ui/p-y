package com.fbi.musiceditor;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import de.sciss.jump3r.mp3.BitStream;
import de.sciss.jump3r.mp3.BRHist;
import de.sciss.jump3r.mp3.GainAnalysis;
import de.sciss.jump3r.mp3.GetAudio;
import de.sciss.jump3r.mp3.ID3Tag;
import de.sciss.jump3r.mp3.Lame;
import de.sciss.jump3r.mp3.LameGlobalFlags;
import de.sciss.jump3r.mp3.MPEGMode;
import de.sciss.jump3r.mp3.Parse;
import de.sciss.jump3r.mp3.Presets;
import de.sciss.jump3r.mp3.Quantize;
import de.sciss.jump3r.mp3.QuantizePVT;
import de.sciss.jump3r.mp3.Reservoir;
import de.sciss.jump3r.mp3.Takehiro;
import de.sciss.jump3r.mp3.VBRTag;
import de.sciss.jump3r.mp3.Version;
import de.sciss.jump3r.mpg.Common;
import de.sciss.jump3r.mpg.Interface;
import de.sciss.jump3r.mpg.MPGLib;

/**
 * 真 MP3 编码：jump3r 1.0.5（LAME 的纯 Java 移植，LGPL v2.1+，
 * Maven Central de.sciss:jump3r，源码 vendored 在 de/sciss/jump3r/，
 * 许可证全文 libs/LGPL-2.1.txt，App 关于页有说明）。
 * 原 jump3r 的 lowlevel.LameEncoder 依赖 javax.sound（安卓没有），
 * 这里照其模块接线方式自己写包装，不抄其代码文本。
 */
public final class Mp3 {
    private Mp3() {}

    public interface Progress { void on(int pct, String msg); }
    public interface Cancel { boolean cancelled(); }

    static final int[] MPEG_RATES = {8000, 11025, 12000, 16000, 22050, 24000, 32000, 44100, 48000};

    public static boolean supportedRate(int sr) {
        for (int r : MPEG_RATES) if (r == sr) return true;
        return false;
    }

    /** 不支持的采样率线性重采样到 44100。 */
    public static Dsp.Pcm toSupportedRate(Dsp.Pcm p) {
        if (supportedRate(p.sr)) return p;
        int outSr = 44100;
        int frames = (int) Math.round(p.frames() * (double) outSr / p.sr);
        float[] out = new float[frames * p.ch];
        for (int i = 0; i < frames; i++) {
            double pos = i * (double) p.sr / outSr;
            int a = (int) pos, b = Math.min(p.frames() - 1, a + 1);
            double t = pos - a;
            for (int c = 0; c < p.ch; c++)
                out[i * p.ch + c] = (float) (p.d[a * p.ch + c] * (1 - t) + p.d[b * p.ch + c] * t);
        }
        return new Dsp.Pcm(out, p.ch, outSr);
    }

    public static int clampBitrate(int kbps) {
        if (kbps <= 128) return 128;
        if (kbps <= 192) return 192;
        return 320;
    }

    /**
     * 编码为 MP3 字节（ID3v2.3 标题 + 凡哥记号注释在最前面）。
     * 手机上纯 Java 编码比实时慢，逐块报进度、可取消。
     */
    public static byte[] encode(Dsp.Pcm pcmIn, int bitrateKbps, String title, String comment,
                                Progress prog, Cancel cancel) throws Exception {
        Dsp.Pcm pcm = toSupportedRate(pcmIn);
        int brate = clampBitrate(bitrateKbps);
        // MPEG2/2.5 低采样率码率上限 160
        if (pcm.sr < 32000 && brate > 160) brate = 160;

        Lame lame = new Lame();
        GetAudio gaud = new GetAudio();
        GainAnalysis ga = new GainAnalysis();
        BitStream bs = new BitStream();
        Presets presets = new Presets();
        QuantizePVT qupvt = new QuantizePVT();
        Quantize qu = new Quantize();
        VBRTag vbr = new VBRTag();
        Version ver = new Version();
        ID3Tag id3 = new ID3Tag();
        Reservoir rv = new Reservoir();
        Takehiro tak = new Takehiro();
        Parse parse = new Parse();
        BRHist hist = new BRHist();
        MPGLib mpg = new MPGLib();
        Interface intf = new Interface();
        Common common = new Common();
        lame.setModules(ga, bs, presets, qupvt, qu, vbr, ver, id3, mpg);
        bs.setModules(ga, mpg, ver, vbr);
        id3.setModules(bs, ver);
        presets.setModules(lame);
        qu.setModules(bs, rv, qupvt, tak);
        qupvt.setModules(tak, rv, lame.enc.psy);
        rv.setModules(bs);
        tak.setModules(qupvt);
        vbr.setModules(lame, bs, ver);
        gaud.setModules(parse, mpg);
        parse.setModules(ver, id3, presets);
        mpg.setModules(intf, common);
        intf.setModules(vbr, common);
        hist.hashCode(); // 与原包装一致地实例化（历史统计模块）

        LameGlobalFlags gfp = lame.lame_init();
        gfp.num_channels = pcm.ch;
        gfp.in_samplerate = pcm.sr;
        gfp.out_samplerate = pcm.sr;
        gfp.mode = pcm.ch == 1 ? MPEGMode.MONO : MPEGMode.JOINT_STEREO;
        gfp.brate = brate;
        gfp.quality = 5; // 中等质量，手机速度/音质平衡
        gfp.bWriteVbrTag = false;
        id3.id3tag_init(gfp);
        gfp.write_id3tag_automatic = false; // ID3 我们自己写
        gfp.findReplayGain = false;
        int rc = lame.lame_init_params(gfp);
        if (rc < 0) throw new Exception("MP3 编码器初始化失败（采样率 " + pcm.sr + " 码率 " + brate + "）");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(id3v23(title, comment));
        int frames = pcm.frames();
        int chunk = 8192;
        byte[] mp3buf = new byte[chunk * 2 + 8192];
        int[] left = new int[chunk], right = new int[chunk];
        try {
            for (int pos = 0; pos < frames; pos += chunk) {
                if (cancel != null && cancel.cancelled()) throw new Exception("已取消");
                int n = Math.min(chunk, frames - pos);
                for (int i = 0; i < n; i++) {
                    float l = clamp(pcm.d[(pos + i) * pcm.ch]);
                    float r = pcm.ch == 2 ? clamp(pcm.d[(pos + i) * pcm.ch + 1]) : l;
                    left[i] = (int) (l * 2147483647.0);
                    right[i] = (int) (r * 2147483647.0);
                }
                int wrote = lame.lame_encode_buffer_int(gfp, left, right, n, mp3buf, 0, mp3buf.length);
                if (wrote < 0) throw new Exception("MP3 编码失败，代码 " + wrote);
                out.write(mp3buf, 0, wrote);
                if (prog != null) {
                    int pct = frames == 0 ? 100 : (int) ((pos + n) * 100L / frames);
                    prog.on(pct, "编码 MP3 " + brate + "kbps… " + pct + "%（纯软件编码，请稍等）");
                }
            }
            int wrote = lame.lame_encode_flush(gfp, mp3buf, 0, mp3buf.length);
            if (wrote > 0) out.write(mp3buf, 0, wrote);
        } finally {
            try { lame.lame_close(gfp); } catch (Exception ignored) {}
        }
        return out.toByteArray();
    }

    static float clamp(float v) { return v > 1f ? 1f : (v < -1f ? -1f : v); }

    /** ID3v2.3：TIT2 标题 + COMM 注释（UTF-16LE 带 BOM，中文不乱码）。 */
    public static byte[] id3v23(String title, String comment) {
        ByteArrayOutputStream frames = new ByteArrayOutputStream();
        writeTextFrame(frames, "TIT2", title == null ? "" : title);
        // COMM: encoding(1) + language(3) + descriptor(UTF16 null 2字节) + text
        byte[] text = utf16(comment == null ? "" : comment);
        ByteArrayOutputStream comm = new ByteArrayOutputStream();
        comm.write(1);
        comm.write('z'); comm.write('h'); comm.write('o');
        comm.write(0); comm.write(0);
        comm.write(text, 0, text.length);
        writeFrame(frames, "COMM", comm.toByteArray());
        byte[] body = frames.toByteArray();
        ByteArrayOutputStream tag = new ByteArrayOutputStream();
        tag.write('I'); tag.write('D'); tag.write('3');
        tag.write(3); tag.write(0); tag.write(0);
        int size = body.length;
        tag.write((size >> 21) & 0x7F); tag.write((size >> 14) & 0x7F);
        tag.write((size >> 7) & 0x7F); tag.write(size & 0x7F);
        tag.write(body, 0, body.length);
        return tag.toByteArray();
    }

    static byte[] utf16(String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_16LE);
        byte[] out = new byte[b.length + 2];
        out[0] = (byte) 0xFF; out[1] = (byte) 0xFE;
        System.arraycopy(b, 0, out, 2, b.length);
        return out;
    }

    static void writeTextFrame(ByteArrayOutputStream frames, String id, String text) {
        byte[] t = utf16(text);
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(1); // UTF-16
        body.write(t, 0, t.length);
        writeFrame(frames, id, body.toByteArray());
    }

    static void writeFrame(ByteArrayOutputStream frames, String id, byte[] body) {
        for (int i = 0; i < 4; i++) frames.write(id.charAt(i));
        int n = body.length;
        frames.write((n >> 24) & 0xFF); frames.write((n >> 16) & 0xFF);
        frames.write((n >> 8) & 0xFF); frames.write(n & 0xFF);
        frames.write(0); frames.write(0); // flags
        frames.write(body, 0, body.length);
    }

    /** 解析第一帧 MP3 帧头（跳过 ID3）：返回 {采样率, 码率kbps, 声道模式}，无效返回 null。 */
    public static int[] firstFrameInfo(byte[] mp3) {
        int off = 0;
        if (mp3.length > 10 && mp3[0] == 'I' && mp3[1] == 'D' && mp3[2] == '3') {
            int size = ((mp3[6] & 0x7F) << 21) | ((mp3[7] & 0x7F) << 14)
                    | ((mp3[8] & 0x7F) << 7) | (mp3[9] & 0x7F);
            off = 10 + size;
        }
        int[] brV1 = {0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320};
        int[] brV2 = {0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160};
        int[] srV1 = {44100, 48000, 32000};
        int[] srV2 = {22050, 24000, 16000};
        int[] srV25 = {11025, 12000, 8000};
        for (int i = off; i + 4 <= mp3.length; i++) {
            int h = ((mp3[i] & 0xFF) << 24) | ((mp3[i + 1] & 0xFF) << 16)
                    | ((mp3[i + 2] & 0xFF) << 8) | (mp3[i + 3] & 0xFF);
            if ((h >>> 21) != 0x7FF) continue;
            int version = (h >> 19) & 3;      // 3=MPEG1 2=MPEG2 0=MPEG2.5
            int layer = (h >> 17) & 3;        // 1=Layer III
            if (version == 1 || layer != 1) continue;
            int brIdx = (h >> 12) & 0xF, srIdx = (h >> 10) & 3;
            if (brIdx == 0 || brIdx == 15 || srIdx == 3) continue;
            int br = version == 3 ? brV1[brIdx] : brV2[brIdx];
            int sr = version == 3 ? srV1[srIdx] : (version == 2 ? srV2[srIdx] : srV25[srIdx]);
            int chMode = (h >> 6) & 3;        // 3=单声道
            return new int[]{sr, br, chMode};
        }
        return null;
    }
}
