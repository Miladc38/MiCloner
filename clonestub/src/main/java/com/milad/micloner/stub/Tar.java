package com.milad.micloner.stub;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;

/**
 * Minimal POSIX ustar + pax TAR writer/reader (no dependencies). Supports regular files, directories and
 * symlinks; pax headers carry long / non-ASCII paths and sizes >= 8 GiB.
 */
public final class Tar {
    private Tar() {}

    static final Charset UTF8 = Charset.forName("UTF-8");
    public static final int BLOCK = 512;
    public static final char FILE = '0', DIR = '5', SYMLINK = '2';

    public static final class Entry {
        public String path;
        public char type;
        public long size;
        public int mode;
        /** Seconds since the epoch. */
        public long mtime;
        public String linkTarget;

        public boolean isFile() { return type == FILE; }
        public boolean isDir() { return type == DIR; }
        public boolean isSymlink() { return type == SYMLINK; }
        @Override public String toString() { return type + " " + path + " (" + size + ")"; }
    }

    // ============================================================================================ writer

    public static final class Writer {
        private final OutputStream out;
        private final byte[] buf = new byte[256 * 1024];
        private long written;

        public Writer(OutputStream out) { this.out = out; }

        public long bytesWritten() { return written; }

        public void putDir(String path, int mode, long mtime) throws IOException {
            if (!path.endsWith("/")) path = path + "/";
            header(path, DIR, 0, mode == 0 ? 0700 : mode, mtime, null);
        }

        public void putSymlink(String path, String target, long mtime) throws IOException {
            header(path, SYMLINK, 0, 0777, mtime, target);
        }

        public void putBytes(String path, byte[] data, long mtime) throws IOException {
            header(path, FILE, data.length, 0600, mtime, null);
            write(data, 0, data.length);
            pad(data.length);
        }

        /**
         * Streams exactly {@code size} bytes of {@code in}. Fails if the source ends early (the file shrank) — the
         * caller checks afterwards that it did not grow. {@code md} (optional) sees every byte written.
         */
        public void putFile(String path, long size, int mode, long mtime, InputStream in, MessageDigest md,
                            Progress progress) throws IOException {
            header(path, FILE, size, mode == 0 ? 0600 : mode, mtime, null);
            long left = size;
            while (left > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                if (n < 0) throw new IOException("file changed while reading (shrank): " + path);
                if (md != null) md.update(buf, 0, n);
                write(buf, 0, n);
                left -= n;
                if (progress != null) progress.onBytes(n);
            }
            pad(size);
        }

        public void finish() throws IOException {
            byte[] z = new byte[BLOCK * 2];
            write(z, 0, z.length);
            out.flush();
        }

        private void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
            written += len;
        }

        private void pad(long size) throws IOException {
            int rem = (int) (size % BLOCK);
            if (rem != 0) write(new byte[BLOCK - rem], 0, BLOCK - rem);
        }

        private static boolean fitsUstar(String s) {
            if (s == null) return true;
            byte[] b = s.getBytes(UTF8);
            if (b.length > 100) return false;
            for (byte x : b) if (x < 0x20 || x > 0x7e) return false;
            return true;
        }

        private void header(String path, char type, long size, int mode, long mtime, String link) throws IOException {
            boolean big = size > 077777777777L;
            if (!fitsUstar(path) || !fitsUstar(link) || big) {
                StringBuilder pax = new StringBuilder();
                if (!fitsUstar(path)) pax.append(record("path", path));
                if (!fitsUstar(link)) pax.append(record("linkpath", link));
                if (big) pax.append(record("size", Long.toString(size)));
                byte[] data = pax.toString().getBytes(UTF8);
                rawHeader(asciiName("PaxHeaders/" + type), 'x', data.length, 0644, mtime, null);
                write(data, 0, data.length);
                pad(data.length);
            }
            rawHeader(asciiName(path), type, big ? 0 : size, mode, mtime, link == null ? null : asciiName(link));
        }

        private static String asciiName(String s) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < s.length() && sb.length() < 99; i++) {
                char c = s.charAt(i);
                sb.append(c >= 0x20 && c <= 0x7e ? c : '_');
            }
            return sb.toString();
        }

        private static String record(String key, String value) {
            String body = " " + key + "=" + value + "\n";
            int bodyLen = body.getBytes(UTF8).length;
            int len = bodyLen + 1;
            while (true) {
                int total = Integer.toString(len).length() + bodyLen;
                if (total == len) break;
                len = total;
            }
            return len + body;
        }

        private void rawHeader(String name, char type, long size, int mode, long mtime, String link) throws IOException {
            byte[] h = new byte[BLOCK];
            put(h, 0, 100, name.getBytes(UTF8));
            octal(h, 100, 8, mode & 07777);
            octal(h, 108, 8, 0);
            octal(h, 116, 8, 0);
            octal(h, 124, 12, size);
            octal(h, 136, 12, Math.max(0, mtime));
            for (int i = 148; i < 156; i++) h[i] = ' ';
            h[156] = (byte) type;
            if (link != null) put(h, 157, 100, link.getBytes(UTF8));
            put(h, 257, 6, new byte[]{'u', 's', 't', 'a', 'r', 0});
            h[263] = '0'; h[264] = '0';
            long sum = 0;
            for (byte b : h) sum += (b & 0xff);
            String cs = String.format("%06o", sum);
            put(h, 148, 6, cs.getBytes(UTF8));
            h[154] = 0; h[155] = ' ';
            write(h, 0, BLOCK);
        }

        private static void put(byte[] h, int off, int len, byte[] src) {
            System.arraycopy(src, 0, h, off, Math.min(len, src.length));
        }

        private static void octal(byte[] h, int off, int len, long v) {
            String s = Long.toOctalString(v);
            while (s.length() < len - 1) s = "0" + s;
            put(h, off, len - 1, s.getBytes(UTF8));
            h[off + len - 1] = 0;
        }
    }

    public interface Progress { void onBytes(long n); }

    // ============================================================================================ reader

    public static final class Reader {
        private final InputStream in;
        private long remaining;   // bytes of the current entry not yet consumed
        private long padding;     // padding after the current entry
        private boolean ended;
        private final byte[] skipBuf = new byte[64 * 1024];

        public Reader(InputStream in) { this.in = in; }

        /** @return the next entry, or null at the end-of-archive marker. Fails on a truncated archive. */
        public Entry next() throws IOException {
            if (ended) return null;
            skipFully(remaining + padding);
            remaining = 0; padding = 0;
            Map<String, String> pax = null;
            String gnuName = null, gnuLink = null;
            while (true) {
                byte[] h = new byte[BLOCK];
                if (!readBlock(h, true)) throw new EOFException("truncated archive (no end marker)");
                if (allZero(h)) {
                    // End-of-archive: a second zero block normally follows.
                    byte[] h2 = new byte[BLOCK];
                    readBlock(h2, true);
                    ended = true;
                    return null;
                }
                verifyChecksum(h);
                char type = (char) (h[156] == 0 ? '0' : h[156]);
                long size = parseSize(h, 124, 12);
                if (type == 'x' || type == 'g' || type == 'L' || type == 'K') {
                    if (size > 16 * 1024 * 1024) throw new IOException("oversized extended header");
                    byte[] data = new byte[(int) size];
                    readFully(data);
                    skipFully(padOf(size));
                    if (type == 'x') pax = parsePax(data);
                    else if (type == 'L') gnuName = cstr(data, 0, data.length);
                    else if (type == 'K') gnuLink = cstr(data, 0, data.length);
                    continue;
                }
                Entry e = new Entry();
                String name = cstr(h, 0, 100);
                String prefix = cstr(h, 345, 155);
                if (!prefix.isEmpty() && isUstar(h)) name = prefix + "/" + name;
                e.path = gnuName != null ? gnuName : name;
                e.linkTarget = gnuLink != null ? gnuLink : cstr(h, 157, 100);
                e.mode = (int) parseOctal(h, 100, 8);
                e.mtime = parseOctal(h, 136, 12);
                e.size = size;
                if (pax != null) {
                    if (pax.containsKey("path")) e.path = pax.get("path");
                    if (pax.containsKey("linkpath")) e.linkTarget = pax.get("linkpath");
                    if (pax.containsKey("size")) e.size = Long.parseLong(pax.get("size").trim());
                }
                if (type == '7') type = FILE;
                if (e.path.endsWith("/") && type == FILE) type = DIR;
                e.type = type;
                if (type == DIR || type == SYMLINK) {
                    // Directories/links carry no data in practice; consume whatever the header declares.
                    remaining = e.size; padding = padOf(e.size); e.size = type == DIR ? 0 : e.size;
                } else {
                    remaining = e.size; padding = padOf(e.size);
                }
                if (type == SYMLINK) e.size = 0;
                return e;
            }
        }

        /** Stream over the current entry's data (exactly its size). */
        public InputStream data() {
            return new InputStream() {
                @Override public int read() throws IOException {
                    byte[] b = new byte[1];
                    int n = read(b, 0, 1);
                    return n < 0 ? -1 : (b[0] & 0xff);
                }
                @Override public int read(byte[] b, int off, int len) throws IOException {
                    if (remaining <= 0) return -1;
                    int n = in.read(b, off, (int) Math.min(len, remaining));
                    if (n < 0) throw new EOFException("truncated archive (entry data)");
                    remaining -= n;
                    return n;
                }
            };
        }

        public byte[] readAllData(int max) throws IOException {
            if (remaining > max) throw new IOException("entry too large");
            byte[] b = new byte[(int) remaining];
            readFully(b);
            remaining = 0;
            return b;
        }

        private static long padOf(long size) {
            int rem = (int) (size % BLOCK);
            return rem == 0 ? 0 : BLOCK - rem;
        }

        private boolean readBlock(byte[] b, boolean allowEof) throws IOException {
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n < 0) {
                    if (off == 0 && allowEof) return false;
                    throw new EOFException("truncated archive (header)");
                }
                off += n;
            }
            return true;
        }

        private void readFully(byte[] b) throws IOException {
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n < 0) throw new EOFException("truncated archive");
                off += n;
            }
        }

        private void skipFully(long n) throws IOException {
            while (n > 0) {
                int r = in.read(skipBuf, 0, (int) Math.min(skipBuf.length, n));
                if (r < 0) throw new EOFException("truncated archive (skip)");
                n -= r;
            }
        }

        private static boolean allZero(byte[] b) {
            for (byte x : b) if (x != 0) return false;
            return true;
        }

        private static boolean isUstar(byte[] h) {
            return h[257] == 'u' && h[258] == 's' && h[259] == 't' && h[260] == 'a' && h[261] == 'r';
        }

        private static void verifyChecksum(byte[] h) throws IOException {
            long stored = parseOctal(h, 148, 8);
            long sum = 0;
            for (int i = 0; i < BLOCK; i++) sum += (i >= 148 && i < 156) ? ' ' : (h[i] & 0xff);
            if (sum != stored) throw new IOException("corrupt archive header (checksum)");
        }

        private static String cstr(byte[] b, int off, int len) {
            int end = off;
            while (end < off + len && b[end] != 0) end++;
            return new String(b, off, end - off, UTF8);
        }

        private static long parseOctal(byte[] b, int off, int len) {
            long v = 0;
            int i = off, end = off + len;
            while (i < end && (b[i] == ' ' || b[i] == 0)) i++;
            for (; i < end; i++) {
                byte c = b[i];
                if (c < '0' || c > '7') break;
                v = (v << 3) + (c - '0');
            }
            return v;
        }

        private static long parseSize(byte[] b, int off, int len) {
            if ((b[off] & 0x80) != 0) { // GNU base-256
                long v = 0;
                for (int i = off + 1; i < off + len; i++) v = (v << 8) | (b[i] & 0xff);
                return v;
            }
            return parseOctal(b, off, len);
        }

        private static Map<String, String> parsePax(byte[] data) throws IOException {
            Map<String, String> m = new HashMap<String, String>();
            int i = 0;
            while (i < data.length) {
                int sp = i;
                while (sp < data.length && data[sp] != ' ') sp++;
                if (sp >= data.length) break;
                int len = Integer.parseInt(new String(data, i, sp - i, UTF8).trim());
                if (len <= 0 || i + len > data.length) throw new IOException("bad pax record");
                String rec = new String(data, sp + 1, i + len - sp - 2, UTF8);
                int eq = rec.indexOf('=');
                if (eq > 0) m.put(rec.substring(0, eq), rec.substring(eq + 1));
                i += len;
            }
            return m;
        }
    }
}
