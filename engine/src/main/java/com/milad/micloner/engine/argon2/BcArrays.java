package com.milad.micloner.engine.argon2;

/** The few org.bouncycastle.util.Arrays helpers the Argon2 port uses (same behaviour). */
final class BcArrays {
    private BcArrays() { }
    static byte[] clone(byte[] a) { return a == null ? null : a.clone(); }
    static long[] clone(long[] a) { return a == null ? null : a.clone(); }
    static void fill(byte[] a, byte v) { java.util.Arrays.fill(a, v); }
    static void fill(long[] a, long v) { java.util.Arrays.fill(a, v); }
    static void clear(byte[] a) { if (a != null) java.util.Arrays.fill(a, (byte) 0); }
}
