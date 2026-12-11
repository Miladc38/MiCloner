package com.milad.micloner.engine.argon2;

/**
 * Argon2 parameters (shape of Bouncy Castle 1.70's org.bouncycastle.crypto.params.Argon2Parameters, MIT licence),
 * reduced to what the generator reads; passwords are given as UTF-8 bytes.
 */
public final class Argon2Parameters {
    public static final int ARGON2_d = 0x00;
    public static final int ARGON2_i = 0x01;
    public static final int ARGON2_id = 0x02;
    public static final int ARGON2_VERSION_10 = 0x10;
    public static final int ARGON2_VERSION_13 = 0x13;

    private final int type, version, iterations, memory, lanes;
    private final byte[] salt, secret, additional;

    /** @param memoryKb memory in KiB (1 KiB blocks). */
    public Argon2Parameters(int type, int version, int iterations, int memoryKb, int lanes, byte[] salt, byte[] secret, byte[] additional) {
        this.type = type; this.version = version; this.iterations = iterations; this.memory = memoryKb; this.lanes = lanes;
        this.salt = BcArrays.clone(salt); this.secret = BcArrays.clone(secret); this.additional = BcArrays.clone(additional);
    }

    public int getType() { return type; }
    public int getVersion() { return version; }
    public int getIterations() { return iterations; }
    public int getMemory() { return memory; }
    public int getLanes() { return lanes; }
    public byte[] getSalt() { return BcArrays.clone(salt); }
    public byte[] getSecret() { return BcArrays.clone(secret); }
    public byte[] getAdditional() { return BcArrays.clone(additional); }

    public void clear() { BcArrays.clear(salt); BcArrays.clear(secret); BcArrays.clear(additional); }
}
