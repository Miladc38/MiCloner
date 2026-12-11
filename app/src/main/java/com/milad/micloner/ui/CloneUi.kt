package com.milad.micloner.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.milad.micloner.data.CloneRecord

/** App-wide clone actions (navigation + queues), provided by [MiClonerRoot]. */
class CloneUi(
    val newClone: (sourcePackage: String) -> Unit,
    val cloneMany: (sourcePackages: List<String>) -> Unit,
    val edit: (CloneRecord) -> Unit,
    val update: (List<CloneRecord>) -> Unit,
    val delete: (List<CloneRecord>) -> Unit,
    val open: (CloneRecord) -> Unit,
    val openUpdates: () -> Unit,
    val openProgress: () -> Unit,
    /** App data screen of one clone (export / import / undo). */
    val openData: (CloneRecord) -> Unit = {},
    /** Batch export of several clones into a folder. */
    val exportData: (List<CloneRecord>) -> Unit = {},
    /** v1.3.2: key missing → uninstall + rebuild with a new key (guided; data export/import around it). */
    val rekey: (CloneRecord) -> Unit = {},
    /** v1.3.2 S14: rebuild a recently deleted clone (same package + key). */
    val restoreDeleted: (CloneRecord) -> Unit = {},
    /** v1.3.2 S14: install the saved previous version. */
    val rollback: (CloneRecord) -> Unit = {},
    /** v1.4.1 #24: create a clone from a .mcdata file. */
    val createFromData: () -> Unit = {},
    /** v1.5.0 #47: apply a template / preset / recipes to many clones (empty list = pick in the sheet). */
    val applyMany: (List<CloneRecord>) -> Unit = {},
)

val LocalCloneUi = staticCompositionLocalOf<CloneUi> { error("CloneUi not provided") }
