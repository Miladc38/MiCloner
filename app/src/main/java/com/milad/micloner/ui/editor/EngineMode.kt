package com.milad.micloner.ui.editor

import com.milad.micloner.engine.EngineAdvisor

/**
 * v1.7.2: cloning is one method for the user. Internally a clone is built either as a full repackage or with the
 * Loader (manifest renamed, code untouched, names mapped at runtime) for apps whose code must stay as it is; the
 * pre-scan ([EngineAdvisor]) decides for a new clone, and an existing clone keeps the engine it was built with so
 * its updates install over it.
 */
object EngineMode {
    const val MODE_REPACKAGE = "repackage"
    const val MODE_LOADER = "loader"

    /** Loader clones need the helper stub, which needs Android 9+. */
    val loaderAvailable: Boolean get() = android.os.Build.VERSION.SDK_INT >= 28

    /** [existingLoader]: the clone's own engine when it already exists (null for a new clone). */
    fun effective(existingLoader: Boolean?, advice: EngineAdvisor.Advice?): String = when {
        existingLoader != null -> if (existingLoader && loaderAvailable) MODE_LOADER else MODE_REPACKAGE
        advice?.engine == EngineAdvisor.Engine.LOADER && loaderAvailable -> MODE_LOADER
        else -> MODE_REPACKAGE
    }
}
