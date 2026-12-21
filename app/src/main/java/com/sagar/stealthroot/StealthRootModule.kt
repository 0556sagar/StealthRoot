package com.sagar.stealthroot

import android.util.Log
import com.sagar.stealthroot.config.HiderConfig
import com.sagar.stealthroot.config.Prefs
import com.sagar.stealthroot.hooks.BuildPropHider
import com.sagar.stealthroot.hooks.FileHider
import com.sagar.stealthroot.hooks.MountHider
import com.sagar.stealthroot.hooks.PackageHider
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

/**
 * Modern Xposed API (libxposed API 102 / LSPosed 2.x) entry point, registered
 * via META-INF/xposed/java_init.list (NOT assets/xposed_init - that's the
 * legacy loader's mechanism and this class doesn't implement the legacy
 * interfaces). Do no real work before onPackageLoaded() is called - the
 * framework calls attachFramework() first and expects modules not to touch
 * anything before the lifecycle actually starts.
 *
 * Which apps this runs for at all is controlled by YOU, in LSPosed Manager ->
 * Modules -> StealthRoot -> Scope. Everything in here only ever executes
 * inside a process you explicitly ticked.
 */
class StealthRootModule : XposedModule() {

    override fun onPackageLoaded(param: PackageLoadedParam) {
        super.onPackageLoaded(param)

        val packageName = param.packageName
        if (packageName == HiderConfig.MODULE_PACKAGE_NAME) return

        val config = try {
            Prefs.load(packageName)
        } catch (t: Throwable) {
            log(Log.WARN, "StealthRoot", "could not read settings while loading $packageName, skipping", t)
            return
        }
        if (!config.masterEnabled) return

        val effectiveHiddenPaths = buildSet {
            if (config.hideSuBinaries) addAll(HiderConfig.SU_BINARY_PATHS)
            addAll(config.hiddenPaths)
        }

        if (effectiveHiddenPaths.isNotEmpty()) {
            guarded("file hooks") { FileHider.installHooks(this, effectiveHiddenPaths) }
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
                "paths=${effectiveHiddenPaths.size})"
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
