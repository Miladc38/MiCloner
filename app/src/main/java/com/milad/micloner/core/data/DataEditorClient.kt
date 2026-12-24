package com.milad.micloner.core.data

import android.content.Context
import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class PrefType(val wire: String, val badge: String) {
    STRING("string", "string"),
    INT("int", "int"),
    LONG("long", "long"),
    FLOAT("float", "float"),
    BOOLEAN("boolean", "bool"),
    STRING_SET("string_set", "set");

    companion object {
        fun fromWire(wire: String): PrefType = entries.firstOrNull { it.wire == wire } ?: STRING
    }
}

data class PrefsFileInfo(
    val root: String,
    val name: String,
    val size: Long,
    val encrypted: Boolean,
    val tooLarge: Boolean,
    val entryCount: Int,
) {
    val displayName: String get() = name.removeSuffix(".xml")
}

data class PrefEntry(
    val key: String,
    val type: PrefType,
    val value: String,
    val setValues: List<String> = emptyList(),
) {
    val preview: String
        get() = when (type) {
            PrefType.STRING_SET -> setValues.joinToString(", ") { "\"$it\"" }.let { "[$it]" }
            PrefType.STRING -> value
            else -> value
        }
}

data class PrefsFileData(
    val root: String,
    val name: String,
    val size: Long,
    val encrypted: Boolean,
    val entries: List<PrefEntry>,
)

data class DbFileInfo(
    val root: String,
    val name: String,
    val size: Long,
    val validSqlite: Boolean,
    val encrypted: Boolean,
    val hasWal: Boolean,
)

data class DbColumn(
    val name: String,
    val type: String,
    val notNull: Boolean,
    val defaultValue: String?,
    val pk: Boolean,
)

data class DbTableInfo(
    val name: String,
    val isView: Boolean,
    val system: Boolean,
    val hasRowid: Boolean,
    val rowCount: Long,
    val columns: List<DbColumn>,
)

data class DbCell(
    val type: String, // "null" | "int" | "real" | "text" | "blob"
    val value: String?,
    val truncated: Boolean,
)

data class DbRow(
    val rowid: Long?,
    val cells: List<DbCell>,
)

data class DbQueryResult(
    val table: String,
    val isView: Boolean,
    val hasRowid: Boolean,
    val columns: List<DbColumn>,
    val rows: List<DbRow>,
    val totalRows: Long,
    val limit: Int,
    val offset: Int,
    val truncated: Boolean,
)

data class DbRowDetail(
    val rowid: Long,
    val columns: List<DbColumn>,
    val cells: List<DbCell>,
)

data class DbColumnEdit(
    val column: String,
    val type: String, // "null" | "int" | "real" | "text" | "skip"
    val value: String? = null,
)

data class DbExecResult(
    val mode: String, // "query" | "exec"
    val columns: List<DbColumn> = emptyList(),
    val rows: List<DbRow> = emptyList(),
    val truncated: Boolean = false,
    val affected: Long = -1,
)

/**
 * High-level client for Mi Cloner's Live Data Editor (SharedPreferences + SQLite) over the
 * signature-protected `:micloner_data` helper inside each clone (stubVersion ≥ 7).
 */
class DataEditorClient(private val context: Context, private val clonePackage: String) {

    private suspend fun <T> withHelper(block: (HelperClient) -> T): Result<T> = withContext(Dispatchers.IO) {
        runCatching {
            HelperClient(context, clonePackage).use { block(it) }
        }
    }

    suspend fun checkInfo(): Result<HelperInfo> = withHelper { it.info() }

    suspend fun prefsList(): Result<List<PrefsFileInfo>> = withHelper { h ->
        val raw = h.callBundle("prefsList", retry = true).getString("json") ?: "[]"
        val arr = JSONArray(raw)
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            PrefsFileInfo(
                root = o.optString("root", "ce"),
                name = o.optString("name"),
                size = o.optLong("size"),
                encrypted = o.optBoolean("encrypted"),
                tooLarge = o.optBoolean("tooLarge"),
                entryCount = o.optInt("entryCount", -1),
            )
        }
    }

    suspend fun prefsRead(root: String, name: String): Result<PrefsFileData> = withHelper { h ->
        val extras = Bundle().apply {
            putString("root", root)
            putString("name", name)
        }
        val raw = h.callBundle("prefsRead", extras, retry = true).getString("json") ?: "{}"
        val o = JSONObject(raw)
        val arr = o.optJSONArray("entries") ?: JSONArray()
        val entries = List(arr.length()) { i ->
            val e = arr.getJSONObject(i)
            val type = PrefType.fromWire(e.optString("type"))
            val sv = e.optJSONArray("setValues")?.let { s -> List(s.length()) { j -> s.getString(j) } } ?: emptyList()
            PrefEntry(
                key = e.optString("key"),
                type = type,
                value = e.optString("value"),
                setValues = sv,
            )
        }
        PrefsFileData(
            root = o.optString("root", root),
            name = o.optString("name", name),
            size = o.optLong("size"),
            encrypted = o.optBoolean("encrypted"),
            entries = entries,
        )
    }

    suspend fun prefsWrite(
        root: String,
        name: String,
        entry: PrefEntry,
        originalKey: String? = null,
    ): Result<Int> = withHelper { h ->
        val extras = Bundle().apply {
            putString("root", root)
            putString("name", name)
            putString("key", entry.key)
            putString("type", entry.type.wire)
            putString("value", entry.value)
            if (originalKey != null) putString("originalKey", originalKey)
            if (entry.type == PrefType.STRING_SET) {
                val arr = JSONArray()
                entry.setValues.forEach { arr.put(it) }
                putString("setValuesJson", arr.toString())
            }
        }
        h.callBundle("prefsWrite", extras).getInt("count")
    }

    suspend fun prefsDelete(root: String, name: String, key: String): Result<Boolean> = withHelper { h ->
        val extras = Bundle().apply {
            putString("root", root)
            putString("name", name)
            putString("key", key)
        }
        h.callBundle("prefsDelete", extras).getBoolean("removed")
    }

    suspend fun dbList(): Result<List<DbFileInfo>> = withHelper { h ->
        val raw = h.callBundle("dbList", retry = true).getString("json") ?: "[]"
        val arr = JSONArray(raw)
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            DbFileInfo(
                root = o.optString("root", "ce"),
                name = o.optString("name"),
                size = o.optLong("size"),
                validSqlite = o.optBoolean("validSqlite"),
                encrypted = o.optBoolean("encrypted"),
                hasWal = o.optBoolean("hasWal"),
            )
        }
    }

    suspend fun dbTables(root: String, name: String): Result<List<DbTableInfo>> = withHelper { h ->
        val extras = Bundle().apply {
            putString("root", root)
            putString("name", name)
        }
        val raw = h.callBundle("dbTables", extras, retry = true).getString("json") ?: "{}"
        val o = JSONObject(raw)
        val arr = o.optJSONArray("tables") ?: JSONArray()
        List(arr.length()) { i ->
            val t = arr.getJSONObject(i)
            DbTableInfo(
                name = t.optString("name"),
                isView = t.optBoolean("isView"),
                system = t.optBoolean("system"),
                hasRowid = t.optBoolean("hasRowid", true),
                rowCount = t.optLong("rowCount", -1),
                columns = parseColumns(t.optJSONArray("columns")),
            )
        }
    }

    suspend fun dbQuery(
        root: String,
        name: String,
        table: String,
        search: String? = null,
        limit: Int = 50,
        offset: Int = 0,
    ): Result<DbQueryResult> = withHelper { h ->
        val extras = Bundle().apply {
            putString("root", root)
            putString("name", name)
            putString("table", table)
            if (!search.isNullOrBlank()) putString("search", search)
            putInt("limit", limit)
            putInt("offset", offset)
        }
        val raw = h.callBundle("dbQuery", extras, retry = true).getString("json") ?: "{}"
        val o = JSONObject(raw)
        DbQueryResult(
            table = o.optString("table", table),
            isView = o.optBoolean("isView"),
            hasRowid = o.optBoolean("hasRowid", true),
            columns = parseColumns(o.optJSONArray("columns")),
            rows = parseRows(o.optJSONArray("rows")),
            totalRows = o.optLong("totalRows"),
            limit = o.optInt("limit", limit),
            offset = o.optInt("offset", offset),
            truncated = o.optBoolean("truncated"),
        )
    }

    suspend fun dbGetRow(root: String, name: String, table: String, rowid: Long): Result<DbRowDetail> = withHelper { h ->
        val extras = Bundle().apply {
            putString("root", root)
            putString("name", name)
            putString("table", table)
            putLong("rowid", rowid)
        }
        val raw = h.callBundle("dbGetRow", extras, retry = true).getString("json") ?: "{}"
        val o = JSONObject(raw)
        DbRowDetail(
            rowid = o.optLong("rowid", rowid),
            columns = parseColumns(o.optJSONArray("columns")),
            cells = parseCells(o.optJSONArray("cells")),
        )
    }

    suspend fun dbUpdate(root: String, name: String, table: String, rowid: Long, edits: List<DbColumnEdit>): Result<Int> = withHelper { h ->
        val extras = Bundle().apply {
            putString("root", root)
            putString("name", name)
            putString("table", table)
            putLong("rowid", rowid)
            putString("valuesJson", encodeEdits(edits))
        }
        h.callBundle("dbUpdate", extras).getInt("affected")
    }

    suspend fun dbInsert(root: String, name: String, table: String, edits: List<DbColumnEdit>): Result<Long> = withHelper { h ->
        val extras = Bundle().apply {
            putString("root", root)
            putString("name", name)
            putString("table", table)
            putString("valuesJson", encodeEdits(edits))
        }
        h.callBundle("dbInsert", extras).getLong("rowid")
    }

    suspend fun dbDelete(root: String, name: String, table: String, rowid: Long): Result<Int> = withHelper { h ->
        val extras = Bundle().apply {
            putString("root", root)
            putString("name", name)
            putString("table", table)
            putLong("rowid", rowid)
        }
        h.callBundle("dbDelete", extras).getInt("affected")
    }

    suspend fun dbExec(root: String, name: String, sql: String): Result<DbExecResult> = withHelper { h ->
        val extras = Bundle().apply {
            putString("root", root)
            putString("name", name)
            putString("sql", sql)
        }
        val raw = h.callBundle("dbExec", extras).getString("json") ?: "{}"
        val o = JSONObject(raw)
        DbExecResult(
            mode = o.optString("mode", "exec"),
            columns = parseColumns(o.optJSONArray("columns")),
            rows = parseRows(o.optJSONArray("rows")),
            truncated = o.optBoolean("truncated"),
            affected = o.optLong("affected", -1),
        )
    }

    private fun encodeEdits(edits: List<DbColumnEdit>): String {
        val arr = JSONArray()
        edits.forEach { e ->
            arr.put(JSONObject().apply {
                put("column", e.column)
                put("type", e.type)
                if (e.value != null) put("value", e.value)
            })
        }
        return arr.toString()
    }

    private fun parseColumns(arr: JSONArray?): List<DbColumn> {
        if (arr == null) return emptyList()
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            DbColumn(
                name = o.optString("name"),
                type = o.optString("type"),
                notNull = o.optBoolean("notNull"),
                defaultValue = if (o.isNull("defaultValue")) null else o.optString("defaultValue"),
                pk = o.optBoolean("pk"),
            )
        }
    }

    private fun parseCells(arr: JSONArray?): List<DbCell> {
        if (arr == null) return emptyList()
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            DbCell(
                type = o.optString("type", "text"),
                value = if (o.isNull("value")) null else o.optString("value"),
                truncated = o.optBoolean("truncated"),
            )
        }
    }

    private fun parseRows(arr: JSONArray?): List<DbRow> {
        if (arr == null) return emptyList()
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val rowid = if (o.has("rowid") && !o.isNull("rowid")) o.getLong("rowid") else null
            DbRow(rowid = rowid, cells = parseCells(o.optJSONArray("cells")))
        }
    }

    companion object {
        fun isReadOnlySql(sql: String): Boolean {
            var i = 0
            val n = sql.length
            while (i < n) {
                while (i < n && sql[i].isWhitespace()) i++
                if (i + 1 < n && sql[i] == '-' && sql[i + 1] == '-') {
                    i += 2
                    while (i < n && sql[i] != '\n') i++
                } else if (i + 1 < n && sql[i] == '/' && sql[i + 1] == '*') {
                    val end = sql.indexOf("*/", i + 2)
                    if (end < 0) return true
                    i = end + 2
                } else break
            }
            val s = sql.substring(i).uppercase(java.util.Locale.ROOT)
            return s.startsWith("SELECT") || s.startsWith("PRAGMA") || s.startsWith("WITH") || s.startsWith("EXPLAIN")
        }
    }
}
