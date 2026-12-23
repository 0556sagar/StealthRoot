package com.sagar.stealthroot.hooks

import android.media.MediaDrm
import io.github.libxposed.api.XposedInterface

object MediaDrmHider {

    private const val TAG = "MediaDrmHider"

    fun installHooks(
        module: XposedInterface,
        @Suppress("UNUSED_PARAMETER") classLoader: ClassLoader,
        deviceUniqueIdHex: String?
    ) {
        if (deviceUniqueIdHex.isNullOrBlank()) return
        val spoofedBytes = parseDeviceUniqueId(deviceUniqueIdHex) ?: return

        HookUtils.runGuarded(module, TAG, "Hook MediaDrm.getPropertyByteArray") {
            HookUtils.hookMethodsByName(
                module,
                TAG,
                MediaDrm::class.java,
                setOf("getPropertyByteArray")
            ) { _, chain ->
                val propName = chain.args.firstOrNull() as? String
                if (propName == MediaDrm.PROPERTY_DEVICE_UNIQUE_ID) {
                    spoofedBytes.copyOf()
                } else {
                    chain.proceed()
                }
            }
        }
    }

    private fun parseDeviceUniqueId(value: String): ByteArray? {
        val cleaned = value.trim()
        if (cleaned.isEmpty()) return null
        val hexOnly = cleaned.replace(":", "").replace("-", "")
        if (hexOnly.length % 2 == 0 && hexOnly.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return ByteArray(hexOnly.length / 2) { i ->
                hexOnly.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        }
        return cleaned.toByteArray(Charsets.UTF_8)
    }
}
