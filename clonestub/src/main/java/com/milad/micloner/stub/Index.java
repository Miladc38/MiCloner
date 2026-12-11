package com.milad.micloner.stub;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The archive index (last TAR entry): one row per entry with type, size and SHA-256 of every file. */
public final class Index {
    public static final String META_DIR = "MICLONER/";
    public static final String INDEX_PATH = "MICLONER/index.json";
    public static final String MANIFEST_PATH = "MICLONER/manifest.json";

    public static final class Row {
        public String path;
        /** "f", "d" or "l". */
        public String type;
        public long size;
        public int mode;
        public long mtimeMs;
        public String sha256;
        public String link;

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("p", path);
            m.put("t", type);
            if ("f".equals(type)) { m.put("s", size); m.put("h", sha256); }
            if (mode != 0) m.put("m", mode);
            if (mtimeMs != 0) m.put("mt", mtimeMs);
            if (link != null) m.put("l", link);
            return m;
        }

        static Row of(Map<String, Object> m) {
            Row r = new Row();
            r.path = Json.str(m, "p");
            r.type = Json.str(m, "t");
            r.size = Json.num(m, "s", 0);
            r.mode = (int) Json.num(m, "m", 0);
            r.mtimeMs = Json.num(m, "mt", 0);
            r.sha256 = Json.str(m, "h");
            r.link = Json.str(m, "l");
            return r;
        }
    }

    public final List<Row> rows = new ArrayList<Row>();
    public final List<String> skipped = new ArrayList<String>();

    public int fileCount() {
        int n = 0;
        for (Row r : rows) if ("f".equals(r.type)) n++;
        return n;
    }

    public long totalBytes() {
        long b = 0;
        for (Row r : rows) if ("f".equals(r.type)) b += r.size;
        return b;
    }

    public Map<String, Row> byPath() {
        Map<String, Row> m = new LinkedHashMap<String, Row>();
        for (Row r : rows) m.put(r.path, r);
        return m;
    }

    public String toJson() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("format", "micloner-index");
        m.put("version", 1);
        m.put("count", fileCount());
        m.put("bytes", totalBytes());
        List<Object> l = new ArrayList<Object>();
        for (Row r : rows) l.add(r.toMap());
        m.put("entries", l);
        m.put("skipped", skipped);
        return Json.write(m);
    }

    public static Index parse(String json) {
        Map<String, Object> m = Json.obj(Json.parse(json));
        if (!"micloner-index".equals(Json.str(m, "format"))) throw new IllegalArgumentException("not an index");
        Index ix = new Index();
        for (Map<String, Object> o : Json.objects(Json.arr(m.get("entries")))) ix.rows.add(Row.of(o));
        Object sk = m.get("skipped");
        if (sk instanceof List) for (Object o : (List<?>) sk) ix.skipped.add(String.valueOf(o));
        if (Json.num(m, "count", -1) != ix.fileCount() || Json.num(m, "bytes", -1) != ix.totalBytes())
            throw new IllegalArgumentException("index totals mismatch");
        return ix;
    }

    public static String hex(byte[] b) {
        char[] d = "0123456789abcdef".toCharArray();
        char[] out = new char[b.length * 2];
        for (int i = 0; i < b.length; i++) { out[i * 2] = d[(b[i] >> 4) & 15]; out[i * 2 + 1] = d[b[i] & 15]; }
        return new String(out);
    }

    /**
     * Validates an archive path and splits it into {root, relative}. Rejects absolute paths, '..' / '.' segments,
     * empty segments, NUL and unknown roots (path traversal / zip-slip protection). relative is "" for the root itself.
     */
    public static String[] split(String path, java.util.Collection<String> knownRoots) {
        if (path == null || path.isEmpty()) throw new SecurityException("empty path");
        if (path.indexOf('\0') >= 0) throw new SecurityException("NUL in path");
        if (path.startsWith("/")) throw new SecurityException("absolute path: " + path);
        String p = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        String[] parts = p.split("/", -1);
        for (String s : parts) {
            if (s.isEmpty() || s.equals(".") || s.equals("..")) throw new SecurityException("bad path: " + path);
        }
        if (!knownRoots.contains(parts[0])) throw new SecurityException("unknown root: " + path);
        String rel = parts.length == 1 ? "" : p.substring(parts[0].length() + 1);
        return new String[]{parts[0], rel};
    }
}
