package com.sagar.stealthroot.hooks

import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.pm.VersionedPackage
import io.github.libxposed.api.XposedInterface

object PackageHider {

    private const val TAG = "PackageHider"
    private const val SELF_PACKAGE = "com.sagar.stealthroot"

    private val LIST_FILTER_METHODS = setOf(
        "getInstalledPackages",
        "getInstalledPackagesAsUser",
        "getInstalledApplications",
        "getInstalledApplicationsAsUser",
        "getPackagesHoldingPermissions",
        "getPreferredPackages"
    )

    private val NAME_LOOKUP_METHODS = setOf(
        "getPackageInfo",
        "getPackageInfoAsUser",
        "getApplicationInfo",
        "getApplicationInfoAsUser",
        "getPackageUid",
        "getPackageUidAsUser",
        "getPackageGids"
    )

    private val LAUNCH_INTENT_METHODS = setOf(
        "getLaunchIntentForPackage",
        "getLeanbackLaunchIntentForPackage"
    )

    private val QUERY_INTENT_METHODS = setOf(
        "queryIntentActivities",
        "queryIntentActivityOptions",
        "queryIntentServices",
        "queryBroadcastReceivers",
        "queryContentProviders"
    )

    private val RESOLVE_METHODS = setOf(
        "resolveActivity",
        "resolveService",
        "resolveContentProvider"
    )

    fun installHooks(
        module: XposedInterface,
        classLoader: ClassLoader,
        hiddenPackages: Set<String>
    ) {
        val hidden = (hiddenPackages + SELF_PACKAGE)
            .filter(String::isNotBlank)
            .toSet()

        val pmClass = try {
            Class.forName("android.app.ApplicationPackageManager", false, classLoader)
        } catch (t: Throwable) {
            HookUtils.log(module, TAG, "ApplicationPackageManager lookup unavailable", t)
            return
        }

        pmClass.declaredMethods.forEach { method ->
            try {
                when (method.name) {
                    in LIST_FILTER_METHODS -> {
                        module.hook(method).intercept { chain ->
                            val res = chain.proceed()
                            try {
                                if (res is List<*>) {
                                    res.filter { !isHiddenItem(it, hidden) }.toMutableList()
                                } else {
                                    res
                                }
                            } catch (t: Throwable) {
                                HookUtils.log(module, TAG, "Error filtering ${method.name}", t)
                                res
                            }
                        }
                    }

                    in NAME_LOOKUP_METHODS -> {
                        val canThrowNotFound = HookUtils.declaresThrowable(
                            method,
                            PackageManager.NameNotFoundException::class.java
                        )
                        module.hook(method).intercept { chain ->
                            val pkg = extractPackageArg(chain.args.firstOrNull())
                            if (pkg != null && pkg in hidden && canThrowNotFound) {
                                throw PackageManager.NameNotFoundException(pkg)
                            }
                            chain.proceed()
                        }
                    }

                    in LAUNCH_INTENT_METHODS -> {
                        module.hook(method).intercept { chain ->
                            val pkg = chain.args.firstOrNull() as? String
                            if (pkg != null && pkg in hidden) {
                                null
                            } else {
                                chain.proceed()
                            }
                        }
                    }

                    in QUERY_INTENT_METHODS -> {
                        module.hook(method).intercept { chain ->
                            val res = chain.proceed()
                            try {
                                if (res is List<*>) {
                                    res.filter { !isHiddenItem(it, hidden) }.toMutableList()
                                } else {
                                    res
                                }
                            } catch (t: Throwable) {
                                HookUtils.log(module, TAG, "Error filtering ${method.name}", t)
                                res
                            }
                        }
                    }

                    in RESOLVE_METHODS -> {
                        module.hook(method).intercept { chain ->
                            val res = chain.proceed()
                            try {
                                if (res != null && isHiddenItem(res, hidden)) {
                                    null
                                } else {
                                    res
                                }
                            } catch (t: Throwable) {
                                HookUtils.log(module, TAG, "Error filtering ${method.name}", t)
                                res
                            }
                        }
                    }

                    "getPackagesForUid" -> {
                        module.hook(method).intercept { chain ->
                            val res = chain.proceed()
                            try {
                                if (res is Array<*>) {
                                    res.filterIsInstance<String>()
                                        .filter { it !in hidden }
                                        .toTypedArray()
                                } else {
                                    res
                                }
                            } catch (t: Throwable) {
                                HookUtils.log(module, TAG, "Error filtering getPackagesForUid", t)
                                res
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                HookUtils.log(
                    module,
                    TAG,
                    "Failed to hook ${method.name}(${method.parameterTypes.joinToString { it.simpleName }})",
                    t
                )
            }
        }
    }

    private fun extractPackageArg(arg: Any?): String? {
        return when (arg) {
            is String -> arg
            is VersionedPackage -> arg.packageName
            else -> null
        }
    }

    private fun isHiddenItem(item: Any?, hidden: Set<String>): Boolean {
        if (item == null) return false
        val pkg = when (item) {
            is PackageInfo -> item.packageName
            is ApplicationInfo -> item.packageName
            is ComponentInfo -> item.packageName
            is ResolveInfo -> {
                item.activityInfo?.packageName
                    ?: item.serviceInfo?.packageName
                    ?: item.providerInfo?.packageName
                    ?: item.resolvePackageName
            }
            else -> null
        }
        return pkg != null && pkg in hidden
    }
}
