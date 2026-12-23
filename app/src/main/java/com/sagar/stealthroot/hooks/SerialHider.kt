package com.sagar.stealthroot.hooks

import android.os.Build
import io.github.libxposed.api.XposedInterface

object SerialHider {

    private const val TAG = "SerialHider"
    private val SERIAL_PROP_KEYS = setOf("ro.serialno", "ro.boot.serialno")

    fun installHooks(
        module: XposedInterface,
        classLoader: ClassLoader,
        serial: String?
    ) {
        if (serial.isNullOrBlank()) return

        HookUtils.runGuarded(module, TAG, "Spoof Build.SERIAL") {
            val field = Build::class.java.getDeclaredField("SERIAL")
            field.isAccessible = true
            field.set(null, serial)
        }

        HookUtils.runGuarded(module, TAG, "Hook Build.getSerial") {
            HookUtils.hookMethodsByName(module, TAG, Build::class.java, setOf("getSerial")) { _, _ ->
                serial
            }
        }

        HookUtils.runGuarded(module, TAG, "Hook SystemProperties serial") {
            val sysProps = HookUtils.findClassOrNull(classLoader, "android.os.SystemProperties")
                ?: return@runGuarded
            HookUtils.hookMethodsByName(module, TAG, sysProps, setOf("get")) { _, chain ->
                val key = chain.args.firstOrNull() as? String
                if (key in SERIAL_PROP_KEYS) {
                    serial
                } else {
                    chain.proceed()
                }
            }
        }
    }
}
