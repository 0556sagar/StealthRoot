package com.sagar.stealthroot.hooks

import io.github.libxposed.api.XposedInterface
import java.io.File
import java.io.IOException

/**
 * Hides su from apps that shell out instead of checking the filesystem or
 * PackageManager directly - e.g. `Runtime.exec("su -c id")`,
 * `Runtime.exec(arrayOf("/system/bin/su", "-c", "id"))`, or the same via
 * `ProcessBuilder`. Neither [FileHider] nor [PackageHider] see this path:
 * nothing touches `java.io.File` or `PackageManager`, the app just launches
 * a process.
 *
 * Detection only looks at the executable itself (the first token/array
 * element) - never at arguments - so a legitimate command that merely
 * mentions "su" or a hidden path as an argument (e.g. `grep su
 * /proc/self/status`) is left alone. [isHiddenExecutable] is supplied by the
 * caller so this stays a thin process-launch hook with no rule logic of its
 * own; [com.sagar.stealthroot.StealthRootModule] wires it to the same
 * [com.sagar.stealthroot.config.HideRules] instance [FileHider] uses, plus a
 * bare "su" basename check (shells resolve that via `$PATH`, so it never
 * appears as an absolute path for `HideRules` to match).
 */
object ProcessHider {

    fun installHooks(
        module: XposedInterface,
        isHiddenExecutable: (String) -> Boolean,
    ) {
        val runtimeClass = Runtime::class.java
        val execParamSets = listOf(
            arrayOf(String::class.java),
            arrayOf(Array<String>::class.java),
            arrayOf(String::class.java, Array<String>::class.java),
            arrayOf(Array<String>::class.java, Array<String>::class.java),
            arrayOf(String::class.java, Array<String>::class.java, File::class.java),
            arrayOf(Array<String>::class.java, Array<String>::class.java, File::class.java),
        )
        for (paramTypes in execParamSets) {
            val method = try {
                runtimeClass.getDeclaredMethod("exec", *paramTypes)
            } catch (_: NoSuchMethodException) {
                continue
            }
            module.hook(method).intercept { chain ->
                val executable = executableOf(chain.getArg(0))
                if (executable != null && isHiddenExecutable(executable)) {
                    throw IOException("$executable: not found")
                }
                chain.proceed()
            }
        }

        val startMethod = ProcessBuilder::class.java.getDeclaredMethod("start")
        module.hook(startMethod).intercept { chain ->
            val pb = chain.thisObject as ProcessBuilder
            val executable = pb.command().firstOrNull()
            if (executable != null && isHiddenExecutable(executable)) {
                throw IOException("$executable: not found")
            }
            chain.proceed()
        }
    }

    private fun executableOf(firstArg: Any?): String? = when (firstArg) {
        is String -> firstArg.trim().substringBefore(' ').ifEmpty { null }
        is Array<*> -> {
            val first = firstArg.firstOrNull() as? String
            first?.trim().substringBefore(' ').ifEmpty { null }
        }
        else -> null
    }
}
