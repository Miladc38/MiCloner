package com.milad.micloner.stub;

import java.security.MessageDigest;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** v1.5.0 #38/#39 clone PIN hash: "salt:iterations:hash" (hex, PBKDF2-HMAC-SHA256, 256 bit). Pure Java (JVM-tested). */
public final class PinCheck {
    private PinCheck() { }

    public static byte[] pbkdf2(char[] pin, byte[] salt, int iterations) throws Exception {
        SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        return f.generateSecret(new PBEKeySpec(pin, salt, iterations, 256)).getEncoded();
    }

    /** Constant-time compare; any malformed input is simply "no". */
    public static boolean verify(String pin, String stored) {
        try {
            if (pin == null || stored == null) return false;
            String[] p = stored.split(":");
            if (p.length != 3) return false;
            int it = Integer.parseInt(p[1]);
            if (it < 1000 || it > 1000000) return false;
            byte[] salt = StubConfig.unhex(p[0]);
            byte[] want = StubConfig.unhex(p[2]);
            byte[] got = pbkdf2(pin.toCharArray(), salt, it);
            return MessageDigest.isEqual(want, got);
        } catch (Throwable t) {
            return false;
        }
    }
}
