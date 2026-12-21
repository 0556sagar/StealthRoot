package com.sagar.stealthroot.hooks

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import com.sagar.stealthroot.config.HiderConfig
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

object PackageHider {

    fun installHooks(
        module: XposedInterface,
        classLoader: ClassLoader,
        hiddenPackages: Set<String>,
    ) {
        val hidden = hiddenPackages.toMutableSet().apply {
            add(HiderConfig.MODULE_PACKAGE_NAME)
        }
        if (hidden.isEmpty()) return

        val pmClass = try {
            Class.forName("android.app.ApplicationPackageManager", false, classLoader)
        } catch (_: ClassNotFoundException) {
            return
        }

        for (method in pmClass.declaredMethods) {
            when (method.name) {
                "getPackageInfo",
                "getPackageInfoAsUser",
                "getApplicationInfo",
                "getApplicationInfoAsUser",
                "getPackageUid",
                "getPackageUidAsUser",
                "getPackageGids" -> hookNotInstalled(module, method, hidden)

                "getLaunchIntentForPackage",
                "getLeanbackLaunchIntentForPackage" -> hookNoIntent(module, method, hidden)

                "queryIntentActivities",
                "queryIntentServices",
                "queryIntentReceivers",
                "queryIntentContentProviders",
                "resolveActivity",
                "resolveService" -> hookFilterResolveInfo(module, method, hidden)

                "getInstalledPackages" -> hookFilterList(module, method, hidden) {
                    (it as? PackageInfo)?.packageName
                }
                "getInstalledApplications" -> hookFilterList(module, method, hidden) {
                    (it as? ApplicationInfo)?.packageName
                }
                "getPackagesForUid" -> hookFilterPackagesForUid(module, method, hidden)
            }
        }
    }

    private fun hookNotInstalled(
        module: XposedInterface,
        method: Method,
        hidden: Set<String>,
    ) {
        val paramTypes = method.parameterTypes
        if (paramTypes.isEmpty() || paramTypes[0] != String::class.java) return
        module.hook(method).intercept { chain ->
            val requested = chain.getArg(0) as? String
            if (requested != null && requested in hidden) {
                throw PackageManager.NameNotFoundException(requested)
            }
            chain.proceed()
        }
    }

    private fun hookNoIntent(
        module: XposedInterface,
        method: Method,
        hidden: Set<String>,
    ) {
        val paramTypes = method.parameterTypes
        if (paramTypes.isEmpty() || paramTypes[0] != String::class.java) return
        module.hook(method).intercept { chain ->
            val requested = chain.getArg(0) as? String
            if (requested != null && requested in hidden) {
                null
            } else {
                chain.proceed()
            }
        }
    }

    private fun hookFilterResolveInfo(
        module: XposedInterface,
        method: Method,
        hidden: Set<String>,
    ) {
        module.hook(method).intercept { chain ->
            when (val result = chain.proceed()) {
                is ResolveInfo -> if (resolveInfoPackage(result) in hidden) null else result
                is List<*> -> result.filterNot { entry ->
                    entry is ResolveInfo && resolveInfoPackage(entry) in hidden
                }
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
                is List<*> -> original.filterNot { entry -> packageNameOf(entry) in hidden }
                else -> original
            }
        }
    }

    private fun hookFilterPackagesForUid(
        module: XposedInterface,
        method: Method,
        hidden: Set<String>,
    ) {
        module.hook(method).intercept { chain ->
            @Suppress("UNCHECKED_CAST")
            val original = chain.proceed() as Array<String>? ?: return@intercept null
            val filtered = original.filterNot { it in hidden }.toTypedArray()
            if (filtered.isEmpty()) null else filtered
        }
    }

    private fun resolveInfoPackage(info: ResolveInfo): String? =
        info.activityInfo?.packageName
            ?: info.serviceInfo?.packageName
            ?: info.providerInfo?.packageName
}
