package com.sagar.stealthroot.hooks

import android.provider.Settings
import io.github.libxposed.api.XposedInterface

object AndroidIdHider {

    private const val TAG = "AndroidIdHider"
    private val TARGET_METHODS = setOf("getString", "getStringForUser")

    fun installHooks(
        module: XposedInterface,
        @Suppress("UNUSED_PARAMETER") classLoader: ClassLoader,
        androidId: String?
    ) {
        if (androidId.isNullOrBlank()) return

        HookUtils.runGuarded(module, TAG, "Hook Settings.Secure ANDROID_ID") {
            HookUtils.hookMethodsByName(
                module,
                TAG,
                Settings.Secure::class.java,
                TARGET_METHODS
            ) { _, chain ->
                // Settings.Secure.getString() takes 1 arg (the key at index 0),
                // getStringForUser() takes 2 args (key at 0, user ID at 1)
                val key = chain.args.getOrNull(0) as? String
                if (key == Settings.Secure.ANDROID_ID) {
                    androidId
                } else {
                    chain.proceed()
                }
            }
        }
    }
}
