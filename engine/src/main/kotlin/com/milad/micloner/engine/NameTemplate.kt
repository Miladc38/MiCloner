package com.milad.micloner.engine

/**
 * v1.5.0 #65 clone-name templates (App Cloner's batch placeholders, reimplemented).
 *
 * Placeholders (case-insensitive, `{}` braces): `{app}` original name, `{n}` clone number, `{nn}` two-digit number,
 * `{tag}` first tag, `{group}` group name, `{version}` original version name, `{date}` yyyy-MM-dd,
 * `{n:fa}` number in Persian digits. Unknown placeholders stay as typed; empty values collapse with their separator
 * so "{app} – {tag}" becomes just "{app}" when the clone has no tag.
 */
object NameTemplate {
    const val DEFAULT = "{app}"
    val PRESETS = listOf("{app}", "{app} {n}", "{app} ({n})", "{app} – {tag}", "{app} · {group}", "{n:fa} {app}", "{app} {version}")
    val KEYS = listOf("app", "n", "nn", "n:fa", "tag", "group", "version", "date")

    data class Vars(
        val app: String,
        val n: Int,
        val tag: String? = null,
        val group: String? = null,
        val version: String? = null,
        val date: String? = null,
    )

    private val token = Regex("\\{([a-zA-Z]+(?::[a-zA-Z]+)?)\\}")
    private val separators = " -–—·|,:/_()[]"

    private fun value(key: String, v: Vars): String? = when (key.lowercase()) {
        "app" -> v.app
        "n" -> v.n.toString()
        "nn" -> v.n.toString().padStart(2, '0')
        "n:fa" -> v.n.toString().map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")
        "tag" -> v.tag?.takeIf { it.isNotBlank() } ?: ""
        "group" -> v.group?.takeIf { it.isNotBlank() } ?: ""
        "version" -> v.version?.takeIf { it.isNotBlank() } ?: ""
        "date" -> v.date ?: ""
        else -> null
    }

    fun render(template: String, v: Vars): String {
        val tpl = template.ifBlank { DEFAULT }
        val sb = StringBuilder()
        var last = 0
        var skipClose = false
        for (m in token.findAll(tpl)) {
            var text = tpl.substring(last, m.range.first)
            if (skipClose) { text = text.trimStart().removePrefix(")").removePrefix("]"); skipClose = false }
            val value = value(m.groupValues[1], v)
            when {
                value == null -> { sb.append(text).append(m.value) }
                value.isEmpty() -> {
                    // drop the literal separators right before an empty value ("{app} – {tag}" → "{app}")
                    val t = text.trimEnd { it.isWhitespace() }
                    skipClose = t.endsWith("(") || t.endsWith("[")
                    sb.append(text.trimEnd { it in separators || it.isWhitespace() })
                }
                else -> sb.append(text).append(value)
            }
            last = m.range.last + 1
        }
        var tail = tpl.substring(last)
        if (skipClose) tail = tail.trimStart().removePrefix(")").removePrefix("]")
        sb.append(tail)
        val out = sb.toString().replace(Regex("\\(\\s*\\)|\\[\\s*\\]"), "").replace(Regex("\\s{2,}"), " ")
            .trim().trim { it in "-–—·|,:/_" }.trim()
        return out.ifEmpty { v.app }.take(50)
    }

    /** True when the template mentions the clone number (then no extra number is appended). */
    fun hasNumber(template: String): Boolean = token.findAll(template).any { it.groupValues[1].lowercase().startsWith("n") }
}
