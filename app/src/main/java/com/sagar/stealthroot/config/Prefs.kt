package com.sagar.stealthroot.config

import android.content.Context
import de.robv.android.xposed.XSharedPreferences

/**
 * Bridges settings between StealthRoot's own app process (which writes them
 * as a completely normal SharedPreferences file) and every *other*, hooked
 * app process (which reads them back through the legacy
 * de.robv.android.xposed.XSharedPreferences compat class). LSPosed 2.x still
 * supports XSharedPreferences for exactly this purpose even though hooking
 * itself has moved to the Modern API - see the AndroidManifest's
 * `xposedsharedprefs` meta-data flag, which is what makes this file
 * world-readable without the module ever calling the now-forbidden
 * Context.MODE_WORLD_READABLE.
 */
object Prefs {

    private const val KEY_MASTER = "master_enabled"
    private const val KEY_SU = "hide_su_binaries"
    private const val KEY_ROOT_APPS = "hide_root_apps"
    private const val KEY_BUILD_TAGS = "patch_build_tags"
    private const val KEY_MOUNTS = "filter_mounts"
    private const val KEY_PACKAGES = "hidden_packages"
    private const val KEY_PATHS = "hidden_paths"

    /** StealthRoot's own process only. */
    fun save(context: Context, config: HiderConfig) {
        context.getSharedPreferences(HiderConfig.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_MASTER, config.masterEnabled)
            .putBoolean(KEY_SU, config.hideSuBinaries)
            .putBoolean(KEY_ROOT_APPS, config.hideRootApps)
            .putBoolean(KEY_BUILD_TAGS, config.patchBuildTags)
            .putBoolean(KEY_MOUNTS, config.filterMounts)
            .putStringSet(KEY_PACKAGES, config.hiddenPackages)
            .putStringSet(KEY_PATHS, config.hiddenPaths)
            .apply()
    }

    /** StealthRoot's own process only. */
    fun loadLocal(context: Context): HiderConfig {
        val p = context.getSharedPreferences(HiderConfig.PREFS_NAME, Context.MODE_PRIVATE)
        return HiderConfig(
            masterEnabled = p.getBoolean(KEY_MASTER, true),
            hideSuBinaries = p.getBoolean(KEY_SU, true),
            hideRootApps = p.getBoolean(KEY_ROOT_APPS, true),
            patchBuildTags = p.getBoolean(KEY_BUILD_TAGS, false),
            filterMounts = p.getBoolean(KEY_MOUNTS, false),
            hiddenPackages = p.getStringSet(KEY_PACKAGES, HiderConfig.DEFAULT_HIDDEN_PACKAGES)
                ?: HiderConfig.DEFAULT_HIDDEN_PACKAGES,
            hiddenPaths = p.getStringSet(KEY_PATHS, HiderConfig.DEFAULT_HIDDEN_PATHS)
                ?: HiderConfig.DEFAULT_HIDDEN_PATHS,
        )
    }

    /**
     * Call only from inside a hooked target-app process, from
     * onPackageLoaded(). [callingPackage] is unused beyond being available
     * for a log line at the call site if you want one.
     */
    @Suppress("UNUSED_PARAMETER")
    @Throws(Throwable::class)
    fun load(callingPackage: String): HiderConfig {
        val xp = XSharedPreferences(HiderConfig.MODULE_PACKAGE_NAME, HiderConfig.PREFS_NAME)
        try {
            // Belt-and-suspenders on top of the manifest's xposedsharedprefs
            // flag. Some legacy API jars don't declare this method - if yours
            // doesn't compile, just delete this try block, the manifest flag
            // alone is normally enough under LSPosed 2.x.
            xp.makeWorldReadable()
        } catch (_: Throwable) {
            // ignored - fall back to whatever the manifest flag already set up
        }
        xp.reload()
        if (!xp.file.canRead()) {
            // No prefs written yet (StealthRoot's own app was never opened),
            // or we genuinely can't read them - use safe defaults rather than
            // silently installing nothing.
            return HiderConfig()
        }
        return HiderConfig(
            masterEnabled = xp.getBoolean(KEY_MASTER, true),
            hideSuBinaries = xp.getBoolean(KEY_SU, true),
            hideRootApps = xp.getBoolean(KEY_ROOT_APPS, true),
            patchBuildTags = xp.getBoolean(KEY_BUILD_TAGS, false),
            filterMounts = xp.getBoolean(KEY_MOUNTS, false),
            hiddenPackages = xp.getStringSet(KEY_PACKAGES, HiderConfig.DEFAULT_HIDDEN_PACKAGES)
                ?: HiderConfig.DEFAULT_HIDDEN_PACKAGES,
            hiddenPaths = xp.getStringSet(KEY_PATHS, HiderConfig.DEFAULT_HIDDEN_PATHS)
                ?: HiderConfig.DEFAULT_HIDDEN_PATHS,
        )
    }
}
