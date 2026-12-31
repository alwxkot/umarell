package org.locallecture.recorder;

import android.media.*;
import java.io.*;
import java.nio.ByteBuffer;

/** Encodes 16 kHz mono 16-bit PCM WAV into compact M4A (AAC-LC) using Android's MediaCodec + MediaMuxer. */
final class AudioEncode {
    private static final int BITRATE = 48_000;

    static void wavToM4a(File wav, File dest) throws Exception {
        if (wav == null || wav.length() <= Wave.HEADER) throw new IOException("Запись пустая");
        Wave.repair(wav);
        File tmp = new File(dest.getPath() + ".enc");
        MediaCodec encoder = null;
        MediaMuxer muxer = null;
        boolean muxerStarted = false;
        boolean ok = false;
        try {
            MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, Wave.RATE, 1);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            format.setInteger(MediaFormat.KEY_BIT_RATE, BITRATE);
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoder.start();

            muxer = new MediaMuxer(tmp.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int track = -1;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            byte[] pcm = new byte[4096];
            long totalSamples = 0, lastPts = 0;
            boolean inputDone = false;
            int stalls = 0;

            try (RandomAccessFile in = new RandomAccessFile(wav, "r")) {
                long dataEnd = in.length();
                in.seek(Wave.HEADER);
                for (;;) {
                    if (Thread.interrupted()) throw new InterruptedException();
                    if (!inputDone) {
                        int inIdx = encoder.dequeueInputBuffer(5000);
                        if (inIdx >= 0) {
                            ByteBuffer buf = encoder.getInputBuffer(inIdx);
                            buf.clear();
                            long remaining = dataEnd - in.getFilePointer();
                            if (remaining <= 1) {
                                long ptsUs = totalSamples * 1_000_000L / Wave.RATE;
                                encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                inputDone = true;
                            } else {
                                int want = (int) Math.min(Math.min(remaining, buf.capacity()), pcm.length) & ~1;
                                int got = in.read(pcm, 0, want);
                                if (got <= 0) {
                                    long ptsUs = totalSamples * 1_000_000L / Wave.RATE;
                                    encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                    inputDone = true;
                                } else {
                                    got &= ~1;
                                    buf.put(pcm, 0, got);
                                    long ptsUs = totalSamples * 1_000_000L / Wave.RATE;
                                    totalSamples += got / 2;
                                    encoder.queueInputBuffer(inIdx, 0, got, ptsUs, 0);
                                }
                            }
                            stalls = 0;
                        }
                    }

                    int outIdx = encoder.dequeueOutputBuffer(info, 5000);
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (muxerStarted) throw new IOException("Формат кодека изменился");
                        track = muxer.addTrack(encoder.getOutputFormat());
                        muxer.start();
                        muxerStarted = true;
                        stalls = 0;
                    } else if (outIdx >= 0) {
                        stalls = 0;
                        ByteBuffer outBuf = encoder.getOutputBuffer(outIdx);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0;
                        if (info.size > 0 && muxerStarted) {
                            if (info.presentationTimeUs < lastPts) info.presentationTimeUs = lastPts;
                            lastPts = info.presentationTimeUs;
                            outBuf.position(info.offset);
                            outBuf.limit(info.offset + info.size);
                            muxer.writeSampleData(track, outBuf, info);
                        }
                        encoder.releaseOutputBuffer(outIdx, false);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                    } else if (++stalls > 2000) {
                        throw new IOException("Кодек AAC не ответил");
                    }
                }
            }
            if (!muxerStarted) throw new IOException("Пустой вывод AAC");
            muxer.stop();
            muxerStarted = false;
            muxer.release();
            muxer = null;
            if (tmp.length() < 128) throw new IOException("Слишком короткий M4A");
            Store.move(tmp, dest);
            ok = true;
        } finally {
            if (encoder != null) {
                try { encoder.stop(); } catch (Exception ignored) {}
                try { encoder.release(); } catch (Exception ignored) {}
            }
            if (muxer != null) {
                if (muxerStarted) try { muxer.stop(); } catch (Exception ignored) {}
                try { muxer.release(); } catch (Exception ignored) {}
            }
            if (!ok) tmp.delete();
        }
    }

    /** Computes compact 75-bar waveform string ('0'..'7') from a 16-bit PCM WAV file. */
    static String computePeaks(File wav) {
        if (wav == null || wav.length() <= Wave.HEADER) return "";
        char[] out = new char[75];
        try (RandomAccessFile r = new RandomAccessFile(wav, "r")) {
            byte[] sample = new byte[6400];
            long len = Math.max(0, r.length() - Wave.HEADER);
            for (int j = 0; j < 75; j++) {
                r.seek(Wave.HEADER + ((len * j / 75) & ~1L));
                int count = r.read(sample);
                int hi = 0;
                for (int i = 1; i < count; i += 2) {
                    hi = Math.max(hi, Math.abs((sample[i - 1] & 255) | (sample[i] << 8)));
                }
                int v = Math.max(0, Math.min(7, (int) Math.ceil(Math.sqrt(hi / 32768.) * 7)));
                out[j] = (char) ('0' + v);
            }
            return new String(out);
        } catch (IOException e) {
            return "";
        }
    }

    private AudioEncode() {}
}
