package com.sagar.stealthroot.hooks

import io.github.libxposed.api.XposedInterface
import java.io.File

/**
 * Hides a set of absolute paths - su binaries, Magisk/KernelSU/APatch
 * directories, and any custom folder the user added in the app - from
 * java.io.File's existence/visibility checks. This is the "hide root
 * application [binaries] and specific folder[s] in the root directory" part
 * of the module: built-in su paths and arbitrary user-added ones go through
 * the exact same code path below.
 *
 * Scope: this only ever touches java.io.File, i.e. Java-level checks. Native
 * code that calls stat()/access()/open() directly, or a shell command
 * reading the filesystem itself, is outside what pure Xposed Java hooking
 * can reach - see the README's "Known limitations" section.
 */
object FileHider {

    fun installHooks(module: XposedInterface, hiddenPaths: Set<String>) {
        if (hiddenPaths.isEmpty()) return

        val normalizedRoots = hiddenPaths.map { it.trimEnd('/') }.toHashSet()
        val hiddenNames = normalizedRoots.mapNotNull { path ->
            path.substringAfterLast('/', missingDelimiterValue = "").takeIf(String::isNotEmpty)
        }.toHashSet()

        fun isHidden(path: String?): Boolean {
            if (path == null) return false
            val p = path.trimEnd('/')
            if (p in normalizedRoots) return true
            // Also hide anything *inside* a hidden directory, e.g. a custom
            // module folder living under a hidden /data/adb/modules.
            return normalizedRoots.any { root -> p.startsWith("$root/") }
        }

        for (methodName in listOf("exists", "canExecute", "canRead", "canWrite", "isFile", "isDirectory")) {
            val method = File::class.java.getDeclaredMethod(methodName)
            module.hook(method).intercept { chain ->
                val file = chain.thisObject as File
                if (isHidden(file.path)) false else chain.proceed()
            }
        }

        val lengthMethod = File::class.java.getDeclaredMethod("length")
        module.hook(lengthMethod).intercept { chain ->
            val file = chain.thisObject as File
            if (isHidden(file.path)) 0L else chain.proceed()
        }

        val listMethod = File::class.java.getDeclaredMethod("list")
        module.hook(listMethod).intercept { chain ->
            val file = chain.thisObject as File
            @Suppress("UNCHECKED_CAST")
            val original = chain.proceed() as Array<String>?
            if (isHidden(file.path)) null
            else original?.filter { entry -> entry !in hiddenNames }?.toTypedArray()
        }

        val listFilesMethod = File::class.java.getDeclaredMethod("listFiles")
        module.hook(listFilesMethod).intercept { chain ->
            val file = chain.thisObject as File
            @Suppress("UNCHECKED_CAST")
            val original = chain.proceed() as Array<File>?
            if (isHidden(file.path)) null
            else original?.filter { entry -> entry.name !in hiddenNames }?.toTypedArray()
        }
    }
}
