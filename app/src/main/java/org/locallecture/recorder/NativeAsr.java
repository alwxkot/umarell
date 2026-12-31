package org.locallecture.recorder;

final class NativeAsr {
    static { System.loadLibrary("recorder_asr"); }
    static native long open(String model, String vad, String language, boolean live);
    static native byte[] push(long handle, byte[] input, int length);
    static native byte[] next(long handle);
    static native void finish(long handle);
    static native void close(long handle);
    private NativeAsr() {}
}
