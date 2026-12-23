package com.sagar.stealthroot.hooks

import io.github.libxposed.api.XposedInterface

object AdvertisingIdHider {

    private const val TAG = "AdvertisingIdHider"
    private const val AD_INFO_CLASS =
        "com.google.android.gms.ads.identifier.AdvertisingIdClient\$Info"

    fun installHooks(
        module: XposedInterface,
        classLoader: ClassLoader,
        advertisingId: String?
    ) {
        if (advertisingId.isNullOrBlank()) return

        HookUtils.runGuarded(module, TAG, "Hook AdvertisingIdClient.Info.getId") {
            val infoClass = HookUtils.findClassOrNull(classLoader, AD_INFO_CLASS)
                ?: return@runGuarded
            HookUtils.hookMethodsByName(module, TAG, infoClass, setOf("getId")) { _, _ ->
                advertisingId
            }
        }
    }
}
