package com.sagar.stealthroot.config

import android.content.Context
import android.content.SharedPreferences

object Prefs {

    private const val KEY_MASTER = "master_enabled"
    private const val KEY_SU_BINARIES = "hide_su_binaries"
    private const val KEY_ROOT_APPS = "hide_root_apps"
    private const val KEY_BUILD_TAGS = "patch_build_tags"
    private const val KEY_MOUNTS = "filter_mounts"
    private const val KEY_HIDDEN_PACKAGES = "hidden_packages"
    private const val KEY_HIDDEN_PATHS = "hidden_paths"

    private fun appPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(HiderConfig.PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): HiderConfig = readFrom(appPrefs(context))

    fun save(context: Context, config: HiderConfig) {
        appPrefs(context).edit()
            .putBoolean(KEY_MASTER, config.masterEnabled)
            .putBoolean(KEY_SU_BINARIES, config.hideSuBinaries)
            .putBoolean(KEY_ROOT_APPS, config.hideRootApps)
            .putBoolean(KEY_BUILD_TAGS, config.patchBuildTags)
            .putBoolean(KEY_MOUNTS, config.filterMounts)
            .putStringSet(KEY_HIDDEN_PACKAGES, config.hiddenPackages)
            .putStringSet(KEY_HIDDEN_PATHS, config.hiddenPaths)
            .apply()
    }

    fun readFrom(sp: SharedPreferences): HiderConfig = HiderConfig(
        masterEnabled = sp.getBoolean(KEY_MASTER, true),
        hideSuBinaries = sp.getBoolean(KEY_SU_BINARIES, true),
        hideRootApps = sp.getBoolean(KEY_ROOT_APPS, true),
        patchBuildTags = sp.getBoolean(KEY_BUILD_TAGS, false),
        filterMounts = sp.getBoolean(KEY_MOUNTS, false),
        hiddenPackages = sp.getStringSet(KEY_HIDDEN_PACKAGES, null)?.toSet()
            ?: HiderConfig.DEFAULT_HIDDEN_PACKAGES,
        hiddenPaths = sp.getStringSet(KEY_HIDDEN_PATHS, null)?.toSet()
            ?: HiderConfig.DEFAULT_HIDDEN_PATHS,
    )
}
