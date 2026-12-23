package com.sagar.stealthroot.config

/**
 * Per-app exceptions to the global [HiderConfig] toggles ("roadmap: per-app feature overrides
 * instead of one global config"). Every field is nullable/tri-state: `null` means "inherit the
 * global switch", `true`/`false` explicitly pins that one feature on or off for this package only.
 *
 * Deliberately only covers the boolean *feature* switches, not the shared lists
 * ([HiderConfig.hiddenPackages], [HiderConfig.hiddenPaths], [HiderConfig.allowedSdcardFolders]):
 * those already apply per-process (a hidden package is only ever hidden *from* the processes
 * StealthRoot is scoped to in LSPosed Manager), so overriding them per-app would mean per-app
 * *lists*, a bigger feature than what's asked for here.
 */
data class AppOverride(
    val hideSuBinaries: Boolean? = null,
    val hideRootApps: Boolean? = null,
    val patchBuildTags: Boolean? = null,
    val filterMounts: Boolean? = null,
    val hidePty: Boolean? = null,
    val hideMapsEntries: Boolean? = null,
    val nativeMountHiding: Boolean? = null,
) {
    /** True when every field inherits the global default - nothing left to store or show. */
    fun isNoOp(): Boolean =
        hideSuBinaries == null && hideRootApps == null && patchBuildTags == null &&
            filterMounts == null && hidePty == null && hideMapsEntries == null && nativeMountHiding == null

    companion object {
        /**
         * Compact single-line encoding used by [Prefs]: `key=0|1` pairs separated by `;`, missing
         * key = inherit. Kept hand-rolled (no JSON/kotlinx.serialization dependency) since this is
         * the only place that needs it and the shape is tiny and fixed.
         */
        fun encode(pkg: String, override: AppOverride): String {
            val parts = buildList {
                override.hideSuBinaries?.let { add("su=${if (it) 1 else 0}") }
                override.hideRootApps?.let { add("apps=${if (it) 1 else 0}") }
                override.patchBuildTags?.let { add("tags=${if (it) 1 else 0}") }
                override.filterMounts?.let { add("mounts=${if (it) 1 else 0}") }
                override.hidePty?.let { add("pty=${if (it) 1 else 0}") }
                override.hideMapsEntries?.let { add("maps=${if (it) 1 else 0}") }
                override.nativeMountHiding?.let { add("native=${if (it) 1 else 0}") }
            }
            return "$pkg|${parts.joinToString(";")}"
        }

        /** Returns null if `raw` isn't in the `pkg|key=val;...` shape this class writes. */
        fun decode(raw: String): Pair<String, AppOverride>? {
            val bar = raw.indexOf('|')
            if (bar <= 0) return null
            val pkg = raw.substring(0, bar)
            var su: Boolean? = null
            var apps: Boolean? = null
            var tags: Boolean? = null
            var mounts: Boolean? = null
            var pty: Boolean? = null
            var maps: Boolean? = null
            var native: Boolean? = null
            for (field in raw.substring(bar + 1).split(';')) {
                if (field.isEmpty()) continue
                val eq = field.indexOf('=')
                if (eq < 0) continue
                val key = field.substring(0, eq)
                val value = field.substring(eq + 1) == "1"
                when (key) {
                    "su" -> su = value
                    "apps" -> apps = value
                    "tags" -> tags = value
                    "mounts" -> mounts = value
                    "pty" -> pty = value
                    "maps" -> maps = value
                    "native" -> native = value
                }
            }
            return pkg to AppOverride(su, apps, tags, mounts, pty, maps, native)
        }

        fun encodeAll(overrides: Map<String, AppOverride>): Set<String> =
            overrides.filterValues { !it.isNoOp() }.map { (pkg, o) -> encode(pkg, o) }.toSet()

        fun decodeAll(raw: Set<String>?): Map<String, AppOverride> =
            raw?.mapNotNull(::decode)?.toMap().orEmpty()
    }
}
