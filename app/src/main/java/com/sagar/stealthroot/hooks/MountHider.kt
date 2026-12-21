package com.sagar.stealthroot.hooks

import io.github.libxposed.api.XposedInterface
import java.io.BufferedReader

/**
 * Filters lines that mention root/Magisk-adjacent tooling out of
 * BufferedReader.readLine() - the usual way an app reads /proc/mounts,
 * /proc/self/mountinfo, or the output of a "mount" shell command it spawned
 * itself, line by line.
 *
 * This applies to *every* BufferedReader in the hooked process, not just ones
 * reading mount files - there's no cheap, reliable way from pure Java hooks
 * to know which file backs an arbitrary BufferedReader's underlying Reader.
 * In exchange it's simple and, unlike returning null early, it never
 * truncates a legitimate stream: it keeps pulling real lines until it finds
 * one that isn't suspicious (or hits a genuine end of stream), so callers
 * doing the usual `while ((line = reader.readLine()) != null)` still see
 * every line they're supposed to. Off by default for that collateral-filtering
 * trade-off; turn it on only for apps where you've actually seen a
 * mount-scanning root check.
 */
object MountHider {

    private val suspiciousMarkers = listOf("magisk", "ksu", "apatch", "/su/", "zygisk", "supersu")

    fun installHooks(module: XposedInterface) {
        val method = BufferedReader::class.java.getDeclaredMethod("readLine")
        module.hook(method).intercept { chain ->
            var line = chain.proceed() as String?
            while (line != null && suspiciousMarkers.any { marker -> line!!.contains(marker, ignoreCase = true) }) {
                line = chain.proceed() as String?
            }
            line
        }
    }
}
