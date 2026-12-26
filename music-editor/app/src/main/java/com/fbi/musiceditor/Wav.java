package com.fbi.musiceditor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** WAV 读写（纯 Java，可桌面单测）。写 16bit PCM，可带 LIST INFO 元数据。 */
public final class Wav {
    private Wav() {}

    public static byte[] encode(Dsp.Pcm p) { return encode(p, null, null, null, null); }

    public static byte[] encode(Dsp.Pcm p, String title, String artist, String album, String comment) {
        ByteArrayOutputStream info = new ByteArrayOutputStream();
        addInfo(info, "INAM", title);
        addInfo(info, "IART", artist);
        addInfo(info, "IPRD", album);
        addInfo(info, "ICMT", comment);
        byte[] infoBytes = info.toByteArray();
        int dataBytes = p.frames() * p.ch * 2;
        int listBytes = infoBytes.length > 0 ? 8 + 4 + infoBytes.length : 0;
        ByteArrayOutputStream o = new ByteArrayOutputStream(44 + listBytes + dataBytes);
        try {
            writeAscii(o, "RIFF"); writeInt(o, 36 + listBytes + dataBytes); writeAscii(o, "WAVE");
            writeAscii(o, "fmt "); writeInt(o, 16);
            writeShort(o, 1); writeShort(o, p.ch);
            writeInt(o, p.sr); writeInt(o, p.sr * p.ch * 2);
            writeShort(o, p.ch * 2); writeShort(o, 16);
            if (infoBytes.length > 0) {
                writeAscii(o, "LIST"); writeInt(o, 4 + infoBytes.length);
                writeAscii(o, "INFO"); o.write(infoBytes);
            }
            writeAscii(o, "data"); writeInt(o, dataBytes);
            byte[] buf = new byte[8192]; int bi = 0;
            for (float v : p.d) {
                int s = Math.round(Math.max(-1f, Math.min(1f, v)) * 32767f);
                buf[bi++] = (byte) (s & 0xff); buf[bi++] = (byte) ((s >> 8) & 0xff);
                if (bi == buf.length) { o.write(buf); bi = 0; }
            }
            if (bi > 0) o.write(buf, 0, bi);
        } catch (IOException e) { throw new RuntimeException(e); }
        return o.toByteArray();
    }

    private static void addInfo(ByteArrayOutputStream o, String id, String val) {
        if (val == null || val.trim().isEmpty()) return;
        try {
            byte[] b = (val.trim() + "\0").getBytes(StandardCharsets.UTF_8);
            writeAscii(o, id); writeInt(o, b.length); o.write(b);
            if (b.length % 2 == 1) o.write(0);
        } catch (IOException e) { throw new RuntimeException(e); }
    }

    public static void writeTo(Dsp.Pcm p, OutputStream out) throws IOException {
        out.write(encode(p));
    }

    /** 解析 WAV（PCM 8/16/24/32 与 float32），失败抛异常。 */
    public static Dsp.Pcm decode(byte[] b) {
        if (b.length < 44 || !"RIFF".equals(ascii(b, 0, 4)) || !"WAVE".equals(ascii(b, 8, 4)))
            throw new IllegalArgumentException("不是 WAV 文件");
        int ch = 2, sr = 44100, bits = 16, fmt = 1, dataOff = -1, dataLen = 0;
        int pos = 12;
        while (pos + 8 <= b.length) {
            String id = ascii(b, pos, 4);
            int size = leInt(b, pos + 4);
            if (size < 0) break;
            if ("fmt ".equals(id) && pos + 8 + 16 <= b.length) {
                fmt = leShort(b, pos + 8); ch = leShort(b, pos + 10);
                sr = leInt(b, pos + 12); bits = leShort(b, pos + 22);
            } else if ("data".equals(id)) {
                dataOff = pos + 8; dataLen = Math.min(size, b.length - dataOff);
                break;
            }
            pos += 8 + size + (size % 2);
        }
        if (dataOff < 0 || ch <= 0) throw new IllegalArgumentException("WAV 无音频数据");
        int bytesPer = Math.max(1, bits / 8);
        int frames = dataLen / (bytesPer * ch);
        float[] out = new float[frames * Math.min(2, ch)];
        for (int i = 0; i < frames; i++) {
            for (int c = 0; c < Math.min(2, ch); c++) {
                int off = dataOff + (i * ch + c) * bytesPer;
                float v;
                if (fmt == 3 && bits == 32) v = Float.intBitsToFloat(leInt(b, off));
                else if (bits == 8) v = ((b[off] & 0xff) - 128) / 128f;
                else if (bits == 16) v = leShortSigned(b, off) / 32768f;
                else if (bits == 24) {
                    int s = (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8) | (b[off + 2] << 16);
                    v = s / 8388608f;
                } else if (bits == 32) v = leInt(b, off) / 2147483648f;
                else v = 0;
                out[i * Math.min(2, ch) + c] = Math.max(-1f, Math.min(1f, v));
            }
        }
        return new Dsp.Pcm(out, Math.min(2, ch), sr);
    }

    static String ascii(byte[] b, int off, int len) {
        return new String(b, off, len, StandardCharsets.US_ASCII);
    }
    static int leInt(byte[] b, int off) {
        return (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8) | ((b[off + 2] & 0xff) << 16) | (b[off + 3] << 24);
    }
    static int leShort(byte[] b, int off) { return (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8); }
    static int leShortSigned(byte[] b, int off) { return (short) leShort(b, off); }
    static void writeAscii(OutputStream o, String s) throws IOException {
        o.write(s.getBytes(StandardCharsets.US_ASCII));
    }
    static void writeInt(OutputStream o, int v) throws IOException {
        o.write(v & 0xff); o.write((v >> 8) & 0xff); o.write((v >> 16) & 0xff); o.write((v >> 24) & 0xff);
    }
    static void writeShort(OutputStream o, int v) throws IOException {
        o.write(v & 0xff); o.write((v >> 8) & 0xff);
    }
}
