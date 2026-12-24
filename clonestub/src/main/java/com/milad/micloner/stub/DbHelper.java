package com.milad.micloner.stub;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Safe SQLite inspection and editing helper inside {@code :micloner_data}.
 * Strictly validates filenames, quotes identifiers, paginates results, and caps Binder payloads.
 */
final class DbHelper {
    private static final byte[] SQLITE_MAGIC = "SQLite format 3\u0000".getBytes(StandardCharsets.US_ASCII);
    private static final int MAX_LIMIT = 100;
    private static final int MAX_PREVIEW_CHARS = 1500;
    private static final int MAX_EDIT_CELL_CHARS = 120_000;
    private static final int MAX_PAYLOAD_CHARS = 380_000;

    private DbHelper() {}

    static boolean isSqliteFile(File f) {
        if (f == null || !Fs.isFile(f) || f.length() < SQLITE_MAGIC.length) return false;
        byte[] buf = new byte[SQLITE_MAGIC.length];
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            int read = in.read(buf);
            if (read != SQLITE_MAGIC.length) return false;
            return Arrays.equals(buf, SQLITE_MAGIC);
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) { }
        }
    }

    static String quoteIdent(String ident) {
        if (ident == null) throw new IllegalArgumentException("null identifier");
        return "\"" + ident.replace("\"", "\"\"") + "\"";
    }

    static List<Object> listDbs(Map<String, File> roots) {
        List<Object> out = new ArrayList<Object>();
        for (String r : new String[]{"ce", "de"}) {
            File root = roots.get(r);
            if (root == null) continue;
            File dir = new File(root, "databases");
            if (!Fs.isDir(dir)) continue;
            for (String name : Fs.sortedNames(dir)) {
                if (!PrefsXml.isSafeDbFileName(name)) continue;
                File f = new File(dir, name);
                if (!Fs.isFile(f)) continue;
                boolean valid = isSqliteFile(f);
                boolean looksDb = valid || name.toLowerCase(Locale.ROOT).endsWith(".db")
                        || name.toLowerCase(Locale.ROOT).endsWith(".sqlite")
                        || name.toLowerCase(Locale.ROOT).endsWith(".sqlite3");
                if (!looksDb) continue;
                File wal = new File(dir, name + "-wal");
                Map<String, Object> m = Json.map();
                m.put("root", r);
                m.put("name", name);
                m.put("size", f.length());
                m.put("validSqlite", valid);
                m.put("encrypted", !valid && f.length() > 0);
                m.put("hasWal", Fs.isFile(wal) && wal.length() > 0);
                out.add(m);
            }
        }
        return out;
    }

    static Map<String, Object> listTables(File dbFile) {
        SQLiteDatabase db = openReadOnly(dbFile);
        try {
            List<Object> tables = new ArrayList<Object>();
            Cursor c = db.rawQuery(
                    "SELECT name, type, sql FROM sqlite_master WHERE type IN ('table','view') ORDER BY LOWER(name)",
                    null);
            try {
                while (c.moveToNext()) {
                    String name = c.getString(0);
                    String type = c.getString(1);
                    String sql = c.getString(2);
                    boolean isView = "view".equalsIgnoreCase(type);
                    boolean system = "android_metadata".equals(name) || name.startsWith("sqlite_");
                    boolean withoutRowid = sql != null && sql.toUpperCase(Locale.ROOT).contains("WITHOUT ROWID");
                    long count = -1;
                    if (!isView) {
                        Cursor cnt = null;
                        try {
                            cnt = db.rawQuery("SELECT COUNT(*) FROM " + quoteIdent(name), null);
                            if (cnt.moveToFirst()) count = cnt.getLong(0);
                        } catch (Throwable ignored) {
                        } finally {
                            if (cnt != null) cnt.close();
                        }
                    }
                    Map<String, Object> tm = Json.map();
                    tm.put("name", name);
                    tm.put("isView", isView);
                    tm.put("system", system);
                    tm.put("hasRowid", !isView && !withoutRowid);
                    tm.put("rowCount", count);
                    tm.put("columns", readColumns(db, name));
                    tables.add(tm);
                }
            } finally {
                c.close();
            }
            Map<String, Object> out = Json.map();
            out.put("tables", tables);
            out.put("version", db.getVersion());
            return out;
        } finally {
            db.close();
        }
    }

    static Map<String, Object> queryRows(File dbFile, String table, String search, int limit, int offset) {
        int safeLimit = Math.max(1, Math.min(limit <= 0 ? 50 : limit, MAX_LIMIT));
        int safeOffset = Math.max(0, offset);
        SQLiteDatabase db = openReadOnly(dbFile);
        try {
            TableMeta meta = requireTable(db, table);
            List<Map<String, Object>> cols = readColumnMaps(db, table);
            List<String> colNames = new ArrayList<String>(cols.size());
            for (Map<String, Object> col : cols) colNames.add((String) col.get("name"));

            StringBuilder where = new StringBuilder();
            List<String> argsList = new ArrayList<String>();
            if (search != null && !search.trim().isEmpty() && !colNames.isEmpty()) {
                String pattern = "%" + search.trim() + "%";
                where.append(" WHERE (");
                for (int i = 0; i < colNames.size(); i++) {
                    if (i > 0) where.append(" OR ");
                    where.append("CAST(").append(quoteIdent(colNames.get(i))).append(" AS TEXT) LIKE ?");
                    argsList.add(pattern);
                }
                where.append(")");
            }
            String[] args = argsList.isEmpty() ? null : argsList.toArray(new String[0]);

            long total = 0;
            Cursor cnt = db.rawQuery("SELECT COUNT(*) FROM " + quoteIdent(table) + where, args);
            try {
                if (cnt.moveToFirst()) total = cnt.getLong(0);
            } finally {
                cnt.close();
            }

            StringBuilder select = new StringBuilder("SELECT ");
            if (meta.hasRowid) select.append("rowid AS __mc_rowid__, ");
            for (int i = 0; i < colNames.size(); i++) {
                if (i > 0) select.append(", ");
                select.append(quoteIdent(colNames.get(i)));
            }
            select.append(" FROM ").append(quoteIdent(table)).append(where)
                    .append(" LIMIT ").append(safeLimit).append(" OFFSET ").append(safeOffset);

            List<Object> rows = new ArrayList<Object>();
            boolean truncated = false;
            int approxChars = 0;
            Cursor c = db.rawQuery(select.toString(), args);
            try {
                int startIdx = meta.hasRowid ? 1 : 0;
                while (c.moveToNext()) {
                    Map<String, Object> rm = Json.map();
                    if (meta.hasRowid) rm.put("rowid", c.isNull(0) ? null : c.getLong(0));
                    List<Object> cells = new ArrayList<Object>(colNames.size());
                    for (int i = 0; i < colNames.size(); i++) {
                        Map<String, Object> cell = readCell(c, startIdx + i, MAX_PREVIEW_CHARS);
                        Object v = cell.get("value");
                        approxChars += v == null ? 4 : v.toString().length() + 28;
                        cells.add(cell);
                    }
                    rm.put("cells", cells);
                    rows.add(rm);
                    if (approxChars > MAX_PAYLOAD_CHARS) {
                        truncated = true;
                        break;
                    }
                }
            } finally {
                c.close();
            }

            Map<String, Object> out = Json.map();
            out.put("table", table);
            out.put("isView", meta.isView);
            out.put("hasRowid", meta.hasRowid);
            out.put("columns", new ArrayList<Object>(cols));
            out.put("rows", rows);
            out.put("totalRows", total);
            out.put("limit", safeLimit);
            out.put("offset", safeOffset);
            out.put("truncated", truncated);
            return out;
        } finally {
            db.close();
        }
    }

    static Map<String, Object> getRow(File dbFile, String table, long rowid) {
        SQLiteDatabase db = openReadOnly(dbFile);
        try {
            TableMeta meta = requireTable(db, table);
            if (!meta.hasRowid) throw new IllegalArgumentException("Table does not support rowid editing");
            List<Map<String, Object>> cols = readColumnMaps(db, table);
            StringBuilder select = new StringBuilder("SELECT ");
            for (int i = 0; i < cols.size(); i++) {
                if (i > 0) select.append(", ");
                select.append(quoteIdent((String) cols.get(i).get("name")));
            }
            select.append(" FROM ").append(quoteIdent(table)).append(" WHERE rowid = ?");
            Cursor c = db.rawQuery(select.toString(), new String[]{Long.toString(rowid)});
            try {
                if (!c.moveToFirst()) throw new IllegalArgumentException("Row not found: " + rowid);
                List<Object> cells = new ArrayList<Object>(cols.size());
                for (int i = 0; i < cols.size(); i++) cells.add(readCell(c, i, MAX_EDIT_CELL_CHARS));
                Map<String, Object> out = Json.map();
                out.put("rowid", rowid);
                out.put("columns", new ArrayList<Object>(cols));
                out.put("cells", cells);
                return out;
            } finally {
                c.close();
            }
        } finally {
            db.close();
        }
    }

    static int updateRow(File dbFile, String table, long rowid, String valuesJson) {
        SQLiteDatabase db = openReadWrite(dbFile);
        try {
            TableMeta meta = requireTable(db, table);
            if (meta.isView || !meta.hasRowid) throw new IllegalArgumentException("Table is read-only");
            ContentValues cv = parseContentValues(valuesJson, false);
            if (cv.size() == 0) return 0;
            int updated = db.update(quoteIdent(table), cv, "rowid = ?", new String[]{Long.toString(rowid)});
            checkpoint(db);
            return updated;
        } finally {
            db.close();
        }
    }

    static long insertRow(File dbFile, String table, String valuesJson) {
        SQLiteDatabase db = openReadWrite(dbFile);
        try {
            TableMeta meta = requireTable(db, table);
            if (meta.isView) throw new IllegalArgumentException("Cannot insert into a view");
            ContentValues cv = parseContentValues(valuesJson, true);
            long rowid = db.insertOrThrow(quoteIdent(table), null, cv);
            checkpoint(db);
            return rowid;
        } finally {
            db.close();
        }
    }

    static int deleteRow(File dbFile, String table, long rowid) {
        SQLiteDatabase db = openReadWrite(dbFile);
        try {
            TableMeta meta = requireTable(db, table);
            if (meta.isView || !meta.hasRowid) throw new IllegalArgumentException("Table is read-only");
            int deleted = db.delete(quoteIdent(table), "rowid = ?", new String[]{Long.toString(rowid)});
            checkpoint(db);
            return deleted;
        } finally {
            db.close();
        }
    }

    static boolean isReadOnlySql(String sql) {
        if (sql == null) return true;
        String s = stripLeadingComments(sql).toUpperCase(Locale.ROOT);
        return s.startsWith("SELECT") || s.startsWith("PRAGMA") || s.startsWith("WITH") || s.startsWith("EXPLAIN");
    }

    static Map<String, Object> execSql(File dbFile, String sql) {
        if (sql == null || sql.trim().isEmpty()) throw new IllegalArgumentException("SQL is empty");
        boolean readOnly = isReadOnlySql(sql);
        SQLiteDatabase db = readOnly ? openReadOnly(dbFile) : openReadWrite(dbFile);
        try {
            Map<String, Object> out = Json.map();
            if (readOnly) {
                Cursor c = db.rawQuery(sql.trim(), null);
                try {
                    String[] colNames = c.getColumnNames();
                    List<Object> cols = new ArrayList<Object>(colNames.length);
                    for (String cn : colNames) {
                        Map<String, Object> cm = Json.map();
                        cm.put("name", cn);
                        cm.put("type", "");
                        cols.add(cm);
                    }
                    List<Object> rows = new ArrayList<Object>();
                    boolean truncated = false;
                    int approxChars = 0;
                    while (c.moveToNext()) {
                        if (rows.size() >= MAX_LIMIT || approxChars > MAX_PAYLOAD_CHARS) {
                            truncated = true;
                            break;
                        }
                        List<Object> cells = new ArrayList<Object>(colNames.length);
                        for (int i = 0; i < colNames.length; i++) {
                            Map<String, Object> cell = readCell(c, i, MAX_PREVIEW_CHARS);
                            Object v = cell.get("value");
                            approxChars += v == null ? 4 : v.toString().length() + 28;
                            cells.add(cell);
                        }
                        Map<String, Object> rm = Json.map();
                        rm.put("cells", cells);
                        rows.add(rm);
                    }
                    out.put("mode", "query");
                    out.put("columns", cols);
                    out.put("rows", rows);
                    out.put("truncated", truncated);
                } finally {
                    c.close();
                }
            } else {
                db.execSQL(sql.trim());
                long changed = -1;
                Cursor ch = null;
                try {
                    ch = db.rawQuery("SELECT changes()", null);
                    if (ch.moveToFirst()) changed = ch.getLong(0);
                } catch (Throwable ignored) {
                } finally {
                    if (ch != null) ch.close();
                }
                checkpoint(db);
                out.put("mode", "exec");
                out.put("affected", changed);
            }
            return out;
        } finally {
            db.close();
        }
    }

    private static String stripLeadingComments(String sql) {
        int i = 0;
        int n = sql.length();
        while (i < n) {
            while (i < n && Character.isWhitespace(sql.charAt(i))) i++;
            if (i + 1 < n && sql.charAt(i) == '-' && sql.charAt(i + 1) == '-') {
                i += 2;
                while (i < n && sql.charAt(i) != '\n') i++;
            } else if (i + 1 < n && sql.charAt(i) == '/' && sql.charAt(i + 1) == '*') {
                int end = sql.indexOf("*/", i + 2);
                if (end < 0) return "";
                i = end + 2;
            } else {
                break;
            }
        }
        return sql.substring(i);
    }

    private static ContentValues parseContentValues(String valuesJson, boolean allowEmpty) {
        ContentValues cv = new ContentValues();
        if (valuesJson == null || valuesJson.trim().isEmpty()) {
            if (allowEmpty) return cv;
            throw new IllegalArgumentException("No values provided");
        }
        List<Object> arr = Json.arr(Json.parse(valuesJson));
        for (Map<String, Object> item : Json.objects(arr)) {
            String col = Json.str(item, "column");
            String type = Json.str(item, "type");
            if (col == null || col.isEmpty()) continue;
            if ("blob".equals(type) || "skip".equals(type)) continue;
            if ("null".equals(type)) {
                cv.putNull(quoteIdent(col));
            } else if ("int".equals(type)) {
                cv.put(quoteIdent(col), Long.parseLong(String.valueOf(item.get("value")).trim()));
            } else if ("real".equals(type)) {
                cv.put(quoteIdent(col), Double.parseDouble(String.valueOf(item.get("value")).trim()));
            } else {
                Object v = item.get("value");
                cv.put(quoteIdent(col), v == null ? "" : String.valueOf(v));
            }
        }
        return cv;
    }

    private static Map<String, Object> readCell(Cursor c, int index, int maxChars) {
        Map<String, Object> m = Json.map();
        int t = c.getType(index);
        if (t == Cursor.FIELD_TYPE_NULL) {
            m.put("type", "null");
            m.put("value", null);
            m.put("truncated", false);
        } else if (t == Cursor.FIELD_TYPE_INTEGER) {
            m.put("type", "int");
            m.put("value", Long.toString(c.getLong(index)));
            m.put("truncated", false);
        } else if (t == Cursor.FIELD_TYPE_FLOAT) {
            m.put("type", "real");
            m.put("value", Double.toString(c.getDouble(index)));
            m.put("truncated", false);
        } else if (t == Cursor.FIELD_TYPE_BLOB) {
            byte[] b = c.getBlob(index);
            int len = b == null ? 0 : b.length;
            m.put("type", "blob");
            m.put("value", "<BLOB " + len + " B>");
            m.put("truncated", false);
        } else {
            String s = c.getString(index);
            if (s == null) s = "";
            boolean trunc = s.length() > maxChars;
            m.put("type", "text");
            m.put("value", trunc ? s.substring(0, maxChars) : s);
            m.put("truncated", trunc);
        }
        return m;
    }

    private static SQLiteDatabase openReadOnly(File dbFile) {
        if (!isSqliteFile(dbFile)) {
            throw new IllegalStateException("Database is encrypted or not a valid SQLite file");
        }
        return SQLiteDatabase.openDatabase(
                dbFile.getAbsolutePath(), null,
                SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
    }

    private static SQLiteDatabase openReadWrite(File dbFile) {
        if (!isSqliteFile(dbFile)) {
            throw new IllegalStateException("Database is encrypted or not a valid SQLite file");
        }
        return SQLiteDatabase.openDatabase(
                dbFile.getAbsolutePath(), null,
                SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
    }

    private static void checkpoint(SQLiteDatabase db) {
        Cursor c = null;
        try {
            c = db.rawQuery("PRAGMA wal_checkpoint(PASSIVE)", null);
            c.moveToFirst();
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
    }

    private static List<Object> readColumns(SQLiteDatabase db, String table) {
        return new ArrayList<Object>(readColumnMaps(db, table));
    }

    private static List<Map<String, Object>> readColumnMaps(SQLiteDatabase db, String table) {
        List<Map<String, Object>> cols = new ArrayList<Map<String, Object>>();
        Cursor c = db.rawQuery("PRAGMA table_info(" + quoteIdent(table) + ")", null);
        try {
            while (c.moveToNext()) {
                Map<String, Object> cm = Json.map();
                cm.put("name", c.getString(1));
                cm.put("type", c.getString(2) == null ? "" : c.getString(2));
                cm.put("notNull", c.getInt(3) != 0);
                cm.put("defaultValue", c.isNull(4) ? null : c.getString(4));
                cm.put("pk", c.getInt(5) != 0);
                cols.add(cm);
            }
        } finally {
            c.close();
        }
        return cols;
    }

    private static TableMeta requireTable(SQLiteDatabase db, String table) {
        if (table == null || table.isEmpty()) throw new IllegalArgumentException("Table name is empty");
        Cursor c = db.rawQuery(
                "SELECT type, sql FROM sqlite_master WHERE name = ? AND type IN ('table','view')",
                new String[]{table});
        try {
            if (!c.moveToFirst()) throw new IllegalArgumentException("Unknown table: " + table);
            String type = c.getString(0);
            String sql = c.getString(1);
            boolean isView = "view".equalsIgnoreCase(type);
            boolean withoutRowid = sql != null && sql.toUpperCase(Locale.ROOT).contains("WITHOUT ROWID");
            return new TableMeta(isView, !isView && !withoutRowid);
        } finally {
            c.close();
        }
    }

    private static final class TableMeta {
        final boolean isView;
        final boolean hasRowid;
        TableMeta(boolean isView, boolean hasRowid) {
            this.isView = isView;
            this.hasRowid = hasRowid;
        }
    }
}
