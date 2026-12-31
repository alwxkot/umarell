package org.locallecture.recorder;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

final class Wave {
    static final int RATE = 16000;
    static final int HEADER = 44;
    static final long MAX_DATA = 0xffffff00L;

    static void header(RandomAccessFile out, long dataLength) throws Exception {
        if (dataLength < 0 || dataLength > MAX_DATA) throw new IllegalStateException("Достигнут предел размера WAV");
        long position = out.getFilePointer();
        out.seek(0);
        out.write("RIFF".getBytes(StandardCharsets.US_ASCII));
        put32(out, dataLength + 36);
        out.write("WAVEfmt ".getBytes(StandardCharsets.US_ASCII));
        put32(out, 16);
        put16(out, 1);
        put16(out, 1);
        put32(out, RATE);
        put32(out, RATE * 2);
        put16(out, 2);
        put16(out, 16);
        out.write("data".getBytes(StandardCharsets.US_ASCII));
        put32(out, dataLength);
        out.seek(Math.max(position, HEADER));
    }
    static void repair(File file) throws Exception {
        try (RandomAccessFile f = new RandomAccessFile(file, "rw")) {
            if (f.length() < HEADER) throw new IllegalStateException("Пустая запись");
            long length = (f.length() - HEADER) & ~1L;
            header(f, length);
            f.getFD().sync();
        }
    }
    private static void put16(RandomAccessFile out, long v) throws Exception {
        out.write((int) v & 255); out.write((int) (v >>> 8) & 255);
    }
    private static void put32(RandomAccessFile out, long v) throws Exception {
        put16(out, v); put16(out, v >>> 16);
    }
    private Wave() {}
}
