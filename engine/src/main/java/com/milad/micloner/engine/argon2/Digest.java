package com.milad.micloner.engine.argon2;

/** Minimal message-digest interface (shape of Bouncy Castle's org.bouncycastle.crypto.Digest, MIT). */
public interface Digest {
    String getAlgorithmName();
    int getDigestSize();
    void update(byte in);
    void update(byte[] in, int inOff, int len);
    int doFinal(byte[] out, int outOff);
    void reset();
}
