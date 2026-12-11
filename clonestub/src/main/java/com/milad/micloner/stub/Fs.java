package com.milad.micloner.stub;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

/** File helpers that never follow symlinks. */
public final class Fs {
    private Fs() {}

    public static boolean isLink(File f) { return Files.isSymbolicLink(f.toPath()); }

    public static boolean exists(File f) { return Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS); }

    public static boolean isDir(File f) { return !isLink(f) && f.isDirectory(); }

    public static boolean isFile(File f) { return !isLink(f) && Files.isRegularFile(f.toPath(), LinkOption.NOFOLLOW_LINKS); }

    public static String[] sortedNames(File dir) {
        String[] n = dir.list();
        if (n == null) return new String[0];
        Arrays.sort(n);
        return n;
    }

    /** rm -rf without following links. */
    public static void deleteTree(File f) throws IOException {
        if (!exists(f)) return;
        if (isDir(f)) for (String n : sortedNames(f)) deleteTree(new File(f, n));
        Files.delete(f.toPath());
    }

    public static void deleteQuietly(File f) {
        try { deleteTree(f); } catch (IOException ignored) { }
    }

    /** rename(2); both paths are on the same filesystem by construction. */
    public static void move(File from, File to) throws IOException {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE);
    }

    /** Atomically replaces {@code f} with {@code content} (tmp + fsync + rename). */
    public static void writeAtomic(File f, String content) throws IOException {
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        FileOutputStream o = new FileOutputStream(tmp);
        try {
            o.write(content.getBytes(Tar.UTF8));
            o.flush();
            o.getFD().sync();
        } finally {
            o.close();
        }
        move(tmp, f);
        syncDir(f.getParentFile());
    }

    public static void syncDir(File dir) {
        try {
            FileChannel ch = FileChannel.open(dir.toPath(), StandardOpenOption.READ);
            try { ch.force(true); } finally { ch.close(); }
        } catch (Throwable ignored) { /* not supported everywhere */ }
    }

    public static String readSmall(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), Tar.UTF8);
    }

    /** Throws if any component between {@code base} (exclusive) and {@code f} (exclusive) is a symlink. */
    public static void checkNoLinkParents(File base, File f) {
        Path b = base.toPath().toAbsolutePath().normalize();
        Path p = f.toPath().toAbsolutePath().normalize().getParent();
        while (p != null && !p.equals(b)) {
            if (Files.isSymbolicLink(p)) throw new SecurityException("symlink in path: " + p);
            if (!p.startsWith(b)) throw new SecurityException("escapes staging: " + f);
            p = p.getParent();
        }
        if (p == null) throw new SecurityException("escapes staging: " + f);
    }

    /** Is a relative symlink target inside the root once resolved from the link's own directory? */
    public static boolean linkStaysInside(String rootRel, String linkRelPath, String target) {
        if (target == null || target.isEmpty() || target.startsWith("/") || target.indexOf('\0') >= 0) return false;
        String parent = linkRelPath.contains("/") ? linkRelPath.substring(0, linkRelPath.lastIndexOf('/')) : "";
        java.util.ArrayDeque<String> stack = new java.util.ArrayDeque<String>();
        if (!parent.isEmpty()) for (String s : parent.split("/")) stack.addLast(s);
        for (String s : target.split("/")) {
            if (s.isEmpty() || s.equals(".")) continue;
            if (s.equals("..")) {
                if (stack.isEmpty()) return false;
                stack.removeLast();
            } else stack.addLast(s);
        }
        return true;
    }
}
