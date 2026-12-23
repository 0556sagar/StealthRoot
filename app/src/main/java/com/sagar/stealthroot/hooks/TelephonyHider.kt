package com.sagar.stealthroot.hooks

import android.telephony.TelephonyManager
import io.github.libxposed.api.XposedInterface

data class TelephonyConfig(
    val imei: String? = null,
    val iccid: String? = null,
    val imsi: String? = null,
    val phoneNumber: String? = null,
    val operatorCode: String? = null,
    val operatorName: String? = null,
    val countryIso: String? = null
) {
    fun isConfigured(): Boolean = listOf(
        imei,
        iccid,
        imsi,
        phoneNumber,
        operatorCode,
        operatorName,
        countryIso
    ).any { !it.isNullOrBlank() }
}

object TelephonyHider {

    private const val TAG = "TelephonyHider"

    fun installHooks(
        module: XposedInterface,
        @Suppress("UNUSED_PARAMETER") classLoader: ClassLoader,
        config: TelephonyConfig
    ) {
        if (!config.isConfigured()) return

        HookUtils.runGuarded(module, TAG, "Hook TelephonyManager") {
            val tmClass = TelephonyManager::class.java
            hookIfConfigured(module, tmClass, setOf("getDeviceId", "getImei"), config.imei)
            hookIfConfigured(module, tmClass, setOf("getSimSerialNumber"), config.iccid)
            hookIfConfigured(module, tmClass, setOf("getSubscriberId"), config.imsi)
            hookIfConfigured(module, tmClass, setOf("getLine1Number"), config.phoneNumber)
            hookIfConfigured(
                module,
                tmClass,
                setOf("getNetworkOperator", "getSimOperator"),
                config.operatorCode
            )
            hookIfConfigured(
                module,
                tmClass,
                setOf("getNetworkOperatorName", "getSimOperatorName"),
                config.operatorName
            )
            hookIfConfigured(
                module,
                tmClass,
                setOf("getNetworkCountryIso", "getSimCountryIso"),
                config.countryIso
            )
        }
    }

    private fun hookIfConfigured(
        module: XposedInterface,
        clazz: Class<*>,
        methodNames: Set<String>,
        value: String?
    ) {
        if (value.isNullOrBlank()) return
        HookUtils.hookMethodsByName(module, TAG, clazz, methodNames) { _, _ ->
            value
        }
    }
}
