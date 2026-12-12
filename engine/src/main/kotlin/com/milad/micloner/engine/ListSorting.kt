package com.milad.micloner.engine

import java.text.Collator
import java.util.Locale

/** v1.3.1 S1/S2: list sorting shared by the Apps and Clones screens (pure, unit-tested). */
object ListSorting {
    enum class Mode { NAME, UPDATED, SIZE, CREATED, INSTALLED, TARGET_SDK, /** v2.1.0: Clones by the app they were made from. */ SOURCE }

    fun parse(s: String?): Mode = runCatching { Mode.valueOf((s ?: "NAME").uppercase()) }.getOrDefault(Mode.NAME)

    /**
     * Pinned items first (in the same order), then by [mode]. Names use a locale collator (Persian letters sort
     * as a Persian reader expects; Latin and Persian names interleave by the collator's rules).
     */
    fun <T> sort(
        items: List<T>, mode: Mode, pinned: Set<String>, key: (T) -> String, label: (T) -> String,
        updated: (T) -> Long = { 0L }, size: (T) -> Long = { 0L }, locale: Locale = Locale.getDefault(),
        installed: (T) -> Long = { 0L }, targetSdk: (T) -> Int = { 0 },
        /** v1.4.0: flips the mode's natural order (A→Z, newest, largest, highest SDK). Pinned items stay first. */
        descending: Boolean = false,
        /** v2.1.0: the source app's name, for [Mode.SOURCE]. */
        source: (T) -> String = { "" },
    ): List<T> {
        val col = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
        val byName = Comparator<T> { a, b -> col.compare(label(a), label(b)) }
        val cmp: Comparator<T> = when (mode) {
            Mode.NAME -> byName
            Mode.UPDATED, Mode.CREATED -> compareByDescending<T> { updated(it) }.then(byName)
            Mode.SIZE -> compareByDescending<T> { size(it) }.then(byName)
            Mode.INSTALLED -> compareByDescending<T> { installed(it) }.then(byName)
            Mode.TARGET_SDK -> compareByDescending<T> { targetSdk(it) }.then(byName)
            Mode.SOURCE -> Comparator<T> { a, b -> col.compare(source(a), source(b)) }.then(byName)
        }
        return items.sortedWith(compareBy<T> { if (key(it) in pinned) 0 else 1 }.then(if (descending) cmp.reversed() else cmp))
    }

    /** Case-insensitive search over several fields (label, package, note …). */
    fun matches(query: String, vararg fields: String?): Boolean {
        val q = query.trim().lowercase()
        return q.isEmpty() || fields.any { it?.lowercase()?.contains(q) == true }
    }
}
