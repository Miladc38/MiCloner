package com.milad.micloner.engine

/**
 * v1.7.6 #6: the folder colour picker's palette — a full Material-style set laid out in two rows, with "Automatic"
 * first and "Custom" last. Every colour the earlier picker offered is still in it, so a folder coloured with an older
 * version shows its colour ticked. A colour that is not in the palette is a custom one (shown on the Custom swatch).
 * The automatic colour logic ([FolderRules.PALETTE] / icon colour) is separate and unchanged.
 */
object FolderPalette {
    /** The colours of the v1.7.4–1.7.5 picker (Lapis, Firouzeh, Saffron, rose, violet, green, blue, slate). */
    val LEGACY: List<Int> = listOf(
        0xFF2E4AA8.toInt(), 0xFF14A39A.toInt(), 0xFFF0A43A.toInt(), 0xFFE0566F.toInt(),
        0xFF8E5BD8.toInt(), 0xFF2F8F5B.toInt(), 0xFF3B8EDB.toInt(), 0xFF7A7F94.toInt(),
    )

    /** 22 swatches in hue order (reds → purples → blues → greens → yellows → browns → greys). */
    val SWATCHES: List<Int> = listOf(
        0xFFF44336.toInt(), // red
        0xFFE0566F.toInt(), // rose (legacy)
        0xFFE91E63.toInt(), // pink
        0xFF9C27B0.toInt(), // purple
        0xFF8E5BD8.toInt(), // violet (legacy)
        0xFF673AB7.toInt(), // deep purple
        0xFF3F51B5.toInt(), // indigo
        0xFF2E4AA8.toInt(), // lapis (legacy)
        0xFF3B8EDB.toInt(), // blue (legacy)
        0xFF03A9F4.toInt(), // light blue
        0xFF00BCD4.toInt(), // cyan
        0xFF14A39A.toInt(), // firouzeh (legacy)
        0xFF009688.toInt(), // teal
        0xFF2F8F5B.toInt(), // green (legacy)
        0xFF8BC34A.toInt(), // light green
        0xFFCDDC39.toInt(), // lime
        0xFFFFC107.toInt(), // amber
        0xFFF0A43A.toInt(), // saffron (legacy)
        0xFFFF9800.toInt(), // orange
        0xFFFF5722.toInt(), // deep orange
        0xFF795548.toInt(), // brown
        0xFF7A7F94.toInt(), // slate (legacy)
    )

    /** One cell of the picker. */
    sealed interface Slot {
        data object Auto : Slot
        data class Swatch(val argb: Int) : Slot
        data object Custom : Slot
    }

    /** The picker cells in two rows of equal length: Auto + swatches + Custom (Auto left out when not offered). */
    fun rows(withAuto: Boolean = true): List<List<Slot>> {
        val all = buildList {
            if (withAuto) add(Slot.Auto)
            SWATCHES.forEach { add(Slot.Swatch(it)) }
            add(Slot.Custom)
        }
        val half = (all.size + 1) / 2
        return listOf(all.take(half), all.drop(half))
    }

    /** True when [color] was picked with the custom picker (not one of the swatches). */
    fun isCustom(color: Int?): Boolean = color != null && (color or 0xFF000000.toInt()) !in SWATCHES

    /** Dark or light ink for a tick drawn on [argb] (yellows and limes need dark ink). */
    fun inkIsDark(argb: Int): Boolean {
        fun lin(c: Int): Double { val s = c / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
        val l = 0.2126 * lin(argb shr 16 and 0xFF) + 0.7152 * lin(argb shr 8 and 0xFF) + 0.0722 * lin(argb and 0xFF)
        return l > 0.42
    }
}

/**
 * v1.7.6 #2: selection on one page (the Clones tab, or an opened folder page). Each page keeps its own set, so ticking
 * clones inside a folder never changes the Clones tab's selection and the other way round.
 */
object ScopedSelection {
    /** Tap on a clone (one package) or a folder (its packages): all of them in → all out, else all in. */
    fun toggle(selection: Set<String>, packages: Collection<String>): Set<String> =
        if (packages.isNotEmpty() && packages.all { it in selection }) selection - packages.toSet() else selection + packages

    /** "Select all" / "None" for what the page shows ([scope]); selections outside the scope are kept. */
    fun toggleAll(selection: Set<String>, scope: Collection<String>): Set<String> =
        if (allSelected(selection, scope)) selection - scope.toSet() else selection + scope

    fun allSelected(selection: Set<String>, scope: Collection<String>): Boolean = scope.isNotEmpty() && scope.all { it in selection }

    /** Drops clones that are gone from the page (uninstalled, moved out of the folder …). */
    fun prune(selection: Set<String>, alive: Collection<String>): Set<String> {
        val a = alive.toHashSet()
        return if (selection.all { it in a }) selection else selection.filterTo(LinkedHashSet()) { it in a }
    }
}
