package com.sagar.stealthroot.config

import android.content.Context
import android.content.SharedPreferences

object Prefs {

    private const val KEY_MASTER = "master_enabled"
    private const val KEY_SU_BINARIES = "hide_su_binaries"
    private const val KEY_ROOT_APPS = "hide_root_apps"
    private const val KEY_BUILD_TAGS = "patch_build_tags"
    private const val KEY_MOUNTS = "filter_mounts"
    private const val KEY_RECOVERY = "hide_recovery_paths"
    private const val KEY_SDCARD_NONSTD = "hide_nonstandard_sdcard"
    private const val KEY_ANDROID_NONSTD = "hide_nonstandard_android"
    private const val KEY_LOCAL_TMP = "hide_local_tmp"
    private const val KEY_PTY = "hide_pty"
    private const val KEY_MAPS = "hide_maps_entries"
    private const val KEY_NATIVE_MOUNT = "native_mount_hiding"
    private const val KEY_HIDDEN_PACKAGES = "hidden_packages"
    private const val KEY_HIDDEN_PATHS = "hidden_paths"
    private const val KEY_ALLOWED_SDCARD = "allowed_sdcard_folders"
    private const val KEY_PER_APP_OVERRIDES = "per_app_overrides"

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
            .putBoolean(KEY_RECOVERY, config.hideRecoveryPaths)
            .putBoolean(KEY_SDCARD_NONSTD, config.hideNonStandardSdcard)
            .putBoolean(KEY_ANDROID_NONSTD, config.hideNonStandardAndroidSubfolders)
            .putBoolean(KEY_LOCAL_TMP, config.hideLocalTmp)
            .putBoolean(KEY_PTY, config.hidePty)
            .putBoolean(KEY_MAPS, config.hideMapsEntries)
            .putBoolean(KEY_NATIVE_MOUNT, config.nativeMountHiding)
            .putStringSet(KEY_HIDDEN_PACKAGES, config.hiddenPackages)
            .putStringSet(KEY_HIDDEN_PATHS, config.hiddenPaths)
            .putStringSet(KEY_ALLOWED_SDCARD, config.allowedSdcardFolders)
            .putStringSet(KEY_PER_APP_OVERRIDES, AppOverride.encodeAll(config.perAppOverrides))
            .apply()
    }

    fun readFrom(sp: SharedPreferences): HiderConfig = HiderConfig(
        masterEnabled = sp.getBoolean(KEY_MASTER, true),
        hideSuBinaries = sp.getBoolean(KEY_SU_BINARIES, true),
        hideRootApps = sp.getBoolean(KEY_ROOT_APPS, true),
        patchBuildTags = sp.getBoolean(KEY_BUILD_TAGS, false),
        filterMounts = sp.getBoolean(KEY_MOUNTS, false),
        hideRecoveryPaths = sp.getBoolean(KEY_RECOVERY, true),
        hideNonStandardSdcard = sp.getBoolean(KEY_SDCARD_NONSTD, false),
        hideNonStandardAndroidSubfolders = sp.getBoolean(KEY_ANDROID_NONSTD, true),
        hideLocalTmp = sp.getBoolean(KEY_LOCAL_TMP, true),
        hidePty = sp.getBoolean(KEY_PTY, false),
        hideMapsEntries = sp.getBoolean(KEY_MAPS, false),
        nativeMountHiding = sp.getBoolean(KEY_NATIVE_MOUNT, false),
        hiddenPackages = sp.getStringSet(KEY_HIDDEN_PACKAGES, null)?.toSet()
            ?: HiderConfig.DEFAULT_HIDDEN_PACKAGES,
        hiddenPaths = sp.getStringSet(KEY_HIDDEN_PATHS, null)?.toSet()
            ?: HiderConfig.DEFAULT_HIDDEN_PATHS,
        allowedSdcardFolders = sp.getStringSet(KEY_ALLOWED_SDCARD, null)?.toSet() ?: emptySet(),
        perAppOverrides = AppOverride.decodeAll(sp.getStringSet(KEY_PER_APP_OVERRIDES, null)),
    )
}
