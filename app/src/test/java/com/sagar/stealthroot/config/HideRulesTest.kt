package com.sagar.stealthroot.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Roadmap: "Unit tests for FileHider's path-matching" - HideRules is the actual engine behind
 * that matching (FileHider itself is a thin layer of reflection hooks with no logic of its own),
 * and is deliberately plain-JVM (see its class doc), so these run with plain JUnit - no
 * Robolectric/instrumentation needed.
 */
class HideRulesTest {

    private fun rules(
        fixedPaths: Set<String> = emptySet(),
        hideRecovery: Boolean = false,
        hideNonStandardSdcard: Boolean = false,
        allowedSdcardFolders: Set<String> = emptySet(),
        hideNonStandardAndroidSubfolders: Boolean = false,
        hideLocalTmp: Boolean = false,
        hidePty: Boolean = false,
        hiddenApps: Set<String> = emptySet(),
    ) = HideRules(
        fixedPaths = fixedPaths,
        hideRecovery = hideRecovery,
        hideNonStandardSdcard = hideNonStandardSdcard,
        allowedSdcardFolders = allowedSdcardFolders,
        hideNonStandardAndroidSubfolders = hideNonStandardAndroidSubfolders,
        hideLocalTmp = hideLocalTmp,
        hidePty = hidePty,
        hiddenApps = hiddenApps,
    )

    // --- isEmpty() -------------------------------------------------------------------------

    @Test
    fun `isEmpty is true when every rule is off and there is nothing to hide`() {
        assertTrue(rules().isEmpty())
    }

    @Test
    fun `isEmpty is false when there is a fixed path`() {
        assertFalse(rules(fixedPaths = setOf("/system/bin/su")).isEmpty())
    }

    @Test
    fun `isEmpty is false when there are hidden apps`() {
        assertFalse(rules(hiddenApps = setOf("com.topjohnwu.magisk")).isEmpty())
    }

    @Test
    fun `isEmpty is false when any boolean rule alone is on`() {
        assertFalse(rules(hideRecovery = true).isEmpty())
        assertFalse(rules(hideNonStandardSdcard = true).isEmpty())
        assertFalse(rules(hideNonStandardAndroidSubfolders = true).isEmpty())
        assertFalse(rules(hideLocalTmp = true).isEmpty())
        assertFalse(rules(hidePty = true).isEmpty())
    }

    // --- fixed paths (su binaries / custom user paths) --------------------------------------

    @Test
    fun `fixed path is hidden exactly`() {
        val r = rules(fixedPaths = setOf("/system/bin/su"))
        assertTrue(r.isHidden("/system/bin/su"))
    }

    @Test
    fun `fixed path's children are hidden too`() {
        val r = rules(fixedPaths = setOf("/data/adb/magisk"))
        assertTrue(r.isHidden("/data/adb/magisk/busybox"))
        assertTrue(r.isHidden("/data/adb/magisk/bin/su"))
    }

    @Test
    fun `sibling of a fixed path is not hidden by prefix confusion`() {
        // "/data/adb/magisk" must not accidentally match "/data/adb/magisk_other".
        val r = rules(fixedPaths = setOf("/data/adb/magisk"))
        assertFalse(r.isHidden("/data/adb/magisk_other"))
        assertFalse(r.isHidden("/data/adb/magisktmp"))
    }

    @Test
    fun `unrelated path is not hidden`() {
        val r = rules(fixedPaths = setOf("/system/bin/su"))
        assertFalse(r.isHidden("/system/bin/sh"))
        assertFalse(r.isHidden("/sdcard/DCIM/photo.jpg"))
    }

    @Test
    fun `non-absolute or too-short paths are never hidden`() {
        val r = rules(fixedPaths = setOf("/system/bin/su"))
        assertFalse(r.isHidden(null))
        assertFalse(r.isHidden(""))
        assertFalse(r.isHidden("/"))
        assertFalse(r.isHidden("relative/path"))
    }

    // --- custom-recovery leftovers -----------------------------------------------------------

    @Test
    fun `recovery absolute paths hidden only when enabled`() {
        val on = rules(hideRecovery = true)
        val off = rules(hideRecovery = false)
        assertTrue(on.isHidden("/sbin/twrp"))
        assertTrue(on.isHidden("/twres"))
        assertTrue(on.isHidden("/system/bin/twrp"))
        assertFalse(off.isHidden("/sbin/twrp"))
    }

    @Test
    fun `recovery folders on internal storage hidden only when enabled`() {
        val on = rules(hideRecovery = true)
        assertTrue(on.isHidden("/sdcard/TWRP"))
        assertTrue(on.isHidden("/sdcard/TWRP/backup.win"))
        assertTrue(on.isHidden("/storage/emulated/0/OrangeFox"))
        assertFalse(rules(hideRecovery = false).isHidden("/sdcard/TWRP"))
    }

    // --- non-standard /sdcard top-level folders ----------------------------------------------

    @Test
    fun `standard sdcard folders are never hidden by the non-standard rule`() {
        val r = rules(hideNonStandardSdcard = true)
        for (folder in HideRules.STANDARD_SDCARD) {
            assertFalse("$folder should stay visible", r.isHidden("/sdcard/$folder"))
        }
    }

    @Test
    fun `non-standard sdcard folder is hidden unless allow-listed`() {
        val hidden = rules(hideNonStandardSdcard = true)
        val allowed = rules(hideNonStandardSdcard = true, allowedSdcardFolders = setOf("Telegram"))
        assertTrue(hidden.isHidden("/sdcard/Telegram"))
        assertFalse(allowed.isHidden("/sdcard/Telegram"))
        // Allow-list matching is case-insensitive.
        assertFalse(allowed.isHidden("/sdcard/telegram/Images"))
    }

    @Test
    fun `non-standard sdcard rule is off by default`() {
        assertFalse(rules().isHidden("/sdcard/SomeRandomFolder"))
    }

    // --- non-standard Android/ subfolders -----------------------------------------------------

    @Test
    fun `standard Android subfolders are never hidden`() {
        val r = rules(hideNonStandardAndroidSubfolders = true)
        assertFalse(r.isHidden("/sdcard/Android/data/com.example"))
        assertFalse(r.isHidden("/sdcard/Android/obb/com.example"))
        assertFalse(r.isHidden("/sdcard/Android/media/com.example"))
    }

    @Test
    fun `non-standard Android subfolder is hidden when enabled`() {
        val r = rules(hideNonStandardAndroidSubfolders = true)
        assertTrue(r.isHidden("/sdcard/Android/secret_dumps"))
        assertTrue(r.isHidden("/sdcard/Android/secret_dumps/file.bin"))
    }

    // --- /data/local/tmp -----------------------------------------------------------------------

    @Test
    fun `local tmp and its children are hidden only when enabled`() {
        val on = rules(hideLocalTmp = true)
        val off = rules(hideLocalTmp = false)
        assertTrue(on.isHidden("/data/local/tmp"))
        assertTrue(on.isHidden("/data/local/tmp/payload.sh"))
        assertFalse(off.isHidden("/data/local/tmp"))
        // Must not match a differently-named sibling.
        assertFalse(on.isHidden("/data/local/tmpfs"))
    }

    // --- suspicious PTYs -----------------------------------------------------------------------

    @Test
    fun `numeric pty is hidden only when enabled`() {
        val on = rules(hidePty = true)
        assertTrue(on.isHidden("/dev/pts/5"))
        assertTrue(on.isHidden("/dev/pts/123"))
        assertFalse(rules(hidePty = false).isHidden("/dev/pts/5"))
    }

    @Test
    fun `non-numeric pty-like path is left alone`() {
        val on = rules(hidePty = true)
        assertFalse(on.isHidden("/dev/pts/ptmx"))
        assertFalse(on.isHidden("/dev/ptmx"))
    }

    // --- hidden-app on-disk folders --------------------------------------------------------

    @Test
    fun `data data folder of a hidden app is hidden`() {
        val r = rules(hiddenApps = setOf("com.topjohnwu.magisk"))
        assertTrue(r.isHidden("/data/data/com.topjohnwu.magisk"))
        assertTrue(r.isHidden("/data/data/com.topjohnwu.magisk/databases/x.db"))
        assertFalse(r.isHidden("/data/data/com.other.app"))
    }

    @Test
    fun `per-user data folder of a hidden app is hidden`() {
        val r = rules(hiddenApps = setOf("com.topjohnwu.magisk"))
        assertTrue(r.isHidden("/data/user/0/com.topjohnwu.magisk"))
        assertTrue(r.isHidden("/data/user_de/0/com.topjohnwu.magisk/cache"))
        assertFalse(r.isHidden("/data/user/0/com.other.app"))
        // Non-numeric "user id" segment must not match.
        assertFalse(r.isHidden("/data/user/abc/com.topjohnwu.magisk"))
    }

    @Test
    fun `apk folder of a hidden app is hidden, old and new layouts`() {
        val r = rules(hiddenApps = setOf("com.topjohnwu.magisk"))
        // Pre-Android-11 layout: /data/app/<pkg>-<n>
        assertTrue(r.isHidden("/data/app/com.topjohnwu.magisk-1"))
        // Android 11+ layout: /data/app/~~<random>/<pkg>-<random>
        assertTrue(r.isHidden("/data/app/~~AbCdEf==/com.topjohnwu.magisk-XyZ=="))
        assertFalse(r.isHidden("/data/app/com.other.app-1"))
    }

    @Test
    fun `sdcard Android data obb media folder of a hidden app is hidden`() {
        val r = rules(hiddenApps = setOf("com.topjohnwu.magisk"))
        assertTrue(r.isHidden("/sdcard/Android/data/com.topjohnwu.magisk"))
        assertTrue(r.isHidden("/sdcard/Android/data/com.topjohnwu.magisk/files"))
        assertTrue(r.isHidden("/sdcard/Android/obb/com.topjohnwu.magisk"))
        assertTrue(r.isHidden("/sdcard/Android/media/com.topjohnwu.magisk"))
        assertFalse(r.isHidden("/sdcard/Android/data/com.other.app"))
    }

    @Test
    fun `hidden-app rule does nothing when hiddenApps is empty`() {
        val r = rules(hiddenApps = emptySet())
        assertFalse(r.isHidden("/data/data/com.topjohnwu.magisk"))
    }

    // --- isHiddenChild convenience -----------------------------------------------------------

    @Test
    fun `isHiddenChild joins parent and name before checking`() {
        val r = rules(fixedPaths = setOf("/data/adb/magisk"))
        assertTrue(r.isHiddenChild("/data/adb", "magisk"))
        assertFalse(r.isHiddenChild("/data/adb", "notmagisk"))
    }

    @Test
    fun `isHiddenChild handles a parent path that already ends with a slash`() {
        val r = rules(fixedPaths = setOf("/data/adb/magisk"))
        assertTrue(r.isHiddenChild("/data/adb/", "magisk"))
    }

    // --- normalize() -----------------------------------------------------------------------

    @Test
    fun `normalize collapses double slashes`() {
        assertEquals("/a/b", HideRules.normalize("/a//b"))
    }

    @Test
    fun `normalize collapses current-directory segments`() {
        assertEquals("/a/b", HideRules.normalize("/a/./b"))
    }

    @Test
    fun `normalize resolves parent-directory segments`() {
        assertEquals("/a/c", HideRules.normalize("/a/b/../c"))
    }

    @Test
    fun `normalize strips a trailing slash`() {
        assertEquals("/a/b", HideRules.normalize("/a/b/"))
    }

    @Test
    fun `normalize of root-only path stays root`() {
        assertEquals("/", HideRules.normalize("/"))
    }

    @Test
    fun `normalize leaves an already-clean path untouched`() {
        assertEquals("/a/b/c", HideRules.normalize("/a/b/c"))
    }

    @Test
    fun `fixed path matching is normalization-aware`() {
        // A caller passing an un-normalized path should still match a normalized fixed path.
        val r = rules(fixedPaths = setOf("/data/adb/magisk"))
        assertTrue(r.isHidden("/data//adb/./magisk"))
    }
}
