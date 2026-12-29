package local.trio;

/** Per-session microphone feature extraction and 16 kHz mono voice codec. */
final class Native {
    static { System.loadLibrary("trio"); }
    static native long wakeCreate(byte[] model);
    static native void wakeFree(long state);
    static native int infer(long state,byte[] input);
    static native long create();
    static native void free(long state);
    static native int features(long state, short[] samples, int offset, byte[] output);
    static native int encode(long state, short[] samples, byte[] packet);
    static native int decode(long state, byte[] packet, int offset, int length, short[] samples);
}
