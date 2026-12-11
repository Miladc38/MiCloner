package com.milad.micloner.engine

import com.reandroid.arsc.chunk.xml.AndroidManifestBlock

/**
 * v1.4.0 android:sharedUserId handling (research/11).
 *  - REMOVE (default since 1.0): the clone gets its own UID. Safe for a fresh install.
 *  - RENAME (Lucky Patcher's "Change sharedUserId"): a clone-specific id, so clones of a vendor's app suite can still
 *    share one UID with each other when they are signed with the same key (Settings → shared key) — and never join
 *    the original's group (Android rejects that with INSTALL_FAILED_SHARED_USER_INCOMPATIBLE: different signer).
 *  - KEEP: leave it (only useful when nothing else with that id is installed).
 * Shared user ids are deprecated since API 29; Android 13+ also has sharedUserMaxSdkVersion (left as is).
 */
object SharedUserIds {
    const val REMOVE = "remove"
    const val RENAME = "rename"
    const val KEEP = "keep"

    fun renamed(value: String, newPkg: String, oldPkg: String = ""): String = when {
        oldPkg.isNotEmpty() && value.contains(oldPkg) -> value.replace(oldPkg, newPkg)
        else -> "$value.$newPkg"
    }

    fun apply(manifest: AndroidManifestBlock, mode: String, oldPkg: String, newPkg: String) {
        val root = manifest.manifestElement ?: return
        val attr = root.searchAttributeByResourceId(ManifestPatcher.ID_SHARED_USER_ID) ?: return
        when (mode) {
            KEEP -> Unit
            RENAME -> attr.valueAsString?.let { attr.setValueAsString(renamed(it, newPkg, oldPkg)) }
            else -> {
                root.removeAttributesWithId(ManifestPatcher.ID_SHARED_USER_ID)
                root.removeAttributesWithId(ManifestPatcher.ID_SHARED_USER_LABEL)
            }
        }
    }
}
