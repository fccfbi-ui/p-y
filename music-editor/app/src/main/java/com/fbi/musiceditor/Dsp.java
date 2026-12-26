package com.fbi.musiceditor;

import java.util.ArrayList;
import java.util.List;

/** 纯 Java DSP 核心（不依赖 Android，可桌面单测）。PCM 为交织 float，范围约 -1..1。 */
public final class Dsp {
    private Dsp() {}

    public static final class Pcm {
        public final float[] d; public final int ch; public final int sr;
        public Pcm(float[] d, int ch, int sr) {
            this.d = d == null ? new float[0] : d;
            this.ch = Math.max(1, Math.min(2, ch));
            this.sr = sr <= 0 ? 44100 : sr;
        }
        public int frames() { return d.length / ch; }
        public double seconds() { return frames() / (double) sr; }
        public Pcm copy() { return new Pcm(d.clone(), ch, sr); }
    }

    static float clamp(float v) { return v > 1f ? 1f : (v < -1f ? -1f : v); }
    static void clampAll(float[] a) { for (int i = 0; i < a.length; i++) a[i] = clamp(a[i]); }

    public static Pcm silence(double sec, int sr, int ch) {
        int f = Math.max(0, (int) Math.round(sec * sr));
        return new Pcm(new float[f * ch], ch, sr);
    }

    public static Pcm cut(Pcm p, double startSec, double endSec) {
        int a = clampFrame(p, (int) Math.round(startSec * p.sr));
        int b = clampFrame(p, (int) Math.round(endSec * p.sr));
        if (b < a) { int t = a; a = b; b = t; }
        float[] out = new float[(b - a) * p.ch];
        System.arraycopy(p.d, a * p.ch, out, 0, out.length);
        return new Pcm(out, p.ch, p.sr);
    }
    static int clampFrame(Pcm p, int f) { return Math.max(0, Math.min(p.frames(), f)); }

    // ---- v1.4 剪切三模式（照原版：正常/快速/高精度，处理路径真实不同）----
    public static final int CUT_NORMAL = 0; // 正常：毫秒精确起止 + 线性毫秒淡入淡出
    public static final int CUT_FAST = 1;   // 快速：起止按 1024 采样帧块对齐（约23ms@44.1k），淡入淡出按10ms块
    public static final int CUT_HI = 2;     // 高精度：采样级精确 + 等功率淡入淡出 + 两端0.5ms防咔哒
    public static final int FAST_BLOCK = 1024;

    /** 毫秒淡入淡出：equalPower=true 用等功率曲线（中点增益约0.707），false 线性（中点0.5）。 */
    public static Pcm fadeMs(Pcm p, double fadeInMs, double fadeOutMs, boolean equalPower) {
        float[] out = p.d.clone();
        int fi = Math.min(p.frames(), (int) Math.round(fadeInMs * p.sr / 1000.0));
        int fo = Math.min(p.frames(), (int) Math.round(fadeOutMs * p.sr / 1000.0));
        for (int i = 0; i < fi; i++) {
            double t = fi <= 1 ? 1 : (double) i / (fi - 1);
            float g = (float) (equalPower ? Math.sin(t * Math.PI / 2) : t);
            for (int c = 0; c < p.ch; c++) out[i * p.ch + c] *= g;
        }
        for (int i = 0; i < fo; i++) {
            int idx = p.frames() - 1 - i;
            double t = fo <= 1 ? 1 : (double) i / (fo - 1);
            float g = (float) (equalPower ? Math.sin(t * Math.PI / 2) : t);
            for (int c = 0; c < p.ch; c++) out[idx * p.ch + c] *= g;
        }
        return new Pcm(out, p.ch, p.sr);
    }

    /**
     * 剪切三模式：mode 见 CUT_*。fadeInMs/fadeOutMs 为剪切结果的淡入/淡出毫秒。
     * 快速模式起止对齐到 FAST_BLOCK 帧块边界（开始向下、结束向上，不丢内容，偏差<1块约23ms）。
     */
    public static Pcm cutMode(Pcm p, double startSec, double endSec, int mode,
                              double fadeInMs, double fadeOutMs) {
        int a, b;
        double fi = Math.max(0, fadeInMs), fo = Math.max(0, fadeOutMs);
        if (mode == CUT_FAST) {
            a = (int) (Math.floor(startSec * p.sr / FAST_BLOCK) * FAST_BLOCK);
            b = (int) (Math.ceil(endSec * p.sr / FAST_BLOCK) * FAST_BLOCK);
            fi = Math.round(fi / 10.0) * 10;
            fo = Math.round(fo / 10.0) * 10;
        } else if (mode == CUT_HI) {
            a = (int) Math.round(startSec * p.sr);
            b = (int) Math.round(endSec * p.sr);
        } else {
            a = (int) Math.round(Math.round(startSec * 1000) * p.sr / 1000.0);
            b = (int) Math.round(Math.round(endSec * 1000) * p.sr / 1000.0);
        }
        a = clampFrame(p, a); b = clampFrame(p, b);
        if (b < a) { int t = a; a = b; b = t; }
        float[] seg = new float[(b - a) * p.ch];
        System.arraycopy(p.d, a * p.ch, seg, 0, seg.length);
        Pcm out = new Pcm(seg, p.ch, p.sr);
        if (mode == CUT_HI) {
            // 等功率淡入淡出；没设淡入淡出时两端各 0.5ms 微淡防咔哒声
            out = fadeMs(out, fi > 0 ? fi : 0.5, fo > 0 ? fo : 0.5, true);
        } else if (fi > 0 || fo > 0) {
            out = fadeMs(out, fi, fo, false);
        }
        return out;
    }

    /** 统一采样率/声道（线性重采样 + 声道转换），供合成/混音用。 */
    public static Pcm conform(Pcm p, int sr, int ch) {
        Pcm q = p;
        if (q.ch != ch) {
            float[] out = new float[q.frames() * ch];
            for (int i = 0; i < q.frames(); i++) {
                if (ch == 1) out[i] = (q.d[i * 2] + q.d[i * 2 + 1]) * 0.5f;
                else { out[i * 2] = q.d[i * q.ch]; out[i * 2 + 1] = q.d[i * q.ch]; }
            }
            q = new Pcm(out, ch, q.sr);
        }
        if (q.sr != sr && q.frames() > 0) {
            int nf = Math.max(1, (int) Math.round(q.frames() * (double) sr / q.sr));
            float[] out = new float[nf * ch];
            double step = (double) q.sr / sr;
            for (int i = 0; i < nf; i++) {
                double pos = i * step;
                int i0 = Math.min(q.frames() - 1, (int) pos);
                int i1 = Math.min(q.frames() - 1, i0 + 1);
                float frac = (float) (pos - i0);
                for (int c = 0; c < ch; c++)
                    out[i * ch + c] = q.d[i0 * ch + c] * (1 - frac) + q.d[i1 * ch + c] * frac;
            }
            q = new Pcm(out, ch, sr);
        }
        return q;
    }

    public static Pcm concat(List<Pcm> list) {
        if (list.isEmpty()) return silence(0, 44100, 2);
        int sr = list.get(0).sr, ch = list.get(0).ch, total = 0;
        List<Pcm> cs = new ArrayList<>();
        for (Pcm p : list) { Pcm c = conform(p, sr, ch); cs.add(c); total += c.frames(); }
        float[] out = new float[total * ch];
        int off = 0;
        for (Pcm c : cs) { System.arraycopy(c.d, 0, out, off, c.d.length); off += c.d.length; }
        return new Pcm(out, ch, sr);
    }

    public static Pcm mix(Pcm a, Pcm b, double gainA, double gainB) {
        Pcm bb = conform(b, a.sr, a.ch);
        int f = Math.max(a.frames(), bb.frames());
        float[] out = new float[f * a.ch];
        for (int i = 0; i < out.length; i++) {
            float va = i < a.d.length ? a.d[i] : 0f;
            float vb = i < bb.d.length ? bb.d[i] : 0f;
            out[i] = clamp((float) (va * gainA + vb * gainB));
        }
        return new Pcm(out, a.ch, a.sr);
    }

    /** 重采样变速（速度变、音调随之变）。factor>1 变快变短。 */
    public static Pcm resampleSpeed(Pcm p, double factor) {
        if (factor <= 0.05) factor = 0.05;
        int nf = Math.max(1, (int) Math.round(p.frames() / factor));
        float[] out = new float[nf * p.ch];
        for (int i = 0; i < nf; i++) {
            double pos = i * factor;
            int i0 = Math.min(p.frames() - 1, (int) pos);
            int i1 = Math.min(p.frames() - 1, i0 + 1);
            float frac = (float) (pos - i0);
            for (int c = 0; c < p.ch; c++)
                out[i * p.ch + c] = p.d[i0 * p.ch + c] * (1 - frac) + p.d[i1 * p.ch + c] * frac;
        }
        return new Pcm(out, p.ch, p.sr);
    }

    /** WSOLA 简版时间拉伸：durationFactor>1 变长（变慢），音调基本不变。 */
    public static Pcm timeStretch(Pcm p, double durationFactor) {
        if (p.frames() < 2048 || durationFactor <= 0.1) return resampleSpeed(p, 1.0 / Math.max(0.1, durationFactor));
        int win = 1024, hopOut = 256;
        double hopIn = hopOut / durationFactor;
        int outFrames = (int) (p.frames() * durationFactor) + win;
        float[] out = new float[outFrames * p.ch];
        float[] wsum = new float[outFrames];
        float[] window = new float[win];
        for (int i = 0; i < win; i++) window[i] = 0.5f - 0.5f * (float) Math.cos(2 * Math.PI * i / (win - 1));
        int search = 256;
        int outPos = 0;
        double inPosD = 0;
        int prevIn = -1;
        while (outPos + win < outFrames) {
            int inPos = (int) Math.round(inPosD);
            if (inPos + win >= p.frames()) break;
            if (prevIn >= 0 && outPos > 0) {
                // 在目标位置附近找与已输出重叠段最像的位置（只比对单声道混合）
                int best = inPos; double bestScore = -1e18;
                int cmp = Math.min(256, win - hopOut);
                for (int cand = Math.max(0, inPos - search); cand <= Math.min(p.frames() - win, inPos + search); cand += 4) {
                    double s = 0;
                    for (int i = 0; i < cmp; i += 2) {
                        float ref = out[(outPos + i) * p.ch];
                        float v = p.d[(cand + i) * p.ch];
                        s -= (ref - v) * (ref - v);
                    }
                    if (s > bestScore) { bestScore = s; best = cand; }
                }
                inPos = best;
            }
            for (int i = 0; i < win; i++) {
                float w = window[i];
                for (int c = 0; c < p.ch; c++)
                    out[(outPos + i) * p.ch + c] += p.d[(inPos + i) * p.ch + c] * w;
                wsum[outPos + i] += w;
            }
            prevIn = inPos;
            outPos += hopOut;
            inPosD += hopIn;
            if (inPosD + win >= p.frames()) break;
        }
        int realFrames = Math.min(outFrames, outPos + win);
        float[] fin = new float[realFrames * p.ch];
        for (int i = 0; i < realFrames; i++) {
            float div = wsum[i] > 0.2f ? wsum[i] : 1f;
            for (int c = 0; c < p.ch; c++) fin[i * p.ch + c] = clamp(out[i * p.ch + c] / div);
        }
        return new Pcm(fin, p.ch, p.sr);
    }

    /** 变速不变调。factor>1 变快。 */
    public static Pcm speedKeepPitch(Pcm p, double factor) {
        return timeStretch(p, 1.0 / Math.max(0.1, factor));
    }

    /** 变调不变时长：先重采样改音调，再 WSOLA 拉回原时长。 */
    public static Pcm pitchShift(Pcm p, double semitones) {
        double ratio = Math.pow(2.0, semitones / 12.0);
        Pcm r = resampleSpeed(p, ratio);
        Pcm s = timeStretch(r, ratio);
        // 对齐到原时长
        if (s.frames() > p.frames()) s = cut(s, 0, p.seconds());
        return s;
    }

    public static Pcm segmentPitch(Pcm p, double start, double end, double semitones) {
        Pcm head = cut(p, 0, start), mid = pitchShift(cut(p, start, end), semitones), tail = cut(p, end, p.seconds());
        List<Pcm> l = new ArrayList<>(); l.add(head); l.add(mid); l.add(tail);
        return concat(l);
    }

    public static Pcm gainDb(Pcm p, double db) {
        double g = Math.pow(10, db / 20.0);
        float[] out = new float[p.d.length];
        for (int i = 0; i < out.length; i++) out[i] = clamp((float) (p.d[i] * g));
        return new Pcm(out, p.ch, p.sr);
    }

    public static Pcm segmentGain(Pcm p, double start, double end, double db) {
        float[] out = p.d.clone();
        double g = Math.pow(10, db / 20.0);
        int a = clampFrame(p, (int) (start * p.sr)), b = clampFrame(p, (int) (end * p.sr));
        for (int i = a; i < b; i++)
            for (int c = 0; c < p.ch; c++) out[i * p.ch + c] = clamp((float) (out[i * p.ch + c] * g));
        return new Pcm(out, p.ch, p.sr);
    }

    public static Pcm fade(Pcm p, double fadeInSec, double fadeOutSec) {
        float[] out = p.d.clone();
        int fi = Math.min(p.frames(), (int) (fadeInSec * p.sr));
        int fo = Math.min(p.frames(), (int) (fadeOutSec * p.sr));
        for (int i = 0; i < fi; i++) {
            float g = fi == 0 ? 1 : (float) i / fi;
            for (int c = 0; c < p.ch; c++) out[i * p.ch + c] *= g;
        }
        for (int i = 0; i < fo; i++) {
            int idx = p.frames() - 1 - i;
            float g = fo == 0 ? 1 : (float) i / fo;
            for (int c = 0; c < p.ch; c++) out[idx * p.ch + c] *= g;
        }
        return new Pcm(out, p.ch, p.sr);
    }

    public static Pcm trimSilence(Pcm p, double thresholdDb) {
        double th = Math.pow(10, thresholdDb / 20.0);
        int a = 0, b = p.frames() - 1;
        while (a < p.frames() && framePeak(p, a) < th) a++;
        while (b > a && framePeak(p, b) < th) b--;
        if (a >= p.frames()) return silence(0.01, p.sr, p.ch);
        return cut(p, a / (double) p.sr, (b + 1) / (double) p.sr);
    }
    static float framePeak(Pcm p, int f) {
        float m = 0;
        for (int c = 0; c < p.ch; c++) m = Math.max(m, Math.abs(p.d[f * p.ch + c]));
        return m;
    }

    public static List<Pcm> splitByCount(Pcm p, int parts) {
        parts = Math.max(1, parts);
        List<Pcm> out = new ArrayList<>();
        double each = p.seconds() / parts;
        for (int i = 0; i < parts; i++) out.add(cut(p, i * each, (i + 1) * each));
        return out;
    }
    public static List<Pcm> splitBySeconds(Pcm p, double sec) {
        if (sec <= 0) sec = 10;
        int parts = Math.max(1, (int) Math.ceil(p.seconds() / sec));
        List<Pcm> out = new ArrayList<>();
        for (int i = 0; i < parts; i++) out.add(cut(p, i * sec, Math.min(p.seconds(), (i + 1) * sec)));
        return out;
    }

    public static Pcm fitDuration(Pcm p, double targetSec, boolean loop) {
        int target = Math.max(0, (int) Math.round(targetSec * p.sr));
        float[] out = new float[target * p.ch];
        if (p.frames() == 0) return new Pcm(out, p.ch, p.sr);
        for (int i = 0; i < target; i++) {
            int src = loop ? i % p.frames() : i;
            if (src >= p.frames()) break;
            for (int c = 0; c < p.ch; c++) out[i * p.ch + c] = p.d[src * p.ch + c];
        }
        return new Pcm(out, p.ch, p.sr);
    }

    public static Pcm insertAt(Pcm base, Pcm ins, double atSec) {
        Pcm b2 = conform(ins, base.sr, base.ch);
        double at = Math.max(0, Math.min(base.seconds(), atSec));
        List<Pcm> l = new ArrayList<>();
        l.add(cut(base, 0, at)); l.add(b2); l.add(cut(base, at, base.seconds()));
        return concat(l);
    }

    public static Pcm removePauses(Pcm p, double thresholdDb, double minPauseSec) {
        double th = Math.pow(10, thresholdDb / 20.0);
        int minFrames = (int) (minPauseSec * p.sr);
        List<Pcm> keep = new ArrayList<>();
        int i = 0, segStart = 0;
        while (i < p.frames()) {
            if (framePeak(p, i) < th) {
                int j = i;
                while (j < p.frames() && framePeak(p, j) < th) j++;
                if (j - i >= minFrames) {
                    if (i > segStart) keep.add(cut(p, segStart / (double) p.sr, i / (double) p.sr));
                    segStart = j;
                }
                i = j;
            } else i++;
        }
        if (segStart < p.frames()) keep.add(cut(p, segStart / (double) p.sr, p.seconds()));
        if (keep.isEmpty()) return silence(0.01, p.sr, p.ch);
        return concat(keep);
    }

    /** 闪避：主轨有声时把背景轨压低 duckDb。 */
    public static Pcm duck(Pcm main, Pcm bg, double duckDb, double thresholdDb) {
        Pcm b2 = conform(bg, main.sr, main.ch);
        int f = Math.max(main.frames(), b2.frames());
        float[] out = new float[f * main.ch];
        double duckGain = Math.pow(10, -Math.abs(duckDb) / 20.0);
        double th = Math.pow(10, thresholdDb / 20.0);
        double env = 0, g = 1;
        double atk = Math.exp(-1.0 / (0.01 * main.sr));
        double rel = Math.exp(-1.0 / (0.25 * main.sr));
        double envRel = Math.exp(-1.0 / (0.08 * main.sr));
        for (int i = 0; i < f; i++) {
            float mp = i < main.frames() ? framePeak(main, i) : 0;
            env = Math.max(mp, env * envRel);
            double target = env > th ? duckGain : 1.0;
            g = target < g ? g * atk + target * (1 - atk) : g * rel + target * (1 - rel);
            for (int c = 0; c < main.ch; c++) {
                float va = i < main.frames() ? main.d[i * main.ch + c] : 0;
                float vb = i < b2.frames() ? b2.d[i * main.ch + c] : 0;
                out[i * main.ch + c] = clamp((float) (va + vb * g));
            }
        }
        return new Pcm(out, main.ch, main.sr);
    }

    // ---- biquad ----
    static final class Biquad {
        double b0, b1, b2, a1, a2, x1, x2, y1, y2;
        static Biquad lowShelf(double sr, double freq, double db) { return shelf(sr, freq, db, true); }
        static Biquad highShelf(double sr, double freq, double db) { return shelf(sr, freq, db, false); }
        static Biquad shelf(double sr, double freq, double db, boolean low) {
            Biquad q = new Biquad();
            double A = Math.pow(10, db / 40), w = 2 * Math.PI * freq / sr;
            double alpha = Math.sin(w) / 2 * Math.sqrt(2);
            double cw = Math.cos(w), sq = 2 * Math.sqrt(A) * alpha;
            double a0;
            if (low) {
                q.b0 = A * ((A + 1) - (A - 1) * cw + sq);
                q.b1 = 2 * A * ((A - 1) - (A + 1) * cw);
                q.b2 = A * ((A + 1) - (A - 1) * cw - sq);
                a0 = (A + 1) + (A - 1) * cw + sq;
                q.a1 = -2 * ((A - 1) + (A + 1) * cw);
                q.a2 = (A + 1) + (A - 1) * cw - sq;
            } else {
                q.b0 = A * ((A + 1) + (A - 1) * cw + sq);
                q.b1 = -2 * A * ((A - 1) + (A + 1) * cw);
                q.b2 = A * ((A + 1) + (A - 1) * cw - sq);
                a0 = (A + 1) - (A - 1) * cw + sq;
                q.a1 = 2 * ((A - 1) - (A + 1) * cw);
                q.a2 = (A + 1) - (A - 1) * cw - sq;
            }
            q.b0 /= a0; q.b1 /= a0; q.b2 /= a0; q.a1 /= a0; q.a2 /= a0;
            return q;
        }
        static Biquad peaking(double sr, double freq, double db, double Q) {
            Biquad q = new Biquad();
            double A = Math.pow(10, db / 40), w = 2 * Math.PI * freq / sr;
            double alpha = Math.sin(w) / (2 * Q), cw = Math.cos(w);
            double a0 = 1 + alpha / A;
            q.b0 = (1 + alpha * A) / a0; q.b1 = -2 * cw / a0; q.b2 = (1 - alpha * A) / a0;
            q.a1 = -2 * cw / a0; q.a2 = (1 - alpha / A) / a0;
            return q;
        }
        static Biquad lowpass(double sr, double freq, double Q) {
            Biquad q = new Biquad();
            double w = 2 * Math.PI * freq / sr, alpha = Math.sin(w) / (2 * Q), cw = Math.cos(w);
            double a0 = 1 + alpha;
            q.b0 = (1 - cw) / 2 / a0; q.b1 = (1 - cw) / a0; q.b2 = q.b0;
            q.a1 = -2 * cw / a0; q.a2 = (1 - alpha) / a0;
            return q;
        }
        static Biquad highpass(double sr, double freq, double Q) {
            Biquad q = new Biquad();
            double w = 2 * Math.PI * freq / sr, alpha = Math.sin(w) / (2 * Q), cw = Math.cos(w);
            double a0 = 1 + alpha;
            q.b0 = (1 + cw) / 2 / a0; q.b1 = -(1 + cw) / a0; q.b2 = q.b0;
            q.a1 = -2 * cw / a0; q.a2 = (1 - alpha) / a0;
            return q;
        }
        float process(float x) {
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = x; y2 = y1; y1 = y;
            return (float) y;
        }
    }

    static Pcm applyFilters(Pcm p, java.util.function.Supplier<Biquad[]> maker) {
        float[] out = new float[p.d.length];
        Biquad[][] chains = new Biquad[p.ch][];
        for (int c = 0; c < p.ch; c++) chains[c] = maker.get();
        for (int i = 0; i < p.frames(); i++)
            for (int c = 0; c < p.ch; c++) {
                float v = p.d[i * p.ch + c];
                for (Biquad b : chains[c]) v = b.process(v);
                out[i * p.ch + c] = clamp(v);
            }
        return new Pcm(out, p.ch, p.sr);
    }

    public static Pcm eq(Pcm p, double lowDb, double midDb, double highDb) {
        return applyFilters(p, () -> new Biquad[]{
                Biquad.lowShelf(p.sr, 200, lowDb),
                Biquad.peaking(p.sr, 1000, midDb, 0.9),
                Biquad.highShelf(p.sr, 6000, highDb)});
    }

    /** 频段隔离：band 0=低频(贝斯) 1=中频 2=高频。 */
    public static Pcm bandIsolate(Pcm p, int band) {
        if (band == 0) return applyFilters(p, () -> new Biquad[]{
                Biquad.lowpass(p.sr, 250, 0.707), Biquad.lowpass(p.sr, 250, 0.707)});
        if (band == 2) return applyFilters(p, () -> new Biquad[]{
                Biquad.highpass(p.sr, 4000, 0.707), Biquad.highpass(p.sr, 4000, 0.707)});
        return applyFilters(p, () -> new Biquad[]{
                Biquad.highpass(p.sr, 300, 0.707), Biquad.lowpass(p.sr, 3400, 0.707)});
    }

    public static Pcm surround(Pcm p, double amount) {
        Pcm s = conform(p, p.sr, 2);
        int delay = (int) (0.012 * p.sr);
        float[] out = new float[s.d.length];
        for (int i = 0; i < s.frames(); i++) {
            float l = s.d[i * 2], r = s.d[i * 2 + 1];
            float dl = i >= delay ? s.d[(i - delay) * 2 + 1] : 0;
            float dr = i >= delay ? s.d[(i - delay) * 2] : 0;
            float side = (l - r) * 0.5f;
            out[i * 2] = clamp((float) (l + amount * (side - dl * 0.4)));
            out[i * 2 + 1] = clamp((float) (r - amount * (side - dr * 0.4)));
        }
        return new Pcm(out, 2, p.sr);
    }

    public static Pcm[] stereoSplit(Pcm p) {
        Pcm s = conform(p, p.sr, 2);
        float[] l = new float[s.frames()], r = new float[s.frames()];
        for (int i = 0; i < s.frames(); i++) { l[i] = s.d[i * 2]; r[i] = s.d[i * 2 + 1]; }
        return new Pcm[]{new Pcm(l, 1, p.sr), new Pcm(r, 1, p.sr)};
    }

    public static Pcm stereoMerge(Pcm left, Pcm right) {
        Pcm l = conform(left, left.sr, 1), r = conform(right, left.sr, 1);
        int f = Math.max(l.frames(), r.frames());
        float[] out = new float[f * 2];
        for (int i = 0; i < f; i++) {
            out[i * 2] = i < l.frames() ? l.d[i] : 0;
            out[i * 2 + 1] = i < r.frames() ? r.d[i] : 0;
        }
        return new Pcm(out, 2, left.sr);
    }

    /** 本地降噪：噪声门 + 高频轻衰减。strength 0..1。 */
    public static Pcm denoise(Pcm p, double strength) {
        double thDb = -50 + strength * 25; // -50..-25 dB 门限
        double th = Math.pow(10, thDb / 20.0);
        float[] out = new float[p.d.length];
        double env = 0, g = 1;
        double atk = Math.exp(-1.0 / (0.005 * p.sr));
        double rel = Math.exp(-1.0 / (0.08 * p.sr));
        double floor = 1 - strength * 0.92;
        for (int i = 0; i < p.frames(); i++) {
            float pk = framePeak(p, i);
            env = Math.max(pk, env * rel);
            double target = env > th ? 1.0 : floor;
            g = target > g ? g * atk + target * (1 - atk) : g * rel + target * (1 - rel);
            for (int c = 0; c < p.ch; c++) out[i * p.ch + c] = clamp((float) (p.d[i * p.ch + c] * g));
        }
        return new Pcm(out, p.ch, p.sr);
    }

    /** 音频修复：削波段插值 + 爆音(单点突跳)中值平滑。 */
    public static Pcm repair(Pcm p) {
        float[] out = p.d.clone();
        for (int c = 0; c < p.ch; c++) {
            int i = 0;
            while (i < p.frames()) {
                if (Math.abs(out[i * p.ch + c]) >= 0.999f) {
                    int j = i;
                    while (j < p.frames() && Math.abs(out[j * p.ch + c]) >= 0.999f) j++;
                    float a = i > 0 ? out[(i - 1) * p.ch + c] : 0;
                    float b = j < p.frames() ? out[j * p.ch + c] : 0;
                    for (int k = i; k < j; k++) {
                        float t = (float) (k - i + 1) / (j - i + 1);
                        // 用正弦拱形补削掉的波峰
                        float lin = a * (1 - t) + b * t;
                        float sign = out[k * p.ch + c] >= 0 ? 1 : -1;
                        float rec = lin + sign * 0.15f * (float) Math.sin(Math.PI * t);
                        out[k * p.ch + c] = Math.max(-0.97f, Math.min(0.97f, rec));
                    }
                    i = j;
                } else i++;
            }
            for (int k = 1; k < p.frames() - 1; k++) {
                float prev = out[(k - 1) * p.ch + c], cur = out[k * p.ch + c], next = out[(k + 1) * p.ch + c];
                if (Math.abs(cur - prev) > 0.6 && Math.abs(cur - next) > 0.6 && Math.abs(prev - next) < 0.2)
                    out[k * p.ch + c] = (prev + next) * 0.5f;
            }
        }
        return new Pcm(out, p.ch, p.sr);
    }

    public static Pcm echo(Pcm p, double delayMs, double decay) {
        int delay = Math.max(1, (int) (delayMs / 1000.0 * p.sr));
        float[] out = new float[p.d.length + delay * p.ch * 3];
        System.arraycopy(p.d, 0, out, 0, p.d.length);
        for (int i = 0; i < out.length; i++) {
            int src = i - delay * p.ch;
            if (src >= 0) out[i] = clamp((float) (out[i] + out[src] * decay));
        }
        return new Pcm(out, p.ch, p.sr);
    }

    public static Pcm chorus(Pcm p, double depth) {
        float[] out = new float[p.d.length];
        double baseDelay = 0.018 * p.sr, modDepth = depth * 0.008 * p.sr;
        for (int i = 0; i < p.frames(); i++) {
            double dly = baseDelay + modDepth * Math.sin(2 * Math.PI * 0.6 * i / p.sr);
            int src = i - (int) dly;
            for (int c = 0; c < p.ch; c++) {
                float wet = src >= 0 ? p.d[src * p.ch + c] : 0;
                out[i * p.ch + c] = clamp(p.d[i * p.ch + c] * 0.7f + wet * 0.45f);
            }
        }
        return new Pcm(out, p.ch, p.sr);
    }

    public static Pcm reverse(Pcm p) {
        float[] out = new float[p.d.length];
        for (int i = 0; i < p.frames(); i++)
            for (int c = 0; c < p.ch; c++)
                out[i * p.ch + c] = p.d[(p.frames() - 1 - i) * p.ch + c];
        return new Pcm(out, p.ch, p.sr);
    }

    public static Pcm invertPhase(Pcm p) {
        float[] out = new float[p.d.length];
        for (int i = 0; i < out.length; i++) out[i] = -p.d[i];
        return new Pcm(out, p.ch, p.sr);
    }

    public static Pcm radio(Pcm p) {
        Pcm f = applyFilters(p, () -> new Biquad[]{
                Biquad.highpass(p.sr, 400, 0.707), Biquad.lowpass(p.sr, 2800, 0.707)});
        float[] out = new float[f.d.length];
        for (int i = 0; i < out.length; i++) out[i] = clamp((float) Math.tanh(f.d[i] * 2.2) * 0.85f);
        return new Pcm(out, p.ch, p.sr);
    }

    /** Schroeder 混响：并联梳状 + 串联全通。amount 0..1。 */
    public static Pcm reverb(Pcm p, double amount) {
        int tail = (int) (1.5 * p.sr);
        float[] out = new float[p.d.length + tail * p.ch];
        double wet = 0.15 + amount * 0.55;
        int[] combMs = {29, 31, 37, 41};
        for (int c = 0; c < p.ch; c++) {
            float[] combOut = new float[out.length / p.ch];
            for (int ms : combMs) {
                int dly = (int) (ms / 1000.0 * p.sr);
                float[] buf = new float[dly];
                int idx = 0; float lp = 0;
                for (int i = 0; i < combOut.length; i++) {
                    float in = i < p.frames() ? p.d[i * p.ch + c] : 0;
                    float y = buf[idx];
                    lp = lp * 0.25f + y * 0.75f;
                    buf[idx] = in + lp * (float) (0.68 + amount * 0.24);
                    combOut[i] += y * 0.25f;
                    idx = (idx + 1) % dly;
                }
            }
            for (int ms : new int[]{5, 2}) {
                int dly = (int) (ms / 1000.0 * p.sr);
                float[] buf = new float[dly];
                int idx = 0;
                for (int i = 0; i < combOut.length; i++) {
                    float in = combOut[i];
                    float y = -in + buf[idx];
                    buf[idx] = in + y * 0.5f;
                    combOut[i] = y;
                    idx = (idx + 1) % dly;
                }
            }
            for (int i = 0; i < combOut.length; i++) {
                float dry = i < p.frames() ? p.d[i * p.ch + c] : 0;
                out[i * p.ch + c] = clamp((float) (dry * (1 - wet * 0.5) + combOut[i] * wet));
            }
        }
        return new Pcm(out, p.ch, p.sr);
    }

    /** 中置声道法：mode 0=人声版(L+R) 1=伴奏版(L-R)。立体声才有效。 */
    public static Pcm centerExtract(Pcm p, int mode) {
        Pcm s = conform(p, p.sr, 2);
        float[] out = new float[s.d.length];
        for (int i = 0; i < s.frames(); i++) {
            float l = s.d[i * 2], r = s.d[i * 2 + 1];
            float v = mode == 0 ? (l + r) * 0.5f : (l - r) * 0.5f;
            out[i * 2] = clamp(v); out[i * 2 + 1] = clamp(v);
        }
        return new Pcm(out, 2, p.sr);
    }

    /** 简易编曲音符合成：freqs/times/durs 秒。 */
    public static Pcm synthNotes(double[] freqs, double[] starts, double[] durs, int sr) {
        double end = 0;
        for (int i = 0; i < freqs.length; i++) end = Math.max(end, starts[i] + durs[i]);
        int frames = Math.max(1, (int) ((end + 0.3) * sr));
        float[] out = new float[frames * 2];
        for (int n = 0; n < freqs.length; n++) {
            int a = (int) (starts[n] * sr), b = Math.min(frames, (int) ((starts[n] + durs[n]) * sr));
            for (int i = a; i < b; i++) {
                double t = (i - a) / (double) sr;
                double env = Math.min(1, t / 0.01) * Math.exp(-2.2 * t);
                double v = Math.sin(2 * Math.PI * freqs[n] * t) * 0.7
                        + Math.sin(4 * Math.PI * freqs[n] * t) * 0.2
                        + Math.sin(6 * Math.PI * freqs[n] * t) * 0.08;
                float s = clamp((float) (v * env * 0.8));
                out[i * 2] = clamp(out[i * 2] + s);
                out[i * 2 + 1] = clamp(out[i * 2 + 1] + s);
            }
        }
        return new Pcm(out, 2, sr);
    }

    public static double rms(Pcm p) {
        if (p.d.length == 0) return 0;
        double s = 0;
        for (float v : p.d) s += v * v;
        return Math.sqrt(s / p.d.length);
    }
    public static double peak(Pcm p) {
        double m = 0;
        for (float v : p.d) m = Math.max(m, Math.abs(v));
        return m;
    }
}
