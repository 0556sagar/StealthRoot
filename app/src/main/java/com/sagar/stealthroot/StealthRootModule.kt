package com.sagar.stealthroot

import android.os.Process
import android.util.Log
import com.sagar.stealthroot.config.HiderConfig
import com.sagar.stealthroot.config.Prefs
import com.sagar.stealthroot.hooks.BuildPropHider
import com.sagar.stealthroot.hooks.FileHider
import com.sagar.stealthroot.hooks.MountHider
import com.sagar.stealthroot.hooks.PackageHider
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

class StealthRootModule : XposedModule() {

    override fun onPackageLoaded(param: PackageLoadedParam) {
        super.onPackageLoaded(param)

        val packageName = param.packageName
        if (packageName == HiderConfig.MODULE_PACKAGE_NAME) return

        if (Process.myUid() % 100000 < 10000) return

        val config = try {
            val remotePrefs = getRemotePreferences(HiderConfig.PREFS_NAME)
            Prefs.readFrom(remotePrefs)
        } catch (t: Throwable) {
            log(Log.WARN, "StealthRoot", "remote prefs unavailable for $packageName, using defaults", t)
            HiderConfig()
        }

        if (!config.masterEnabled) return

        val effectiveHiddenPaths = buildSet {
            if (config.hideSuBinaries) addAll(HiderConfig.SU_BINARY_PATHS)
            addAll(config.hiddenPaths)
        }

        if (effectiveHiddenPaths.isNotEmpty()) {
            guarded("file hooks") {
                FileHider.installHooks(this, param.defaultClassLoader, effectiveHiddenPaths)
            }
        }
        if (config.hideRootApps && config.hiddenPackages.isNotEmpty()) {
            guarded("package-manager hooks") {
                PackageHider.installHooks(this, param.defaultClassLoader, config.hiddenPackages)
            }
        }
        if (config.patchBuildTags) {
            guarded("Build field patch") { BuildPropHider.patch() }
        }
        if (config.filterMounts) {
            guarded("mount filter") { MountHider.installHooks(this) }
        }

        log(
            Log.INFO,
            "StealthRoot",
            "StealthRoot active in $packageName " +
                "(su=${config.hideSuBinaries}, apps=${config.hideRootApps}, " +
                "buildTags=${config.patchBuildTags}, mounts=${config.filterMounts}, " +
                "paths=${effectiveHiddenPaths.size}, pkgs=${config.hiddenPackages.size})"
        )
    }

    private inline fun guarded(what: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            log(Log.ERROR, "StealthRoot", "$what failed to install", t)
        }
    }
}
