/*
 * Package visibility hardening:
 * - Covers package/application/UID lookups, launch intents, intent resolution,
 *   provider resolution, and UID-to-package enumeration.
 * - Keeps the Modern libxposed hook API; each overload is installed independently
 *   so an unsupported framework signature cannot prevent the remaining hooks.
 * - NameNotFoundException is emitted only for methods that declare it.
 */
package com.sagar.stealthroot.hooks

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.content.pm.ResolveInfo
import android.util.Log
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

object PackageHider {
    private const val TAG = "StealthRoot/PackageHider"

    fun installHooks(module: XposedInterface, classLoader: ClassLoader, hiddenPackages: Set<String>) {
        val hidden = (hiddenPackages + "com.sagar.stealthroot").filter(String::isNotBlank).toSet()
        if (hidden.isEmpty()) return

        val pmClass = try {
            Class.forName("android.app.ApplicationPackageManager", false, classLoader)
        } catch (e: Throwable) {
            log("ApplicationPackageManager lookup unavailable", e)
            return
        }

        // Install overloads independently: framework signatures vary across Android releases.
        pmClass.declaredMethods.forEach { method ->
            try {
                when (method.name) {
                    "getPackageInfo", "getPackageInfoAsUser",
                    "getApplicationInfo", "getApplicationInfoAsUser",
                    "getPackageUid", "getPackageUidAsUser", "getPackageGids" ->
                        hookNotInstalled(module, method, hidden)
                    "getLaunchIntentForPackage", "getLeanbackLaunchIntentForPackage" ->
                        hookNoIntent(module, method, hidden)
                    "queryIntentActivities", "queryIntentActivityOptions",
                    "queryIntentServices", "queryBroadcastReceivers", "queryContentProviders",
                    "resolveActivity", "resolveService" ->
                        hookFilterResolveInfo(module, method, hidden)
                    "resolveContentProvider" -> hookFilterProvider(module, method, hidden)
                    "getInstalledPackages" ->
                        hookFilterList(module, method, hidden) { (it as? PackageInfo)?.packageName }
                    "getInstalledApplications" ->
                        hookFilterList(module, method, hidden) { (it as? ApplicationInfo)?.packageName }
                    "getPackagesForUid" -> hookFilterPackagesForUid(module, method, hidden)
                }
            } catch (e: Throwable) {
                log("Could not install ${method.name}${method.parameterTypes.contentToString()}", e)
            }
        }
    }

    private fun hookNotInstalled(module: XposedInterface, method: Method, hidden: Set<String>) {
        if (method.parameterTypes.firstOrNull() != String::class.java) return
        // A checked exception escaping a method that does not declare it becomes
        // UndeclaredThrowableException, so skip unsupported vendor overloads.
        if (method.exceptionTypes.none {
                it.isAssignableFrom(PackageManager.NameNotFoundException::class.java)
            }) {
            log("Skipping ${method.name}: signature does not declare NameNotFoundException")
            return
        }
        module.hook(method).intercept { chain ->
            val requested = chain.getArg(0) as? String
            if (requested != null && requested in hidden) {
                throw PackageManager.NameNotFoundException(requested)
            }
            chain.proceed()
        }
    }

    private fun hookNoIntent(module: XposedInterface, method: Method, hidden: Set<String>) {
        if (method.parameterTypes.firstOrNull() != String::class.java) return
        module.hook(method).intercept { chain ->
            val requested = chain.getArg(0) as? String
            if (requested != null && requested in hidden) null else chain.proceed()
        }
    }

    private fun hookFilterResolveInfo(module: XposedInterface, method: Method, hidden: Set<String>) {
        module.hook(method).intercept { chain ->
            when (val result = chain.proceed()) {
                is ResolveInfo -> if (resolveInfoPackage(result) in hidden) null else result
                is List<*> -> result.filterNot { entry ->
                    when (entry) {
                        is ResolveInfo -> resolveInfoPackage(entry) in hidden
                        is ProviderInfo -> entry.packageName in hidden
                        else -> false
                    }
                }
                else -> result
            }
        }
    }

    private fun hookFilterProvider(module: XposedInterface, method: Method, hidden: Set<String>) {
        module.hook(method).intercept { chain ->
            when (val result = chain.proceed()) {
                is ProviderInfo -> if (result.packageName in hidden) null else result
                else -> result
            }
        }
    }

    private inline fun hookFilterList(
        module: XposedInterface,
        method: Method,
        hidden: Set<String>,
        crossinline packageNameOf: (Any?) -> String?,
    ) {
        module.hook(method).intercept { chain ->
            when (val original = chain.proceed()) {
                is List<*> -> original.filterNot { packageNameOf(it) in hidden }
                else -> original
            }
        }
    }

    private fun hookFilterPackagesForUid(module: XposedInterface, method: Method, hidden: Set<String>) {
        module.hook(method).intercept { chain ->
            val original = chain.proceed() as? Array<*> ?: return@intercept null
            val filtered = original.filterNot { it is String && it in hidden }
            if (filtered.isEmpty()) null else filtered.toTypedArray()
        }
    }

    private fun resolveInfoPackage(info: ResolveInfo): String? =
        info.activityInfo?.packageName ?: info.serviceInfo?.packageName ?: info.providerInfo?.packageName

    private fun log(message: String, error: Throwable? = null) {
        if (error == null) Log.w(TAG, message) else Log.e(TAG, message, error)
    }
}
