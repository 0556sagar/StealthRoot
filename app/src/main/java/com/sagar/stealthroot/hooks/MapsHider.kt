package com.sagar.stealthroot.hooks

import android.util.Log
import io.github.libxposed.api.XposedInterface
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.lang.reflect.Field
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern

/**
 * Roadmap: "Hide /proc/[pid]/maps entries referencing injected libraries".
 *
 * Some root/integrity checks read their own /proc/self/maps (or /proc/<pid>/maps for another
 * process they can see) and scan the loaded-library list for anything that gives away Magisk,
 * Zygisk, KernelSU, LSPosed or this module itself - the memory-mapped equivalent of the
 * mount-table check [MountHider] already covers.
 *
 * Unlike [MountHider], this does NOT filter every BufferedReader in the process. It only acts on
 * readers it can trace back to a FileInputStream opened on a path matching /proc/(self|thread-self|<pid>)/[s]maps
 * (tagged at construction time, same hook point [FileHider] already uses). If that trace fails -
 * which can happen across ART/libcore versions, since it relies on the private field names
 * InputStreamReader/StreamDecoder happen to use - this hook logs a one-time warning and leaves the
 * line untouched rather than silently falling back to MountHider's blanket approach. A maps-file
 * reader that can't be traced is not hidden; it is never over-filtered.
 */
object MapsHider {

    private val installed = AtomicBoolean(false)

    private val mapsPathPattern = Pattern.compile(
        "^/proc/(?:self|thread-self|\\d+)(?:/task/\\d+)?/s?maps$"
    )

    private val suspiciousMarkers = listOf(
        "magisk", "zygisk", "ksu", "kernelsu", "apatch", "lsposed", "lspd", "libxposed",
        "libriru", "stealthroot", "/data/adb/",
    )

    // Identity-keyed (not path-keyed): several FileInputStreams can be open on /proc/*/maps at
    // once, and we only ever need "was *this* stream opened on a maps path", never a path lookup.
    private val taggedMapsStreams: MutableSet<FileInputStream> =
        Collections.newSetFromMap(WeakHashMap())

    // Cache resolved reflection Fields (including misses via a sentinel or separate map)
    // so readLine() does not run getDeclaredField() + superclass traversal on every call.
    private val fieldCache = ConcurrentHashMap<String, Field>()
    private val missingFields: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())

    @Volatile
    private var traceFailureLogged = false

    fun installHooks(module: XposedInterface) {
        if (!installed.compareAndSet(false, true)) return
        tagFileInputStreamConstructors(module)
        filterReadLineForTaggedStreams(module)
    }

    /** Same hook point as FileHider's constructor hook, but only tags matching streams - never denies them. */
    private fun tagFileInputStreamConstructors(module: XposedInterface) {
        for (ctor in FileInputStream::class.java.declaredConstructors) {
            val params = ctor.parameterTypes
            if (params.size != 1 || (params[0] != String::class.java && params[0] != File::class.java)) continue
            module.hook(ctor).intercept { chain ->
                val result = chain.proceed()
                val arg = chain.getArg(0)
                val rawPath = when (arg) {
                    is String -> arg
                    is File -> arg.absolutePath
                    else -> null
                }
                val path = rawPath?.replace("/./", "/")
                if (path != null && mapsPathPattern.matcher(path).matches()) {
                    val self = chain.thisObject as FileInputStream
                    synchronized(taggedMapsStreams) { taggedMapsStreams.add(self) }
                }
                result
            }
        }
    }

    private fun filterReadLineForTaggedStreams(module: XposedInterface) {
        val method = BufferedReader::class.java.getDeclaredMethod("readLine")
        module.hook(method).intercept { chain ->
            val reader = chain.thisObject as BufferedReader
            val backing = try {
                underlyingFileInputStream(reader)
            } catch (e: Exception) {
                if (!traceFailureLogged) {
                    traceFailureLogged = true
                    Log.w(
                        "StealthRoot/MapsHider",
                        "could not trace BufferedReader -> FileInputStream on this ART/libcore " +
                            "build; /proc/*/maps filtering is disabled for this process (file " +
                            "hiding and package hiding are unaffected)",
                        e,
                    )
                }
                null
            }
            val isMapsReader = backing != null && synchronized(taggedMapsStreams) { backing in taggedMapsStreams }
            if (!isMapsReader) {
                return@intercept chain.proceed()
            }
            var line = chain.proceed() as? String
            while (true) {
                val current = line ?: break
                if (suspiciousMarkers.none { marker -> current.contains(marker, ignoreCase = true) }) break
                line = chain.proceed() as? String
            }
            line
        }
    }

    // BufferedReader -(private field "in")-> Reader, usually an InputStreamReader, which on
    // current Android libcore delegates to sun.nio.cs.StreamDecoder, which in turn holds the
    // original InputStream. None of this is public API - these are implementation details of the
    // platform's own java.io/java.nio classes, not of any app we hook, and the field names are
    // tried defensively (falls through to an exception, handled above, if a given build doesn't
    // have them).
    private fun underlyingFileInputStream(reader: BufferedReader): FileInputStream? {
        val inField = findField(BufferedReader::class.java, "in") ?: return null
        val innerReader = inField.get(reader) ?: return null

        val inputStream: Any = when (innerReader) {
            is InputStreamReader -> {
                val sdField = findField(InputStreamReader::class.java, "sd")
                    ?: return (findField(InputStreamReader::class.java, "in")
                        ?.get(innerReader) as? FileInputStream)
                val decoder = sdField.get(innerReader) ?: return null
                val streamField = findField(decoder.javaClass, "in")
                    ?: findField(decoder.javaClass, "is")
                    ?: return null
                streamField.get(decoder) ?: return null
            }
            else -> return null
        }
        return inputStream as? FileInputStream
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        val key = "${clazz.name}#$name"
        fieldCache[key]?.let { return it }
        if (key in missingFields) return null

        var c: Class<*>? = clazz
        while (c != null && c != Any::class.java) {
            try {
                val f = c.getDeclaredField(name)
                f.isAccessible = true
                fieldCache[key] = f
                return f
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            }
        }
        missingFields.add(key)
        return null
    }
}
