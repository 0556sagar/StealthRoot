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

        // One merged rule engine drives every file/folder hook: su binaries, custom paths,
        // recovery/sdcard/tmp/pty rules, and - when root-app hiding is also on - the on-disk
        // folders of every hidden package, so hiding an app hides its files too.
        val rules = HiderConfig.buildHideRules(config)

        if (!rules.isEmpty()) {
            guarded("file hooks") {
                FileHider.installHooks(this, param.defaultClassLoader, rules)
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
                "recovery=${config.hideRecoveryPaths}, sdcard=${config.hideNonStandardSdcard}, " +
                "androidSub=${config.hideNonStandardAndroidSubfolders}, tmp=${config.hideLocalTmp}, " +
                "pty=${config.hidePty}, buildTags=${config.patchBuildTags}, mounts=${config.filterMounts}, " +
                "customPaths=${config.hiddenPaths.size}, pkgs=${config.hiddenPackages.size})"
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
