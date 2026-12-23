package com.sagar.stealthroot.config

data class HiderConfig(
    val masterEnabled: Boolean = true,
    val hideSuBinaries: Boolean = true,
    val hideRootApps: Boolean = true,
    val patchBuildTags: Boolean = false,
    val filterMounts: Boolean = false,
    val hideRecoveryPaths: Boolean = true,
    val hideNonStandardSdcard: Boolean = false,
    val hideNonStandardAndroidSubfolders: Boolean = true,
    val hideLocalTmp: Boolean = true,
    val hidePty: Boolean = false,
    // Roadmap: "Hide /proc/[pid]/maps entries referencing injected libraries" - see
    // hooks/MapsHider.kt. Off by default: like filterMounts, only turn on for apps where you've
    // actually seen a maps-scanning check, since it's the same Java-hooking approach (and the same
    // honest limitation) as MountHider.
    val hideMapsEntries: Boolean = false,
    // Roadmap: "Zygisk/native companion for non-Java checks (mount namespace, raw syscalls)" -
    // enables the companion.cpp Zygisk module's mount-unmounting for this process, on top of
    // whatever the Java hooks above already do. Requires the native companion to actually be
    // installed as a Magisk/KernelSU module (see ui/NativeCompanionInstaller.kt) - this toggle is
    // inert without it. Off by default since it's a bigger, more invasive change than a Java hook.
    val nativeMountHiding: Boolean = false,
    val hiddenPackages: Set<String> = DEFAULT_HIDDEN_PACKAGES,
    val hiddenPaths: Set<String> = DEFAULT_HIDDEN_PATHS,
    val allowedSdcardFolders: Set<String> = emptySet(),
    // Roadmap: "Per-app feature overrides instead of one global config". Keyed by package name;
    // see AppOverride for what each entry can pin versus inherit from the fields above.
    val perAppOverrides: Map<String, AppOverride> = emptyMap(),
) {
    /**
     * Applies [perAppOverrides]`[packageName]` on top of the global toggles, field by field
     * (`null` in the override = keep the global value). [StealthRootModule] calls this once per
     * hooked process, right after loading the global config, and builds every hook from the
     * result instead of from `this` directly - so a per-app override is really just "the config
     * this one process sees is slightly different," with no change needed anywhere hooks are
     * installed.
     */
    fun effectiveFor(packageName: String): HiderConfig {
        val o = perAppOverrides[packageName] ?: return this
        return copy(
            hideSuBinaries = o.hideSuBinaries ?: hideSuBinaries,
            hideRootApps = o.hideRootApps ?: hideRootApps,
            patchBuildTags = o.patchBuildTags ?: patchBuildTags,
            filterMounts = o.filterMounts ?: filterMounts,
            hidePty = o.hidePty ?: hidePty,
            hideMapsEntries = o.hideMapsEntries ?: hideMapsEntries,
            nativeMountHiding = o.nativeMountHiding ?: nativeMountHiding,
        )
    }
    companion object {
        const val MODULE_PACKAGE_NAME = "com.sagar.stealthroot"
        const val PREFS_NAME = "stealth_root_prefs"

        val SU_BINARY_PATHS: Set<String> = setOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/vendor/bin/su",
            "/system/sd/xbin/su",
            "/system/bin/failsafe/su",
            "/data/local/su",
            "/data/local/bin/su",
            "/data/local/xbin/su",
            "/system/xbin/daemonsu",
            "/system/xbin/sugote",
            "/system/xbin/busybox",
            "/data/adb/magisk",
            "/data/adb/ksu",
            "/data/adb/ap",
        )

        val DEFAULT_HIDDEN_PACKAGES: Set<String> = setOf(
            "com.topjohnwu.magisk",
            "io.github.huskydg.magisk",
            "me.weishu.kernelsu",
            "com.rifsxd.ksunext",
            "me.bmax.apatch",
            "eu.chainfire.supersu",
            "com.koushikdutta.superuser",
            "com.noshufou.android.su",
            "com.thirdparty.superuser",
            "com.yellowes.su",
            "com.kingroot.kinguser",
            "com.kingo.root",
            "com.zhiqupk.root.global",
            "com.alephzain.framaroot",
            "com.saurik.substrate",
            "de.robv.android.xposed.installer",
            "org.meowcat.edxposed.manager",
            "org.lsposed.manager",
            "io.github.lsposed.manager",
            "stericson.busybox",
            "com.sagar.stealthroot",
        )

        val DEFAULT_HIDDEN_PATHS: Set<String> = setOf(
            "/data/adb/modules",
            "/sbin/.magisk",
            "/debug_ramdisk/.magisk",
        )

        /**
         * Maps a [HiderConfig] onto the [HideRules] engine [com.sagar.stealthroot.hooks.FileHider] runs:
         * su-binary paths (if enabled) and custom paths are always fixed matches; when root-app hiding
         * is also on, every hidden package's on-disk folders are folded in too, so hiding an app and
         * hiding its files stay in sync instead of needing to be configured twice.
         */
        fun buildHideRules(config: HiderConfig): HideRules {
            val fixedPaths = buildSet {
                if (config.hideSuBinaries) addAll(SU_BINARY_PATHS)
                addAll(config.hiddenPaths)
            }
            val appPaths = if (config.hideRootApps) config.hiddenPackages else emptySet()
            return HideRules(
                fixedPaths = fixedPaths,
                hideRecovery = config.hideRecoveryPaths,
                hideNonStandardSdcard = config.hideNonStandardSdcard,
                allowedSdcardFolders = config.allowedSdcardFolders,
                hideNonStandardAndroidSubfolders = config.hideNonStandardAndroidSubfolders,
                hideLocalTmp = config.hideLocalTmp,
                hidePty = config.hidePty,
                hiddenApps = appPaths,
            )
        }
    }
}
