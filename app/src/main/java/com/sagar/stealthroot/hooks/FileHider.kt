package com.sagar.stealthroot.hooks

import android.system.ErrnoException
import android.system.OsConstants
import io.github.libxposed.api.XposedInterface
import java.io.File
import java.io.FileFilter
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FilenameFilter

object FileHider {

    fun installHooks(
        module: XposedInterface,
        classLoader: ClassLoader,
        hiddenPaths: Set<String>,
    ) {
        if (hiddenPaths.isEmpty()) return

        val normalizedRoots = hiddenPaths.mapNotNull { normalizePath(it) }.toHashSet()

        fun isHidden(rawPath: String?): Boolean {
            val p = normalizePath(rawPath) ?: return false
            if (p in normalizedRoots) return true
            return normalizedRoots.any { root -> p.startsWith("$root/") }
        }

        fun isHiddenChild(parent: File, name: String): Boolean {
            val childPath = if (parent.path.endsWith("/")) "${parent.path}$name" else "${parent.path}/$name"
            return isHidden(childPath)
        }

        for (methodName in listOf("exists", "canExecute", "canRead", "canWrite", "isFile", "isDirectory")) {
            val method = File::class.java.getDeclaredMethod(methodName)
            module.hook(method).intercept { chain ->
                val file = chain.thisObject as File
                if (isHidden(file.absolutePath)) false else chain.proceed()
            }
        }

        for (methodName in listOf("length", "lastModified")) {
            val method = File::class.java.getDeclaredMethod(methodName)
            module.hook(method).intercept { chain ->
                val file = chain.thisObject as File
                if (isHidden(file.absolutePath)) 0L else chain.proceed()
            }
        }

        val listNoArg = File::class.java.getDeclaredMethod("list")
        module.hook(listNoArg).intercept { chain ->
            val file = chain.thisObject as File
            if (isHidden(file.absolutePath)) return@intercept null
            @Suppress("UNCHECKED_CAST")
            val original = chain.proceed() as Array<String>?
            original?.filterNot { entry -> isHiddenChild(file, entry) }?.toTypedArray()
        }

        val listFilter = File::class.java.getDeclaredMethod("list", FilenameFilter::class.java)
        module.hook(listFilter).intercept { chain ->
            val file = chain.thisObject as File
            if (isHidden(file.absolutePath)) return@intercept null
            @Suppress("UNCHECKED_CAST")
            val original = chain.proceed() as Array<String>?
            original?.filterNot { entry -> isHiddenChild(file, entry) }?.toTypedArray()
        }

        val listFilesNoArg = File::class.java.getDeclaredMethod("listFiles")
        module.hook(listFilesNoArg).intercept { chain ->
            val file = chain.thisObject as File
            if (isHidden(file.absolutePath)) return@intercept null
            @Suppress("UNCHECKED_CAST")
            val original = chain.proceed() as Array<File>?
            original?.filterNot { entry -> isHidden(entry.absolutePath) }?.toTypedArray()
        }

        val listFilesNameFilter = File::class.java.getDeclaredMethod("listFiles", FilenameFilter::class.java)
        module.hook(listFilesNameFilter).intercept { chain ->
            val file = chain.thisObject as File
            if (isHidden(file.absolutePath)) return@intercept null
            @Suppress("UNCHECKED_CAST")
            val original = chain.proceed() as Array<File>?
            original?.filterNot { entry -> isHidden(entry.absolutePath) }?.toTypedArray()
        }

        val listFilesFileFilter = File::class.java.getDeclaredMethod("listFiles", FileFilter::class.java)
        module.hook(listFilesFileFilter).intercept { chain ->
            val file = chain.thisObject as File
            if (isHidden(file.absolutePath)) return@intercept null
            @Suppress("UNCHECKED_CAST")
            val original = chain.proceed() as Array<File>?
            original?.filterNot { entry -> isHidden(entry.absolutePath) }?.toTypedArray()
        }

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
                    if (isHidden(targetPath)) {
                        throw FileNotFoundException("$targetPath: No such file or directory")
                    }
                    chain.proceed()
                }
            }
        }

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
                    if (isHidden(path)) {
                        throw ErrnoException(method.name, OsConstants.ENOENT)
                    }
                    chain.proceed()
                }
            }
        }
    }

    private fun normalizePath(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val isAbsolute = raw.startsWith("/")
        val parts = ArrayDeque<String>()
        for (segment in raw.split('/')) {
            when {
                segment.isEmpty() || segment == "." -> continue
                segment == ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(segment)
            }
        }
        val joined = parts.joinToString("/")
        return if (isAbsolute) "/$joined" else joined
    }
}
