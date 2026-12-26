package com.fbi.musiceditor;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.net.Uri;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Android 媒体层：解码到 PCM、编码 M4A、视频轨操作、m3u8 下载。 */
public final class AudioIO {
    private AudioIO() {}

    public interface Progress { void on(int percent, String msg); }
    public static volatile boolean cancelled = false;

    static final int MAX_FRAMES = 16_000_000; // 约 6 分钟立体声，防 OOM，明示上限

    public static class Info {
        public String title, artist, album, mime;
        public long durationMs; public int sr, ch, bitrate;
        public int width, height; public boolean hasVideo, hasAudio;
    }

    public static Info probe(Context ctx, Uri uri) {
        Info in = new Info();
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(ctx, uri);
            in.title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            in.artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            in.album = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) in.durationMs = Long.parseLong(d);
            String br = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
            if (br != null) in.bitrate = Integer.parseInt(br);
            String w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            if (w != null) in.width = Integer.parseInt(w);
            if (h != null) in.height = Integer.parseInt(h);
        } catch (Exception ignored) {
        } finally { try { r.release(); } catch (Exception ignored) {} }
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(ctx, uri, null);
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                if (mime.startsWith("audio/")) {
                    in.hasAudio = true; in.mime = mime;
                    if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) in.sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) in.ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (in.durationMs == 0 && f.containsKey(MediaFormat.KEY_DURATION))
                        in.durationMs = f.getLong(MediaFormat.KEY_DURATION) / 1000;
                } else if (mime.startsWith("video/")) in.hasVideo = true;
            }
        } catch (Exception ignored) {
        } finally { ex.release(); }
        return in;
    }


    /** 本地 cache 文件版 probe（绕开 SAF provider，v1.2）。 */
    public static Info probeFile(File file) {
        Info in = new Info();
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(file.getAbsolutePath());
            in.title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            in.artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            in.album = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) in.durationMs = Long.parseLong(d);
            String br = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
            if (br != null) in.bitrate = Integer.parseInt(br);
            String w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            if (w != null) in.width = Integer.parseInt(w);
            if (h != null) in.height = Integer.parseInt(h);
        } catch (Exception ignored) {
        } finally { try { r.release(); } catch (Exception ignored) {} }
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(file.getAbsolutePath());
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                if (mime.startsWith("audio/")) {
                    in.hasAudio = true; in.mime = mime;
                    if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) in.sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) in.ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (in.durationMs == 0 && f.containsKey(MediaFormat.KEY_DURATION))
                        in.durationMs = f.getLong(MediaFormat.KEY_DURATION) / 1000;
                } else if (mime.startsWith("video/")) in.hasVideo = true;
            }
        } catch (Exception ignored) {
        } finally { ex.release(); }
        return in;
    }

    /** 解码任意系统支持音频（mp3/m4a/aac/wav/flac/ogg/opus 等）到 PCM。 */
    public static Dsp.Pcm decode(Context ctx, Uri uri, Progress prog) throws Exception {
        // WAV 先走纯 Java 解析（更快且支持 24bit/float）
        String name = "";
        try { name = String.valueOf(uri).toLowerCase(); } catch (Exception ignored) {}
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(ctx, uri, null);
        int track = -1; MediaFormat fmt = null;
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat f = ex.getTrackFormat(i);
            String mime = f.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) { track = i; fmt = f; break; }
        }
        if (track < 0) { ex.release(); throw new IOException("文件里没有音频轨"); }
        String mime = fmt.getString(MediaFormat.KEY_MIME);
        if ("audio/raw".equals(mime) || mime.contains("wav") || name.endsWith(".wav")) {
            ex.release();
            byte[] all = readAll(ctx, uri, 200 * 1024 * 1024);
            return Wav.decode(all);
        }
        ex.selectTrack(track);
        int sr = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
        int chIn = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
        long durUs = fmt.containsKey(MediaFormat.KEY_DURATION) ? fmt.getLong(MediaFormat.KEY_DURATION) : 0;
        MediaCodec codec = MediaCodec.createDecoderByType(mime);
        codec.configure(fmt, null, null, 0);
        codec.start();
        FloatBuf buf = new FloatBuf();
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        boolean inputDone = false, outputDone = false;
        int outCh = Math.min(2, Math.max(1, chIn)), outSr = sr;
        final int[] srcCh = {Math.max(1, chIn)};
        long lastProgressMs = System.currentTimeMillis();
        try {
            while (!outputDone) {
                if (cancelled) throw new IOException("已取消");
                if (System.currentTimeMillis() - lastProgressMs > 20000)
                    throw new IOException("解码超时（20秒无进展），文件可能损坏");
                if (!inputDone) {
                    int inIdx = codec.dequeueInputBuffer(10000);
                    if (inIdx >= 0) {
                        ByteBuffer ib = codec.getInputBuffer(inIdx);
                        int size = ex.readSampleData(ib, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int outIdx = codec.dequeueOutputBuffer(bi, 10000);
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) outSr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        srcCh[0] = Math.max(1, of.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
                        outCh = Math.min(2, srcCh[0]);
                    }
                } else if (outIdx >= 0) {
                    ByteBuffer ob = codec.getOutputBuffer(outIdx);
                    if (bi.size > 0 && ob != null) {
                        ob.position(bi.offset); ob.limit(bi.offset + bi.size);
                        int enc = android.media.AudioFormat.ENCODING_PCM_16BIT;
                        try {
                            MediaFormat of = codec.getOutputFormat();
                            if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) enc = of.getInteger(MediaFormat.KEY_PCM_ENCODING);
                        } catch (Exception ignored) {}
                        if (enc == android.media.AudioFormat.ENCODING_PCM_FLOAT) {
                            int framesN = bi.size / 4 / srcCh[0];
                            for (int i = 0; i < framesN; i++)
                                for (int c = 0; c < srcCh[0]; c++) {
                                    float v = ob.getFloat();
                                    if (c < outCh) buf.add(v);
                                }
                        } else {
                            int framesN = bi.size / 2 / srcCh[0];
                            for (int i = 0; i < framesN; i++)
                                for (int c = 0; c < srcCh[0]; c++) {
                                    float v = ob.getShort() / 32768f;
                                    if (c < outCh) buf.add(v);
                                }
                        }
                        lastProgressMs = System.currentTimeMillis();
                        if (buf.size() / Math.max(1, outCh) > MAX_FRAMES)
                            throw new IOException("文件太长：本工具一次最多处理约6分钟音频（防内存溢出），请先剪切再处理");
                        if (prog != null && durUs > 0)
                            prog.on((int) Math.min(90, bi.presentationTimeUs * 90 / durUs), "解码中…");
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                    if ((bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
                }
            }
        } finally {
            try { codec.stop(); } catch (Exception ignored) {}
            codec.release(); ex.release();
        }
        float[] data = buf.toArray();
        // 若源声道>2，数据按 outCh 截断会错位；极少见，按单声道近似处理已在上方限幅
        return new Dsp.Pcm(data, outCh, outSr);
    }

    /** 波形解码取消检查（与处理任务的 cancelled 分开，互不干扰）。 */
    public interface CancelFlag { boolean cancelled(); }

    /**
     * 流式解码只算波形峰值（不保留 PCM，防 OOM）。buckets 个峰值 0..1。
     * 超长文件由调用方先按时长拦截；这里另有帧数上限兜底。失败抛异常，界面降级纯进度条。
     */
    public static float[] waveformPeaks(Context ctx, Uri uri, int buckets, CancelFlag cancel)
            throws Exception {
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(ctx, uri, null);
        return waveformInternal(ctx, uri, null, ex, buckets, cancel, null);
    }

    /** 本地 cache 文件版波形（v1.2：与播放器同用本地文件，互不抢 SAF Uri）。 */
    public static float[] waveformPeaksFile(File file, int buckets, CancelFlag cancel, Progress prog)
            throws Exception {
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(file.getAbsolutePath());
        return waveformInternal(null, null, file, ex, buckets, cancel, prog);
    }

    private static float[] waveformInternal(Context ctx, Uri uri, File file, MediaExtractor ex,
            int buckets, CancelFlag cancel, Progress prog) throws Exception {
        int track = -1; MediaFormat fmt = null;
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat f = ex.getTrackFormat(i);
            String mime = f.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) { track = i; fmt = f; break; }
        }
        if (track < 0) { ex.release(); throw new IOException("文件里没有音频轨"); }
        String mime = fmt.getString(MediaFormat.KEY_MIME);
        String name = file != null ? file.getName().toLowerCase() : String.valueOf(uri).toLowerCase();
        if ("audio/raw".equals(mime) || mime.contains("wav") || name.endsWith(".wav")) {
            ex.release();
            if (cancel != null && cancel.cancelled()) throw new IOException("已取消");
            byte[] all = file != null ? readAllFile(file, 200 * 1024 * 1024)
                    : readAll(ctx, uri, 200 * 1024 * 1024);
            return RangeSel.peaks(Wav.decode(all), buckets);
        }
        ex.selectTrack(track);
        int sr = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
        int chIn = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
        long durUs = fmt.containsKey(MediaFormat.KEY_DURATION) ? fmt.getLong(MediaFormat.KEY_DURATION) : 0;
        long totalFrames = durUs > 0 ? durUs * sr / 1_000_000L : 0;
        MediaCodec codec = MediaCodec.createDecoderByType(mime);
        codec.configure(fmt, null, null, 0);
        codec.start();
        float[] peaks = new float[Math.max(1, buckets)];
        // 时长未知时先按每 8192 帧一个粗峰值收集，最后重采样
        java.util.ArrayList<Float> coarse = totalFrames > 0 ? null : new java.util.ArrayList<>();
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        boolean inputDone = false, outputDone = false;
        long framePos = 0;
        int srcCh = Math.max(1, chIn);
        float coarseMax = 0; int coarseCount = 0;
        long lastProgressMs = System.currentTimeMillis();
        int lastProgPct = -1;
        try {
            while (!outputDone) {
                if (cancel != null && cancel.cancelled()) throw new IOException("已取消");
                if (System.currentTimeMillis() - lastProgressMs > 10000)
                    throw new IOException("波形解码超时（10秒无进展），已停止生成");
                if (!inputDone) {
                    int inIdx = codec.dequeueInputBuffer(10000);
                    if (inIdx >= 0) {
                        ByteBuffer ib = codec.getInputBuffer(inIdx);
                        int size = ex.readSampleData(ib, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int outIdx = codec.dequeueOutputBuffer(bi, 10000);
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                        srcCh = Math.max(1, of.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                        sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                } else if (outIdx >= 0) {
                    ByteBuffer ob = codec.getOutputBuffer(outIdx);
                    if (bi.size > 0 && ob != null) {
                        ob.position(bi.offset); ob.limit(bi.offset + bi.size);
                        int enc = android.media.AudioFormat.ENCODING_PCM_16BIT;
                        try {
                            MediaFormat of = codec.getOutputFormat();
                            if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) enc = of.getInteger(MediaFormat.KEY_PCM_ENCODING);
                        } catch (Exception ignored) {}
                        boolean isFloat = enc == android.media.AudioFormat.ENCODING_PCM_FLOAT;
                        int bytesPerFrame = (isFloat ? 4 : 2) * srcCh;
                        int framesN = bytesPerFrame > 0 ? bi.size / bytesPerFrame : 0;
                        for (int i = 0; i < framesN; i++) {
                            float m = 0;
                            for (int c = 0; c < srcCh; c++) {
                                float v = isFloat ? ob.getFloat() : ob.getShort() / 32768f;
                                float a = Math.abs(v);
                                if (a > m) m = a;
                            }
                            if (coarse != null) {
                                if (m > coarseMax) coarseMax = m;
                                if (++coarseCount >= 8192) {
                                    coarse.add(Math.min(1f, coarseMax));
                                    coarseMax = 0; coarseCount = 0;
                                }
                            } else {
                                int b = (int) ((framePos + i) * peaks.length / Math.max(1, totalFrames));
                                if (b >= peaks.length) b = peaks.length - 1;
                                if (m > peaks[b]) peaks[b] = Math.min(1f, m);
                            }
                        }
                        framePos += framesN;
                        if (framesN > 0) lastProgressMs = System.currentTimeMillis();
                        if (prog != null && totalFrames > 0) {
                            int pct = (int) Math.min(99, framePos * 100 / totalFrames);
                            if (pct != lastProgPct) { lastProgPct = pct; prog.on(pct, "波形生成中 " + pct + "%"); }
                        }
                        if (framePos > MAX_FRAMES * 2L)
                            throw new IOException("文件太长，波形已跳过");
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                    if ((bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
                }
            }
        } finally {
            try { codec.stop(); } catch (Exception ignored) {}
            codec.release(); ex.release();
        }
        if (coarse != null) {
            if (coarseCount > 0) coarse.add(Math.min(1f, coarseMax));
            float[] src = new float[coarse.size()];
            for (int i = 0; i < src.length; i++) src[i] = coarse.get(i);
            return RangeSel.resamplePeaks(src, buckets);
        }
        return peaks;
    }

    static final class FloatBuf {
        float[] a = new float[1 << 20]; int n = 0;
        void add(float v) {
            if (n == a.length) { float[] b = new float[a.length * 2]; System.arraycopy(a, 0, b, 0, n); a = b; }
            a[n++] = v;
        }
        int size() { return n; }
        float[] toArray() { float[] b = new float[n]; System.arraycopy(a, 0, b, 0, n); return b; }
    }

    public static byte[] readAll(Context ctx, Uri uri, int maxBytes) throws IOException {
        try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
            if (is == null) throw new IOException("打不开文件");
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[65536]; int r;
            while ((r = is.read(buf)) > 0) {
                o.write(buf, 0, r);
                if (o.size() > maxBytes) throw new IOException("文件太大");
            }
            return o.toByteArray();
        }
    }

    public static byte[] readAllFile(File file, int maxBytes) throws IOException {
        try (InputStream is = new FileInputStream(file)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[65536]; int r;
            while ((r = is.read(buf)) > 0) {
                o.write(buf, 0, r);
                if (o.size() > maxBytes) throw new IOException("文件太大");
            }
            return o.toByteArray();
        }
    }

    /** PCM 编码为 M4A(AAC) 到文件。 */
    public static void encodeM4a(Dsp.Pcm p, File out, Progress prog) throws Exception {
        MediaFormat fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, p.sr, p.ch);
        fmt.setInteger(MediaFormat.KEY_BIT_RATE, 192000);
        fmt.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536);
        MediaCodec codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        codec.start();
        MediaMuxer muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        int trackIdx = -1; boolean muxStarted = false;
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        int framePos = 0; boolean inputDone = false, outputDone = false;
        try {
            while (!outputDone) {
                if (cancelled) throw new IOException("已取消");
                if (!inputDone) {
                    int inIdx = codec.dequeueInputBuffer(10000);
                    if (inIdx >= 0) {
                        ByteBuffer ib = codec.getInputBuffer(inIdx);
                        ib.clear();
                        int chunkFrames = Math.min(4096, p.frames() - framePos);
                        if (chunkFrames <= 0) {
                            codec.queueInputBuffer(inIdx, 0, 0,
                                    (long) framePos * 1000000 / p.sr, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            for (int i = 0; i < chunkFrames * p.ch; i++) {
                                float v = Math.max(-1f, Math.min(1f, p.d[framePos * p.ch + i]));
                                ib.putShort((short) Math.round(v * 32767f));
                            }
                            long pts = (long) framePos * 1000000 / p.sr;
                            codec.queueInputBuffer(inIdx, 0, chunkFrames * p.ch * 2, pts, 0);
                            framePos += chunkFrames;
                            if (prog != null && p.frames() > 0)
                                prog.on(90 + framePos * 10 / p.frames(), "编码 M4A…");
                        }
                    }
                }
                int outIdx = codec.dequeueOutputBuffer(bi, 10000);
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    trackIdx = muxer.addTrack(codec.getOutputFormat());
                    muxer.start(); muxStarted = true;
                } else if (outIdx >= 0) {
                    ByteBuffer ob = codec.getOutputBuffer(outIdx);
                    if (bi.size > 0 && muxStarted && (bi.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        ob.position(bi.offset); ob.limit(bi.offset + bi.size);
                        muxer.writeSampleData(trackIdx, ob, bi);
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                    if ((bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
                }
            }
        } finally {
            try { codec.stop(); } catch (Exception ignored) {}
            codec.release();
            if (muxStarted) { try { muxer.stop(); } catch (Exception ignored) {} }
            muxer.release();
        }
    }

    // ---------- 视频轨操作（样本拷贝，不重编码） ----------

    static int findTrack(MediaExtractor ex, String prefix) {
        for (int i = 0; i < ex.getTrackCount(); i++) {
            String mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(prefix)) return i;
        }
        return -1;
    }

    /** 拷贝一路轨样本到 muxer，可选时间范围与时间缩放。返回写入样本数。 */
    static int copyTrack(MediaExtractor ex, int track, MediaMuxer muxer, int muxTrack,
                         long startUs, long endUs, double timeScale, Progress prog) {
        ex.selectTrack(track);
        if (startUs > 0) ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
        long firstPts = -1; int count = 0;
        ByteBuffer buf = ByteBuffer.allocate(2 * 1024 * 1024);
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        while (true) {
            if (cancelled) break;
            int size = ex.readSampleData(buf, 0);
            if (size < 0) break;
            long pts = ex.getSampleTime();
            if (endUs > 0 && pts > endUs) break;
            if (pts >= startUs || count == 0 && pts < startUs && (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                if (firstPts < 0) firstPts = Math.min(pts, startUs);
                bi.offset = 0; bi.size = size;
                bi.presentationTimeUs = Math.max(0, (long) ((pts - firstPts) * timeScale));
                bi.flags = (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                        ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                muxer.writeSampleData(muxTrack, buf, bi);
                count++;
                if (prog != null && endUs > startUs)
                    prog.on((int) Math.min(95, (pts - startUs) * 95 / (endUs - startUs)), "处理中…");
            }
            ex.advance();
        }
        ex.unselectTrack(track);
        return count;
    }

    /** 视频提取音频：AAC 轨直接拷贝成 m4a；非 AAC 则解码重编码。 */
    public static File extractAudio(Context ctx, Uri video, File outDir, Progress prog) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(ctx, video, null);
        int at = findTrack(ex, "audio/");
        if (at < 0) { ex.release(); throw new IOException("视频里没有音频轨"); }
        String mime = ex.getTrackFormat(at).getString(MediaFormat.KEY_MIME);
        File out = new File(outDir, "extract_" + System.currentTimeMillis() + ".m4a");
        if (MediaFormat.MIMETYPE_AUDIO_AAC.equals(mime)) {
            MediaMuxer muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int mt = muxer.addTrack(ex.getTrackFormat(at));
            muxer.start();
            int n = copyTrack(ex, at, muxer, mt, 0, -1, 1.0, prog);
            muxer.stop(); muxer.release(); ex.release();
            if (n == 0) throw new IOException("没提取到音频样本");
            return out;
        }
        ex.release();
        Dsp.Pcm pcm = decode(ctx, video, prog);
        encodeM4a(pcm, out, prog);
        return out;
    }

    /** 音/视频合成：视频轨来自 video，音频轨来自 audio（AAC 拷贝，非 AAC 先转）。 */
    public static File muxAv(Context ctx, Uri video, Uri audio, File outDir, Progress prog) throws Exception {
        File audioFile = null; Uri audioUri = audio;
        MediaExtractor aex = new MediaExtractor();
        aex.setDataSource(ctx, audio, null);
        int at = findTrack(aex, "audio/");
        String amime = at >= 0 ? aex.getTrackFormat(at).getString(MediaFormat.KEY_MIME) : null;
        aex.release();
        if (!MediaFormat.MIMETYPE_AUDIO_AAC.equals(amime)) {
            Dsp.Pcm pcm = decode(ctx, audio, prog);
            audioFile = new File(outDir, "tmp_audio_" + System.currentTimeMillis() + ".m4a");
            encodeM4a(pcm, audioFile, prog);
            audioUri = Uri.fromFile(audioFile);
        }
        MediaExtractor vex = new MediaExtractor(); vex.setDataSource(ctx, video, null);
        int vt = findTrack(vex, "video/");
        if (vt < 0) { vex.release(); throw new IOException("第一个文件里没有视频轨"); }
        MediaExtractor aex2 = new MediaExtractor(); aex2.setDataSource(ctx, audioUri, null);
        int at2 = findTrack(aex2, "audio/");
        File out = new File(outDir, "mux_" + System.currentTimeMillis() + ".mp4");
        MediaMuxer muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        int mvt = muxer.addTrack(vex.getTrackFormat(vt));
        int mat = muxer.addTrack(aex2.getTrackFormat(at2));
        muxer.start();
        copyTrack(vex, vt, muxer, mvt, 0, -1, 1.0, prog);
        copyTrack(aex2, at2, muxer, mat, 0, -1, 1.0, prog);
        muxer.stop(); muxer.release(); vex.release(); aex2.release();
        return out;
    }

    /** 视频剪切（关键帧对齐）/ 加减速（时间戳缩放，可选保留原声）。 */
    public static File trimOrSpeedVideo(Context ctx, Uri video, File outDir,
                                        double startSec, double endSec, double speed,
                                        boolean keepAudio, Progress prog) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(ctx, video, null);
        int vt = findTrack(ex, "video/");
        int at = findTrack(ex, "audio/");
        if (vt < 0) { ex.release(); throw new IOException("文件里没有视频轨"); }
        File out = new File(outDir, "video_" + System.currentTimeMillis() + ".mp4");
        MediaMuxer muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        int mvt = muxer.addTrack(ex.getTrackFormat(vt));
        int mat = (keepAudio && at >= 0) ? muxer.addTrack(ex.getTrackFormat(at)) : -1;
        muxer.start();
        long sUs = (long) (startSec * 1e6), eUs = endSec > 0 ? (long) (endSec * 1e6) : -1;
        double scale = 1.0 / Math.max(0.1, speed);
        int n = copyTrack(ex, vt, muxer, mvt, sUs, eUs, scale, prog);
        if (mat >= 0) copyTrack(ex, at, muxer, mat, sUs, eUs, scale, prog);
        muxer.stop(); muxer.release(); ex.release();
        if (n == 0) throw new IOException("该时间段没有视频样本，请检查起止时间");
        return out;
    }

    /** 视频拼接：要求各段编码参数一致（同分辨率/编码），样本拷贝拼接。 */
    public static File concatVideos(Context ctx, List<Uri> videos, File outDir, Progress prog) throws Exception {
        if (videos.size() < 2) throw new IOException("至少选 2 个视频");
        MediaExtractor first = new MediaExtractor();
        first.setDataSource(ctx, videos.get(0), null);
        int vt0 = findTrack(first, "video/"), at0 = findTrack(first, "audio/");
        if (vt0 < 0) { first.release(); throw new IOException("第一个文件没有视频轨"); }
        MediaFormat vf = first.getTrackFormat(vt0);
        MediaFormat af = at0 >= 0 ? first.getTrackFormat(at0) : null;
        first.release();
        File out = new File(outDir, "concat_" + System.currentTimeMillis() + ".mp4");
        MediaMuxer muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        int mvt = muxer.addTrack(vf);
        int mat = af != null ? muxer.addTrack(af) : -1;
        muxer.start();
        long offsetUs = 0;
        for (int idx = 0; idx < videos.size(); idx++) {
            MediaExtractor ex = new MediaExtractor();
            ex.setDataSource(ctx, videos.get(idx), null);
            int vt = findTrack(ex, "video/"), at = findTrack(ex, "audio/");
            if (vt < 0) { ex.release(); throw new IOException("第" + (idx + 1) + "个文件没有视频轨"); }
            MediaFormat f = ex.getTrackFormat(vt);
            if (!String.valueOf(f.getString(MediaFormat.KEY_MIME)).equals(vf.getString(MediaFormat.KEY_MIME))
                    || f.getInteger(MediaFormat.KEY_WIDTH) != vf.getInteger(MediaFormat.KEY_WIDTH)
                    || f.getInteger(MediaFormat.KEY_HEIGHT) != vf.getInteger(MediaFormat.KEY_HEIGHT)) {
                ex.release(); muxer.release();
                throw new IOException("第" + (idx + 1) + "个视频编码/分辨率与第一个不一致，样本拼接要求参数一致");
            }
            long dur = f.containsKey(MediaFormat.KEY_DURATION) ? f.getLong(MediaFormat.KEY_DURATION) : 0;
            copyTrackOffset(ex, vt, muxer, mvt, offsetUs);
            if (mat >= 0 && at >= 0) copyTrackOffset(ex, at, muxer, mat, offsetUs);
            offsetUs += dur;
            ex.release();
            if (prog != null) prog.on((idx + 1) * 95 / videos.size(), "拼接中…");
        }
        muxer.stop(); muxer.release();
        return out;
    }

    static void copyTrackOffset(MediaExtractor ex, int track, MediaMuxer muxer, int muxTrack, long offsetUs) {
        ex.selectTrack(track);
        ByteBuffer buf = ByteBuffer.allocate(2 * 1024 * 1024);
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        long first = -1;
        while (true) {
            int size = ex.readSampleData(buf, 0);
            if (size < 0) break;
            long pts = ex.getSampleTime();
            if (first < 0) first = pts;
            bi.offset = 0; bi.size = size;
            bi.presentationTimeUs = offsetUs + Math.max(0, pts - first);
            bi.flags = (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                    ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
            muxer.writeSampleData(muxTrack, buf, bi);
            ex.advance();
        }
        ex.unselectTrack(track);
    }

    // ---------- 帧编码（视频倒放 / 视频相册） ----------

    /** 把位图序列编码成 H.264 mp4（无声）。frames 每张显示 1/fps 秒。 */
    public static File encodeFrames(List<Bitmap> frames, int fps, File outDir, Progress prog) throws Exception {
        if (frames.isEmpty()) throw new IOException("没有画面帧");
        int w = frames.get(0).getWidth() & ~1, h = frames.get(0).getHeight() & ~1;
        MediaFormat fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
        fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        fmt.setInteger(MediaFormat.KEY_BIT_RATE, Math.max(400000, w * h * 3));
        fmt.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        MediaCodec codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        codec.start();
        File out = new File(outDir, "frames_" + System.currentTimeMillis() + ".mp4");
        MediaMuxer muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        int trackIdx = -1; boolean muxStarted = false;
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        int sent = 0; boolean inputDone = false, outputDone = false;
        int[] argb = new int[w * h];
        try {
            while (!outputDone) {
                if (cancelled) throw new IOException("已取消");
                if (!inputDone) {
                    int inIdx = codec.dequeueInputBuffer(10000);
                    if (inIdx >= 0) {
                        if (sent >= frames.size()) {
                            codec.queueInputBuffer(inIdx, 0, 0,
                                    (long) sent * 1000000 / fps, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            android.media.Image img = codec.getInputImage(inIdx);
                            Bitmap bmp = frames.get(sent);
                            if (bmp.getWidth() != w || bmp.getHeight() != h)
                                bmp = Bitmap.createScaledBitmap(bmp, w, h, true);
                            bmp.getPixels(argb, 0, w, 0, 0, w, h);
                            fillYuv(img, argb, w, h);
                            codec.queueInputBuffer(inIdx, 0, w * h * 3 / 2,
                                    (long) sent * 1000000 / fps, 0);
                            sent++;
                            if (prog != null) prog.on(sent * 90 / frames.size(), "编码画面…");
                        }
                    }
                }
                int outIdx = codec.dequeueOutputBuffer(bi, 10000);
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    trackIdx = muxer.addTrack(codec.getOutputFormat());
                    muxer.start(); muxStarted = true;
                } else if (outIdx >= 0) {
                    ByteBuffer ob = codec.getOutputBuffer(outIdx);
                    if (bi.size > 0 && muxStarted && (bi.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        ob.position(bi.offset); ob.limit(bi.offset + bi.size);
                        muxer.writeSampleData(trackIdx, ob, bi);
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                    if ((bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
                }
            }
        } finally {
            try { codec.stop(); } catch (Exception ignored) {}
            codec.release();
            if (muxStarted) { try { muxer.stop(); } catch (Exception ignored) {} }
            muxer.release();
        }
        return out;
    }

    static void fillYuv(android.media.Image img, int[] argb, int w, int h) {
        android.media.Image.Plane[] planes = img.getPlanes();
        ByteBuffer yBuf = planes[0].getBuffer();
        int yRow = planes[0].getRowStride();
        for (int row = 0; row < h; row++) {
            yBuf.position(row * yRow);
            for (int col = 0; col < w; col++) {
                int px = argb[row * w + col];
                int r = (px >> 16) & 0xff, g = (px >> 8) & 0xff, b = px & 0xff;
                int y = ((66 * r + 129 * g + 25 * b + 128) >> 8) + 16;
                yBuf.put((byte) Math.max(0, Math.min(255, y)));
            }
        }
        for (int p = 1; p < 3; p++) {
            ByteBuffer buf = planes[p].getBuffer();
            int rowStride = planes[p].getRowStride();
            int pixStride = planes[p].getPixelStride();
            for (int row = 0; row < h / 2; row++) {
                for (int col = 0; col < w / 2; col++) {
                    int px = argb[(row * 2) * w + col * 2];
                    int r = (px >> 16) & 0xff, g = (px >> 8) & 0xff, b = px & 0xff;
                    int v = p == 1
                            ? ((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128
                            : ((112 * r - 94 * g - 18 * b + 128) >> 8) + 128;
                    buf.put(row * rowStride + col * pixStride, (byte) Math.max(0, Math.min(255, v)));
                }
            }
        }
    }

    /** 视频倒放：限 30 秒，抽帧倒序重编码（无声，明示）。 */
    public static File reverseVideo(Context ctx, Uri video, File outDir, Progress prog) throws Exception {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        r.setDataSource(ctx, video);
        String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
        long durMs = d != null ? Long.parseLong(d) : 0;
        if (durMs <= 0) { r.release(); throw new IOException("读不到视频时长"); }
        if (durMs > 30000) { r.release(); throw new IOException("视频倒放限 30 秒内（逐帧重编码防内存溢出），请先用视频剪切截短"); }
        int fps = durMs > 15000 ? 5 : 10;
        int count = Math.max(2, (int) (durMs / 1000.0 * fps));
        List<Bitmap> frames = new ArrayList<>();
        int targetW = 540;
        for (int i = count - 1; i >= 0; i--) {
            if (cancelled) { r.release(); throw new IOException("已取消"); }
            long tUs = (long) (i * 1000000.0 / fps);
            Bitmap bmp = r.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST);
            if (bmp == null) continue;
            if (bmp.getWidth() > targetW) {
                int nh = Math.max(2, bmp.getHeight() * targetW / bmp.getWidth()) & ~1;
                bmp = Bitmap.createScaledBitmap(bmp, targetW, nh, true);
            }
            frames.add(bmp);
            if (prog != null) prog.on(frames.size() * 50 / count, "抽帧中…");
        }
        r.release();
        if (frames.size() < 2) throw new IOException("抽不到画面帧");
        // 统一尺寸
        int w = frames.get(0).getWidth() & ~1, h = frames.get(0).getHeight() & ~1;
        for (int i = 0; i < frames.size(); i++)
            if (frames.get(i).getWidth() != w || frames.get(i).getHeight() != h)
                frames.set(i, Bitmap.createScaledBitmap(frames.get(i), w, h, true));
        return encodeFrames(frames, fps, outDir, prog);
    }

    /** 视频相册：多图合成 mp4，每张显示 secPer 秒，1280x720 黑边填充。 */
    public static File albumVideo(Context ctx, List<Uri> images, double secPer, File outDir, Progress prog) throws Exception {
        if (images.isEmpty()) throw new IOException("先选图片");
        int W = 1280, H = 720, fps = 10;
        int perFrames = Math.max(1, (int) Math.round(secPer * fps));
        List<Bitmap> frames = new ArrayList<>();
        int imgCount = 0;
        for (Uri uri : images) {
            if (++imgCount > 24) break; // 防内存溢出，最多24张
            Bitmap src;
            try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
                src = BitmapFactory.decodeStream(is);
            }
            if (src == null) continue;
            Bitmap canvas = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(canvas);
            cv.drawColor(Color.BLACK);
            float scale = Math.min((float) W / src.getWidth(), (float) H / src.getHeight());
            int dw = (int) (src.getWidth() * scale), dh = (int) (src.getHeight() * scale);
            Rect dst = new Rect((W - dw) / 2, (H - dh) / 2, (W + dw) / 2, (H + dh) / 2);
            cv.drawBitmap(src, null, dst, new Paint(Paint.FILTER_BITMAP_FLAG));
            for (int i = 0; i < perFrames; i++) frames.add(canvas);
            if (frames.size() > 600) break; // 上限 60 秒
        }
        if (frames.isEmpty()) throw new IOException("图片读不出来");
        return encodeFrames(frames, fps, outDir, prog);
    }

    /** 视频裁剪：抽帧按比例居中裁剪重编码，限 30 秒、无声。ratioW:ratioH。 */
    public static File cropVideo(Context ctx, Uri video, int ratioW, int ratioH,
                                 File outDir, Progress prog) throws Exception {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        r.setDataSource(ctx, video);
        String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
        long durMs = d != null ? Long.parseLong(d) : 0;
        if (durMs <= 0) { r.release(); throw new IOException("读不到视频时长"); }
        if (durMs > 30000) { r.release(); throw new IOException("视频裁剪限 30 秒内（逐帧重编码防内存溢出），请先用视频剪切截短"); }
        int fps = durMs > 15000 ? 5 : 10;
        int count = Math.max(2, (int) (durMs / 1000.0 * fps));
        List<Bitmap> frames = new ArrayList<>();
        int outW = -1, outH = -1;
        for (int i = 0; i < count; i++) {
            if (cancelled) { r.release(); throw new IOException("已取消"); }
            Bitmap bmp = r.getFrameAtTime((long) (i * 1000000.0 / fps),
                    MediaMetadataRetriever.OPTION_CLOSEST);
            if (bmp == null) continue;
            int sw = bmp.getWidth(), sh = bmp.getHeight();
            int cw, ch;
            if ((double) sw / sh > (double) ratioW / ratioH) { ch = sh; cw = sh * ratioW / ratioH; }
            else { cw = sw; ch = sw * ratioH / ratioW; }
            cw &= ~1; ch &= ~1;
            Bitmap cropped = Bitmap.createBitmap(bmp, (sw - cw) / 2, (sh - ch) / 2, cw, ch);
            if (outW < 0) {
                outW = Math.min(cw, 540) & ~1;
                outH = Math.max(2, outW * ratioH / ratioW) & ~1;
            }
            if (cropped.getWidth() != outW || cropped.getHeight() != outH)
                cropped = Bitmap.createScaledBitmap(cropped, outW, outH, true);
            frames.add(cropped);
            if (prog != null) prog.on(frames.size() * 50 / count, "抽帧裁剪中…");
        }
        r.release();
        if (frames.size() < 2) throw new IOException("抽不到画面帧");
        return encodeFrames(frames, fps, outDir, prog);
    }

    // ---------- m3u8 下载 ----------

    public static File downloadM3u8(String urlStr, File outDir, Progress prog) throws Exception {
        String playlist = fetchText(urlStr);
        if (playlist.contains("#EXT-X-STREAM-INF")) {
            // 主播放列表：选码率最高的一路
            String best = null; long bestBw = -1;
            String[] lines = playlist.split("\n");
            for (int i = 0; i < lines.length; i++) {
                String ln = lines[i].trim();
                if (ln.startsWith("#EXT-X-STREAM-INF")) {
                    long bw = 0;
                    int p = ln.indexOf("BANDWIDTH=");
                    if (p >= 0) {
                        String rest = ln.substring(p + 10).split("[,\\s]")[0];
                        try { bw = Long.parseLong(rest); } catch (Exception ignored) {}
                    }
                    for (int j = i + 1; j < lines.length; j++) {
                        String u = lines[j].trim();
                        if (!u.isEmpty() && !u.startsWith("#")) {
                            if (bw > bestBw) { bestBw = bw; best = resolve(urlStr, u); }
                            break;
                        }
                    }
                }
            }
            if (best == null) throw new IOException("播放列表里没有可用线路");
            urlStr = best;
            playlist = fetchText(urlStr);
        }
        if (playlist.contains("#EXT-X-KEY") && !playlist.contains("METHOD=NONE"))
            throw new IOException("该 m3u8 是加密流（带 KEY），本工具不支持解密下载");
        List<String> segs = new ArrayList<>();
        for (String ln : playlist.split("\n")) {
            String u = ln.trim();
            if (!u.isEmpty() && !u.startsWith("#")) segs.add(resolve(urlStr, u));
        }
        if (segs.isEmpty()) throw new IOException("播放列表里没有分片");
        if (segs.size() > 2000) throw new IOException("分片太多（" + segs.size() + "），为防占满空间已停止");
        File out = new File(outDir, "m3u8_" + System.currentTimeMillis() + ".ts");
        try (FileOutputStream fos = new FileOutputStream(out)) {
            for (int i = 0; i < segs.size(); i++) {
                if (cancelled) throw new IOException("已取消");
                HttpURLConnection c = (HttpURLConnection) new URL(segs.get(i)).openConnection();
                c.setConnectTimeout(15000); c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0");
                try (InputStream is = c.getInputStream()) {
                    byte[] buf = new byte[65536]; int r;
                    while ((r = is.read(buf)) > 0) fos.write(buf, 0, r);
                } finally { c.disconnect(); }
                if (prog != null) prog.on((i + 1) * 100 / segs.size(),
                        "下载分片 " + (i + 1) + "/" + segs.size());
            }
        }
        return out;
    }

    static String fetchText(String urlStr) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0");
        try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
            StringBuilder sb = new StringBuilder(); String ln;
            while ((ln = br.readLine()) != null) sb.append(ln).append('\n');
            return sb.toString();
        } finally { c.disconnect(); }
    }

    static String resolve(String base, String rel) {
        try { return new URL(new URL(base), rel).toString(); }
        catch (Exception e) { return rel; }
    }

    public static void copyTo(Context ctx, File src, Uri dst) throws IOException {
        try (InputStream is = new FileInputStream(src);
             OutputStream os = ctx.getContentResolver().openOutputStream(dst)) {
            if (os == null) throw new IOException("打不开导出位置");
            byte[] buf = new byte[65536]; int r;
            while ((r = is.read(buf)) > 0) os.write(buf, 0, r);
        }
    }
}
