package com.sagar.stealthroot.config

/**
 * One snapshot of StealthRoot's settings. The UI (module process) and the
 * hook layer (every hooked target-app process) both build this same shape
 * from the same defaults, so there is exactly one place that defines what
 * "default" means.
 */
data class HiderConfig(
    val masterEnabled: Boolean = true,
    val hideSuBinaries: Boolean = true,
    val hideRootApps: Boolean = true,
    val patchBuildTags: Boolean = false,
    val filterMounts: Boolean = false,
    val hiddenPackages: Set<String> = DEFAULT_HIDDEN_PACKAGES,
    val hiddenPaths: Set<String> = DEFAULT_HIDDEN_PATHS,
) {
    companion object {
        const val MODULE_PACKAGE_NAME = "com.sagar.stealthroot"
        const val PREFS_NAME = "stealth_root_prefs"

        /**
         * su / busybox locations checked by most root-detection libraries
         * (RootBeer and similar all ship lists very close to this one).
         */
        val SU_BINARY_PATHS: Set<String> = setOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/system/sd/xbin/su",
            "/system/bin/failsafe/su",
            "/system/bin/.ext/.su",
            "/data/local/su",
            "/data/local/bin/su",
            "/data/local/xbin/su",
            "/su/bin/su",
            "/system/xbin/busybox",
            "/system/bin/magisk",
        )

        /**
         * Package names that should report as "not installed" to a hooked
         * app. Root-manager package names change across forks and versions -
         * add/remove freely from StealthRoot's own UI, this is only the
         * starting point.
         */
        val DEFAULT_HIDDEN_PACKAGES: Set<String> = setOf(
            "com.topjohnwu.magisk",
            "me.weishu.kernelsu",
            "com.rifsxd.ksunext",
            "me.bmax.apatch",
            MODULE_PACKAGE_NAME,
        )

        /** Common root/Magisk-related directories, beyond su binaries themselves. */
        val DEFAULT_HIDDEN_PATHS: Set<String> = setOf(
            "/data/adb",
            "/data/adb/magisk",
            "/data/adb/modules",
            "/data/adb/ksu",
            "/sbin/.magisk",
        )
    }
}
