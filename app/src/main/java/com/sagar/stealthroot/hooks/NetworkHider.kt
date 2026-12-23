package com.sagar.stealthroot.hooks

import android.bluetooth.BluetoothAdapter
import android.net.wifi.WifiInfo
import io.github.libxposed.api.XposedInterface
import java.net.NetworkInterface

data class NetworkConfig(
    val wifiMac: String? = null,
    val bssid: String? = null,
    val ssid: String? = null,
    val bluetoothMac: String? = null
) {
    fun isConfigured(): Boolean = listOf(wifiMac, bssid, ssid, bluetoothMac)
        .any { !it.isNullOrBlank() }
}

object NetworkHider {

    private const val TAG = "NetworkHider"

    fun installHooks(
        module: XposedInterface,
        @Suppress("UNUSED_PARAMETER") classLoader: ClassLoader,
        config: NetworkConfig
    ) {
        if (!config.isConfigured()) return

        HookUtils.runGuarded(module, TAG, "Hook WifiInfo") {
            val wifiClass = WifiInfo::class.java
            config.wifiMac?.takeIf { it.isNotBlank() }?.let { mac ->
                HookUtils.hookMethodsByName(module, TAG, wifiClass, setOf("getMacAddress")) { _, _ ->
                    mac
                }
            }
            config.bssid?.takeIf { it.isNotBlank() }?.let { bssid ->
                HookUtils.hookMethodsByName(module, TAG, wifiClass, setOf("getBSSID")) { _, _ ->
                    bssid
                }
            }
            config.ssid?.takeIf { it.isNotBlank() }?.let { rawSsid ->
                val formatted = if (rawSsid.startsWith("\"") && rawSsid.endsWith("\"")) {
                    rawSsid
                } else {
                    "\"$rawSsid\""
                }
                HookUtils.hookMethodsByName(module, TAG, wifiClass, setOf("getSSID")) { _, _ ->
                    formatted
                }
            }
        }

        config.bluetoothMac?.takeIf { it.isNotBlank() }?.let { btMac ->
            HookUtils.runGuarded(module, TAG, "Hook BluetoothAdapter.getAddress") {
                HookUtils.hookMethodsByName(
                    module,
                    TAG,
                    BluetoothAdapter::class.java,
                    setOf("getAddress")
                ) { _, _ ->
                    btMac
                }
            }
        }

        config.wifiMac?.takeIf { it.isNotBlank() }?.let { mac ->
            val macBytes = parseMacBytes(mac)
            if (macBytes != null) {
                HookUtils.runGuarded(module, TAG, "Hook NetworkInterface.getHardwareAddress") {
                    HookUtils.hookMethodsByName(
                        module,
                        TAG,
                        NetworkInterface::class.java,
                        setOf("getHardwareAddress")
                    ) { _, chain ->
                        val iface = chain.thisObject as? NetworkInterface
                        if (iface?.name == "wlan0") {
                            macBytes.copyOf()
                        } else {
                            chain.proceed()
                        }
                    }
                }
            }
        }
    }

    private fun parseMacBytes(mac: String): ByteArray? {
        val parts = mac.trim().split(":", "-")
        if (parts.size != 6) return null
        return try {
            ByteArray(6) { i -> parts[i].toInt(16).toByte() }
        } catch (_: Throwable) {
            null
        }
    }
}
