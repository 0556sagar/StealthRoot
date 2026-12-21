package com.sagar.stealthroot.hooks

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

/**
 * Makes chosen packages (Magisk, KernelSU, KernelSU Next, APatch, this module
 * itself, and anything the user adds) report as "not installed" to a hooked
 * app's PackageManager queries.
 *
 * This has to hook android.app.ApplicationPackageManager - the concrete,
 * hidden (@hide, not in the public SDK) class that actually implements
 * PackageManager - rather than the public android.content.pm.PackageManager
 * abstract class itself, because that's where the real method bodies live;
 * hooking the abstract declaration wouldn't intercept anything. That's also
 * why it's loaded by name through the target app's own classloader instead
 * of a normal import.
 */
object PackageHider {

    fun installHooks(module: XposedInterface, classLoader: ClassLoader, hiddenPackages: Set<String>) {
        if (hiddenPackages.isEmpty()) return

        val pmClass = try {
            Class.forName("android.app.ApplicationPackageManager", false, classLoader)
        } catch (_: ClassNotFoundException) {
            return
        }

        for (method in pmClass.declaredMethods) {
            when (method.name) {
                "getPackageInfo", "getApplicationInfo" -> hookSingleLookup(module, method, hiddenPackages)
                "getInstalledPackages" -> hookList(module, method, hiddenPackages) { (it as? PackageInfo)?.packageName }
                "getInstalledApplications" -> hookList(module, method, hiddenPackages) { (it as? ApplicationInfo)?.packageName }
            }
        }
    }

    /** getPackageInfo(String, ...) / getApplicationInfo(String, ...): throw NameNotFoundException for hidden names. */
    private fun hookSingleLookup(module: XposedInterface, method: Method, hiddenPackages: Set<String>) {
        val paramTypes = method.parameterTypes
        if (paramTypes.isEmpty() || paramTypes[0] != String::class.java) return
        module.hook(method).intercept { chain ->
            val requested = chain.getArg(0) as? String
            if (requested != null && requested in hiddenPackages) {
                throw PackageManager.NameNotFoundException(requested)
            }
            chain.proceed()
        }
    }

    /** getInstalledPackages(...) / getInstalledApplications(...): drop hidden entries from the returned list. */
    private inline fun hookList(
        module: XposedInterface,
        method: Method,
        hiddenPackages: Set<String>,
        crossinline packageNameOf: (Any?) -> String?,
    ) {
        module.hook(method).intercept { chain ->
            when (val original = chain.proceed()) {
                is List<*> -> original.filterNot { entry -> packageNameOf(entry) in hiddenPackages }
                else -> original
            }
        }
    }
}
