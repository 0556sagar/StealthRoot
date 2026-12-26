package com.sagar.stealthroot.hooks

import android.system.ErrnoException
import android.system.OsConstants
import com.sagar.stealthroot.config.HideRules
import io.github.libxposed.api.XposedInterface
import java.io.File
import java.io.FileFilter
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FilenameFilter
import java.nio.file.Files
import java.nio.file.Paths

object FileHider {

    /**
     * Installs every file-visibility hook, all driven by one [HideRules] instance - the merged
     * su-binary/custom-path/recovery/sdcard/tmp/pty/hidden-app-folder rule engine built by
     * [com.sagar.stealthroot.config.HiderConfig.buildHideRules].
     */
    fun installHooks(
        module: XposedInterface,
        classLoader: ClassLoader,
        rules: HideRules,
    ) {
        if (rules.isEmpty()) return

        // --- java.io.File methods (boot classloader classes) ---
        for (methodName in listOf("exists", "canExecute", "canRead", "canWrite", "isFile", "isDirectory")) {
            val method = File::class.java.getDeclaredMethod(methodName)
            module.hook(method).intercept { chain ->
                val file = chain.thisObject as File
                if (rules.isHidden(file.absolutePath)) false else chain.proceed()
            }
        }

        for (methodName in listOf("length", "lastModified")) {
            val method = File::class.java.getDeclaredMethod(methodName)
            module.hook(method).intercept { chain ->
                val file = chain.thisObject as File
                if (rules.isHidden(file.absolutePath)) 0L else chain.proceed()
            }
        }

        // --- java.io.File listing methods ---
        val listNoArg = File::class.java.getDeclaredMethod("list")
        module.hook(listNoArg).intercept { chain ->
            val file = chain.thisObject as File
            if (rules.isHidden(file.absolutePath)) return@intercept null
            @Suppress("UNCHECKED_CAST")
            val original = chain.proceed() as Array<String>?
            original?.filterNot { entry -> rules.isHiddenChild(file.absolutePath, entry) }?.toTypedArray()
        }

        val listFilter = File::class.java.getDeclaredMethod("list", FilenameFilter::class.java)
        module.hook(listFilter).intercept { chain ->
            val file = chain.thisObject as File
            if (rules.isHidden(file.absolutePath)) return@intercept null
            @Suppress("UNCHECKED_CAST")
            val original = chain.proceed() as Array<String>?
            original?.filterNot { entry -> rules.isHiddenChild(file.absolutePath, entry) }?.toTypedArray()
        }

        val listFilesNoArg = File::class.java.getDeclaredMethod("listFiles")
        module.hook(listFilesNoArg).intercept { chain ->
            val file = chain.thisObject as File
            if (rules.isHidden(file.absolutePath)) return@intercept null
            @Suppress("UNCHECKED_CAST")
            val original = chain.proceed() as Array<File>?
            original?.filterNot { entry -> rules.isHidden(entry.absolutePath) }?.toTypedArray()
        }

        val listFilesNameFilter = File::class.java.getDeclaredMethod("listFiles", FilenameFilter::class.java)
        module.hook(listFilesNameFilter).intercept { chain ->
            val file = chain.thisObject as File
            if (rules.isHidden(file.absolutePath)) return@intercept null
            @Suppress("UNCHECKED_CAST")
            val original = chain.proceed() as Array<File>?
            original?.filterNot { entry -> rules.isHidden(entry.absolutePath) }?.toTypedArray()
        }

        val listFilesFileFilter = File::class.java.getDeclaredMethod("listFiles", FileFilter::class.java)
        module.hook(listFilesFileFilter).intercept { chain ->
            val file = chain.thisObject as File
            if (rules.isHidden(file.absolutePath)) return@intercept null
            @Suppress("UNCHECKED_CAST")
            val original = chain.proceed() as Array<File>?
            original?.filterNot { entry -> rules.isHidden(entry.absolutePath) }?.toTypedArray()
        }

        // --- FileInputStream constructors (hidden paths become FileNotFoundException) ---
        for (ctor in FileInputStream::class.java.declaredConstructors) {
            val params = ctor.parameterTypes
            if (params.size == 1 && (params[0] == String::class.java || params[0] == File::class.java)) {
                module.hook(ctor).intercept { chain ->
                    val arg = chain.getArg(0)
                    val targetPath = when (arg) {
                        is String -> arg
                        is File -> arg.absolutePath
                        else -> null
                    }
                    if (rules.isHidden(targetPath)) {
                        throw FileNotFoundException("$targetPath: No such file or directory")
                    }
                    chain.proceed()
                }
            }
        }

        // --- libcore.io.Linux native methods (stat, access, open) ---
        val linuxClass = try {
            Class.forName("libcore.io.Linux", false, classLoader)
        } catch (_: ClassNotFoundException) {
            null
        }
        if (linuxClass != null) {
            val targetMethods = setOf("access", "stat", "lstat", "open")
            for (method in linuxClass.declaredMethods) {
                if (method.name !in targetMethods) continue
                val paramTypes = method.parameterTypes
                if (paramTypes.isEmpty() || paramTypes[0] != String::class.java) continue
                module.hook(method).intercept { chain ->
                    val path = chain.getArg(0) as? String
                    if (rules.isHidden(path)) {
                        throw ErrnoException(method.name, OsConstants.ENOENT)
                    }
                    chain.proceed()
                }
            }
        }

        // --- NEW: java.nio.file.Files methods (modern Kotlin/Java NIO) ---
        // Hook static Files methods that Kotlin 1.4+ and modern Android apps use
        try {
            val filesClass = Class.forName("java.nio.file.Files", false, classLoader)
            if (filesClass != null) {
                // Hook exists(Path) - return false if path is hidden
                hookMethodOnClass(filesClass, "exists", setOf(Paths::class.java), rules, module) { path ->
                    if (rules.isHidden(path)) false else chain.proceed() as Boolean
                }
                // Hook isDirectory(Path) - return false if path is hidden
                hookMethodOnClass(filesClass, "isDirectory", setOf(Paths::class.java), rules, module) { path ->
                    if (rules.isHidden(path)) false else chain.proceed() as Boolean
                }
                // Hook isRegularFile(Path) - return false if path is hidden
                hookMethodOnClass(filesClass, "isRegularFile", setOf(Paths::class.java), rules, module) { path ->
                    if (rules.isHidden(path)) false else chain.proceed() as Boolean
                }
                // Hook newDirectoryStream(Path) - filter hidden entries
                val newDirStreamMethod = filesClass.getDeclaredMethod("newDirectoryStream", Paths::class.java)
                module.hook(newDirStreamMethod).intercept { chain ->
                    val path = chain.getArg(0) as? java.nio.file.Path
                    if (path != null && rules.isHidden(path.toString())) {
                        // Return empty stream so no entries are visible
                        java.util.Collections.emptyList() as java.util.List<java.nio.file.FileSystemObject>
                    } else {
                        chain.proceed()
                    }
                }
            }
        } catch (e: Exception) {
            HookUtils.log(module, "FileHider", "Could not hook java.nio.file.Files: ${e.message}")
        }
    }

    /** Helper to hook a static method on a class that takes a Path and returns Boolean. */
    private fun hookMethodOnClass(
        clazz: Class<*>,
        methodName: String,
        paramTypes: Class<*>[],
        rules: HideRules,
        module: XposedInterface,
        handler: (String) -> Boolean
    ) {
        try {
            val method = clazz.getDeclaredMethod(methodName, *paramTypes)
            module.hook(method).intercept { chain ->
                val path = chain.getArg(0) as? java.nio.file.Path
                val stringPath = path?.toString() ?: ""
                try {
                    if (rules.isHidden(stringPath)) {
                        // Return false for Boolean-returning methods when path is hidden
                        false
                    } else {
                        chain.proceed() as Boolean
                    }
                } catch (e: Exception) {
                    HookUtils.log(module, "FileHider", "Error in $methodName handler: ${e.message}")
                    chain.proceed() as Boolean
                }
            }
        } catch (e: Exception) {
            HookUtils.log(module, "FileHider", "Failed to hook $methodName on ${clazz.name}: ${e.message}")
        }
    }
}
