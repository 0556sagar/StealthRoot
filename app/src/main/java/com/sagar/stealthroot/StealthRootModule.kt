package com.sagar.stealthroot

import android.os.Process
import android.util.Log
import com.sagar.stealthroot.config.HiderConfig
import com.sagar.stealthroot.config.Prefs
import com.sagar.stealthroot.hooks.BuildPropHider
import com.sagar.stealthroot.hooks.FileHider
import com.sagar.stealthroot.hooks.MapsHider
import com.sagar.stealthroot.hooks.MountHider
import com.sagar.stealthroot.hooks.PackageHider
import com.sagar.stealthroot.hooks.ProcessHider
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.util.concurrent.atomic.AtomicBoolean

class StealthRootModule : XposedModule() {

    private val hooksInstalled = AtomicBoolean(false)

    override fun onPackageLoaded(param: PackageLoadedParam) {
        super.onPackageLoaded(param)

        val packageName = param.packageName
        if (packageName == HiderConfig.MODULE_PACKAGE_NAME) return

        if (Process.myUid() % 100000 < 10000) return

        val globalConfig = try {
            val remotePrefs = getRemotePreferences(HiderConfig.PREFS_NAME)
            Prefs.readFrom(remotePrefs)
        } catch (e: Exception) {
            log(Log.WARN, "StealthRoot", "remote prefs unavailable for $packageName, using defaults", e)
            HiderConfig()
        }

        // Per-app feature overrides: evaluate before checking masterEnabled so an app-specific
        // override can still enable the module even if globally disabled.
        val config = globalConfig.effectiveFor(packageName)
        if (!config.masterEnabled) return

        if (!hooksInstalled.compareAndSet(false, true)) return

        // One merged rule engine drives every file/folder hook: su binaries, custom paths,
        // recovery/sdcard/tmp/pty rules, and - when root-app hiding is also on - the on-disk
        // folders of every hidden package, so hiding an app hides its files too.
        val rules = HiderConfig.buildHideRules(config)

        if (!rules.isEmpty()) {
            guarded("file hooks") {
                FileHider.installHooks(this, param.defaultClassLoader, rules)
            }
            if (BuildConfig.DEBUG) {
                log(
                    Log.INFO,
                    "StealthRoot",
                    "File hooks installed for $packageName: ${rules.getNormalizedFixedPaths().size} fixed paths, ${rules.getHiddenApps().size} hidden apps"
                )
            }
        }
        // PackageHider always adds StealthRoot's own package, even when the user clears
        // the configurable hidden-package list. Keep this tied to the existing hideRootApps
        // feature switch, but do not require a non-empty user list.
        if (config.hideRootApps) {
            guarded("package-manager hooks") {
                PackageHider.installHooks(this, param.defaultClassLoader, config.hiddenPackages)
            }
            if (BuildConfig.DEBUG) {
                log(
                    Log.INFO,
                    "StealthRoot",
                    "Package hooks installed for $packageName: ${config.hiddenPackages.size} hidden packages"
                )
            }
        }
        if (config.hideSuBinaries) {
            guarded("process-exec hooks") {
                ProcessHider.installHooks(this) { executable ->
                    executable.substringAfterLast('/') == "su" || rules.isHidden(executable)
                }
            }
            if (BuildConfig.DEBUG) {
                log(
                    Log.INFO,
                    "StealthRoot",
                    "Process hooks installed for $packageName: su executable blocking enabled"
                )
            }
        }
        if (config.patchBuildTags) {
            guarded("Build field patch") { BuildPropHider.patch() }
            if (BuildConfig.DEBUG) {
                log(Log.INFO, "StealthRoot", "Build TAGS/FINGERPRINT patch enabled for $packageName")
            }
        }
        if (config.filterMounts) {
            guarded("mount filter") { MountHider.installHooks(this) }
            if (BuildConfig.DEBUG) {
                log(Log.INFO, "StealthRoot", "Mount filter enabled for $packageName")
            }
        }
        if (config.hideMapsEntries) {
            guarded("maps filter") { MapsHider.installHooks(this) }
            if (BuildConfig.DEBUG) {
                log(Log.INFO, "StealthRoot", "Maps filter enabled for $packageName")
            }
        }
        // nativeMountHiding has nothing to install here - it's read independently by the Zygisk
        // companion (see ui/NativeCompanionInstaller.kt), which has its own root-level copy of this same
        // per-app config. If the companion isn't installed (see ui/NativeCompanionInstaller.kt),
        // this flag simply has no effect.

        if (BuildConfig.DEBUG) {
            log(
                Log.INFO,
                "StealthRoot",
                "StealthRoot active in $packageName " +
                    "(su=${config.hideSuBinaries}, apps=${config.hideRootApps}, " +
                    "recovery=${config.hideRecoveryPaths}, sdcard=${config.hideNonStandardSdcard}, " +
                    "androidSub=${config.hideNonStandardAndroidSubfolders}, tmp=${config.hideLocalTmp}, " +
                    "pty=${config.hidePty}, buildTags=${config.patchBuildTags}, mounts=${config.filterMounts}, " +
                    "maps=${config.hideMapsEntries}, nativeMount=${config.nativeMountHiding}, " +
                    "customPaths=${config.hiddenPaths.size}, pkgs=${config.hiddenPackages.size}, " +
                    "override=${globalConfig.perAppOverrides.containsKey(packageName)})"
            )
        }
    }

    private inline fun guarded(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            log(Log.ERROR, "StealthRoot", "$what failed to install", e)
        }
    }
}