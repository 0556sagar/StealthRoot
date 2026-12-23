package com.sagar.stealthroot.hooks

import io.github.libxposed.api.XposedInterface
import java.io.BufferedReader
import java.util.concurrent.atomic.AtomicBoolean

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

    private val installed = AtomicBoolean(false)

    private val suspiciousMarkers = listOf(
        "magisk",
        "kernelsu",
        "apatch",
        "zygisk",
        "supersu",
        "/data/adb/",
        "overlay /system",
        "overlay /vendor",
    )

    fun installHooks(module: XposedInterface) {
        if (!installed.compareAndSet(false, true)) return

        val method = BufferedReader::class.java.getDeclaredMethod("readLine")
        module.hook(method).intercept { chain ->
            var line = chain.proceed() as? String
            // Limit iterations to prevent infinite loop if all lines are suspicious
            var iterations = 0
            while (true) {
                val current = line ?: break
                if (!shouldHideMountLine(current)) break
                line = chain.proceed() as? String
                iterations++
                if (iterations > 100) {
                    // Give up after 100 iterations to avoid ANR/infinite loop
                    break
                }
            }
            line
        }
    }

    private fun shouldHideMountLine(line: String): Boolean {
        val lower = line.lowercase()
        return suspiciousMarkers.any { marker -> lower.contains(marker) }
    }
}
