package com.milad.micloner.stub;

import java.io.File;

/**
 * "Restore fence": while a data operation runs, every process of the clone except the helper refuses to start
 * (checked in {@link StubFactory}). It expires on its own so a crashed helper can never brick the clone.
 */
public final class Fence {
    private Fence() {}

    public static final String NAME = ".micloner_fence";
    /** Short on purpose (1.2.1): the helper refreshes it every 10 s; a dead helper frees the app within 90 s. */
    public static final long TTL_MS = 90 * 1000L;

    public static void write(File ceRoot, String token) {
        try {
            Fs.writeAtomic(new File(ceRoot, NAME), token + "\n" + (System.currentTimeMillis() + TTL_MS) + "\n");
        } catch (Throwable ignored) { }
    }

    public static boolean isActive(File ceRoot) {
        File f = new File(ceRoot, NAME);
        if (!f.isFile()) return false;
        try {
            String[] lines = Fs.readSmall(f).split("\n");
            long until = Long.parseLong(lines[1].trim());
            return until > System.currentTimeMillis();
        } catch (Throwable t) {
            return false;
        }
    }

    public static void clear(File ceRoot) {
        new File(ceRoot, NAME).delete();
    }
}
