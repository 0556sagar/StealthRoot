package com.sagar.stealthroot.config

import java.util.Locale

/**
 * Pure-Kotlin path/app visibility rule engine - no Android or Xposed
 * dependencies, so it is cheap to call from hot hook paths and easy to
 * unit-test on a plain JVM.
 *
 * Folds together everything StealthRoot can hide a path for:
 *  - su binaries and other fixed root-tooling paths, plus any custom paths
 *    the user adds (StealthRoot's original feature set)
 *  - custom-recovery leftovers (TWRP / Fox / OrangeFox)
 *  - non-standard top-level /sdcard folders (an allow-list covers the rest)
 *  - non-standard Android/<x> subfolders under /sdcard
 *  - /data/local/tmp
 *  - suspicious PTYs (/dev/pts/<n>)
 *  - the on-disk traces of apps hidden from PackageManager - their
 *    /data/data, /data/user[_de]/<n>, /data/app/... and
 *    Android/{data,obb,media}/<pkg> folders - so "hide this app" and
 *    "hide this app's files" are one switch instead of two.
 *
 * The path-classification rules (2-6 above) are ported from RootFileHider's
 * own HideRules (github.com/0556sagar/RootFileHider). The idea that a hidden
 * app's visibility is decided by its on-disk footprint, not just its
 * PackageManager entry, follows Hide My Device
 * (github.com/imkamaran/HideMyDevice, MIT, (c) 2026 Kamaran Raheem).
 */
class HideRules(
    fixedPaths: Set<String>,
    private val hideRecovery: Boolean,
    private val hideNonStandardSdcard: Boolean,
    allowedSdcardFolders: Set<String>,
    private val hideNonStandardAndroidSubfolders: Boolean,
    private val hideLocalTmp: Boolean,
    private val hidePty: Boolean,
    private val hiddenApps: Set<String>,
) {
    private val normalizedFixedPaths: Set<String> = fixedPaths.mapNotNull(::normalizeOrNull).toHashSet()
    private val fixedPrefixes: List<String> = normalizedFixedPaths.map { "$it/" }
    private val allowedFoldersLc: Set<String> = allowedSdcardFolders.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }

    /** True when every rule is off and there is nothing to hide. Lets callers skip installing hooks entirely. */
    fun isEmpty(): Boolean =
        normalizedFixedPaths.isEmpty() && hiddenApps.isEmpty() && !hideRecovery &&
            !hideNonStandardSdcard && !hideNonStandardAndroidSubfolders && !hideLocalTmp && !hidePty

    /** Convenience for directory-listing hooks: is `name` inside `parentPath` something that must be filtered out? */
    fun isHiddenChild(parentPath: String, name: String): Boolean {
        val child = if (parentPath.endsWith("/")) "$parentPath$name" else "$parentPath/$name"
        return isHidden(child)
    }

    fun isHidden(rawPath: String?): Boolean {
        if (rawPath == null || rawPath.length < 2 || rawPath[0] != '/') return false
        // Normalize sdcard root aliases so /sdcard/foo and /storage/emulated/0/foo match the same hidden paths
        val p = normalizeSdcardPath(normalize(rawPath))

        // 1. su binaries / custom user-added paths
        if (p in normalizedFixedPaths) return true
        if (fixedPrefixes.any { p.startsWith(it) }) return true

        // 2. custom-recovery leftovers at fixed absolute locations
        if (hideRecovery && RECOVERY_ABS_PATHS.any { isSameOrChild(p, it) }) return true

        // 3. /data/local/tmp
        if (hideLocalTmp && isSameOrChild(p, "/data/local/tmp")) return true

        // 4. suspicious PTYs (/dev/pts/<n>)
        if (hidePty && p.startsWith("/dev/pts/")) {
            val rest = p.substring(9)
            val end = rest.indexOf('/')
            val idPart = if (end < 0) rest else rest.substring(0, end)
            if (isDigits(idPart)) return true
        }

        // 5. data / apk / obb / media folders belonging to a hidden app
        if (hiddenApps.isNotEmpty() && isHiddenAppPath(p)) return true

        // 6. internal-storage rules (recovery dirs, non-standard top-level folders, non-standard Android/ subfolders)
        if (hideRecovery || hideNonStandardSdcard || hideNonStandardAndroidSubfolders) {
            val rel = sdcardRelative(p)
            if (!rel.isNullOrEmpty()) {
                val slash = rel.indexOf('/')
                val top = (if (slash < 0) rel else rel.substring(0, slash)).lowercase(Locale.ROOT)

                if (hideRecovery && top in RECOVERY_DIRS_LC) return true
                if (hideNonStandardSdcard && top !in STANDARD_SDCARD_LC && top !in allowedFoldersLc) return true
                if (hideNonStandardAndroidSubfolders && slash >= 0 && top == "android") {
                    val restRel = rel.substring(slash + 1)
                    val s2 = restRel.indexOf('/')
                    val sub = (if (s2 < 0) restRel else restRel.substring(0, s2)).lowercase(Locale.ROOT)
                    if (sub.isNotEmpty() && sub !in STANDARD_ANDROID_LC) return true
                }
            }
        }
        return false
    }

    /**
     * Folders that give away an installed package: /data/data/<pkg>,
     * /data/user[_de]/<n>/<pkg>, /data/app/.../<pkg>-<hash>, and
     * Android/{data,obb,media}/<pkg> on internal storage.
     */
    private fun isHiddenAppPath(p: String): Boolean {
        if (p.startsWith("/data/")) {
            val r = p.substring(6)
            if (r.startsWith("data/")) {
                return segment(r, 5) in hiddenApps
            }
            if (r.startsWith("user/") || r.startsWith("user_de/")) {
                val s = r.indexOf('/') + 1
                val e = r.indexOf('/', s)
                return e > 0 && isDigits(r.substring(s, e)) && segment(r, e + 1) in hiddenApps
            }
            if (r.startsWith("app/")) {
                // /data/app/<pkg>-<n> (old) or /data/app/~~<rnd>/<pkg>-<rnd> (Android 11+)
                var from = 4
                var depth = 0
                while (depth < 2 && from < r.length) {
                    val seg = segment(r, from)
                    val dash = seg.indexOf('-')
                    val pkg = if (dash > 0) seg.substring(0, dash) else seg
                    if (pkg in hiddenApps) return true
                    from += seg.length + 1
                    depth++
                }
            }
            return false
        }
        val rel = sdcardRelative(p) ?: return false
        val a = rel.indexOf('/')
        if (a < 0 || !rel.substring(0, a).equals("Android", ignoreCase = true)) return false
        val b = rel.indexOf('/', a + 1)
        if (b < 0) return false
        val kind = rel.substring(a + 1, b).lowercase(Locale.ROOT)
        if (kind !in STANDARD_ANDROID_LC) return false
        return segment(rel, b + 1) in hiddenApps
    }

    companion object {
        /** Standard top-level folders of internal storage (also shown in the UI as the allow-list baseline). */
        val STANDARD_SDCARD: Array<String> = arrayOf(
            "Alarms", "Android", "Audiobooks", "DCIM", "Documents", "Download", "Movies", "Music",
            "Notifications", "Pictures", "Podcasts", "Recordings", "Ringtones", "MIUI",
        )
        val STANDARD_ANDROID: Array<String> = arrayOf("data", "media", "obb")
        val RECOVERY_SDCARD_DIRS: Array<String> = arrayOf("TWRP", "Fox", "OrangeFox")
        val RECOVERY_ABS_PATHS: Array<String> = arrayOf("/twres", "/sbin/twrp", "/system/bin/twrp")

        private val FIXED_ROOTS = arrayOf(
            "/sdcard", "/storage/self/primary", "/mnt/sdcard", "/mnt/user/0/primary",
            "/mnt/runtime/default/emulated/0", "/mnt/runtime/read/emulated/0", "/mnt/runtime/write/emulated/0",
        )
        // Normalized roots map all known /sdcard aliases to canonical forms so that
        // hiding a folder under one alias automatically hides it under any other alias.
        private val NORMALIZED_SDCARD_ROOTS = setOf(
            "/sdcard",
            "/storage/self/primary",
            "/mnt/sdcard",
            "/mnt/user/0/primary",
            "/mnt/runtime/default/emulated/0",
            "/mnt/runtime/read/emulated/0",
            "/mnt/runtime/write/emulated/0",
            "/storage/emulated/0",
        )
        /** Roots followed by a numeric user id. */
        private val USER_ROOTS = arrayOf("/storage/emulated/", "/data/media/")

        private val STANDARD_SDCARD_LC: Set<String> = STANDARD_SDCARD.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        private val STANDARD_ANDROID_LC: Set<String> = STANDARD_ANDROID.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        private val RECOVERY_DIRS_LC: Set<String> = RECOVERY_SDCARD_DIRS.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }

        fun joinStandardSdcardFolders(): String = STANDARD_SDCARD.joinToString(", ")

        private fun segment(s: String, from: Int): String {
            if (from >= s.length) return ""
            val e = s.indexOf('/', from)
            return if (e < 0) s.substring(from) else s.substring(from, e)
        }

        /** Returns the part after the internal-storage root ("" for the root itself), or null if `p` isn't under one. */
        private fun sdcardRelative(p: String): String? {
            for (root in FIXED_ROOTS) {
                val n = root.length
                if (p.startsWith(root)) {
                    if (p.length == n) return ""
                    if (p[n] == '/') return p.substring(n + 1)
                }
            }
            for (root in USER_ROOTS) {
                if (!p.startsWith(root)) continue
                val start = root.length
                val j = p.indexOf('/', start)
                val id = if (j < 0) p.substring(start) else p.substring(start, j)
                if (!isDigits(id)) continue
                return if (j < 0) "" else p.substring(j + 1)
            }
            return null
        }

        private fun isSameOrChild(p: String, base: String): Boolean =
            p.startsWith(base) && (p.length == base.length || p[base.length] == '/')

        private fun isDigits(s: String): Boolean = s.isNotEmpty() && s.all { it in '0'..'9' }

        private fun normalizeOrNull(raw: String?): String? {
            if (raw.isNullOrEmpty() || raw.length < 2 || raw[0] != '/') return null
            return normalize(raw)
        }

        /** Get the normalized fixed paths set. */
        fun getNormalizedFixedPaths(): Set<String> = normalizedFixedPaths

        /** Get the hidden apps set. */
        fun getHiddenApps(): Set<String> = hiddenApps

        /** Collapses "//", "/./", "/../" and trailing slashes; always keeps a leading "/". */
        fun normalize(path: String): String {
            if (path.indexOf("/.") < 0 && path.indexOf("//") < 0 && !(path.length > 1 && path.endsWith("/"))) {
                return path
            }
            val stack = ArrayDeque<String>()
            for (part in path.split('/')) {
                when {
                    part.isEmpty() || part == "." -> continue
                    part == ".." -> if (stack.isNotEmpty()) stack.removeLast()
                    else -> stack.addLast(part)
                }
            }
            if (stack.isEmpty()) return "/"
            val sb = StringBuilder()
            for (s in stack) sb.append('/').append(s)
            return sb.toString()
        }

        /** Normalize a path, collapsing sdcard root aliases to the canonical /storage/emulated/0 form. */
        private fun normalizeSdcardPath(p: String): String {
            // Try each known sdcard root; if the path starts with one, replace it with /storage/emulated/0
            for (root in NORMALIZED_SDCARD_ROOTS) {
                if (p.startsWith(root)) {
                    val suffix = p.substring(root.length)
                    // Ensure suffix starts with / or is empty
                    val normalizedSuffix = if (suffix.isEmpty()) "" else if (suffix.startsWith("/")) suffix else "/" + suffix
                    return "/storage/emulated/0" + normalizedSuffix
                }
            }
            return p
        }
    }
}
