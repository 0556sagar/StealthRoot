package com.sagar.stealthroot.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

object StatusReporter {

    data class Status(
        val serviceConnected: Boolean,
        val frameworkName: String? = null,
        val frameworkVersion: String? = null,
        val scope: List<String> = emptyList(),
    )

    fun interface Listener {
        fun onStatusChanged(status: Status)
    }

    private const val TAG = "StealthRoot/Status"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val registered = AtomicBoolean(false)

    @Volatile
    private var listenerRef: WeakReference<Listener>? = null

    @Volatile
    private var lastStatus: Status = Status(serviceConnected = false)

    /**
     * Registers for live status updates. Safe to call across Activity recreations: the underlying
     * XposedServiceHelper listener is registered only once per process, and the UI listener is
     * held via WeakReference so Activities are never leaked.
     */
    fun register(context: Context, listener: Listener) {
        listenerRef = WeakReference(listener)
        if (registered.get()) {
            notifyStatus(lastStatus)
            return
        }

        try {
            if (!registered.compareAndSet(false, true)) {
                notifyStatus(lastStatus)
                return
            }
            XposedServiceHelper.registerListener(
                object : XposedServiceHelper.OnServiceListener {
                    override fun onServiceBind(service: XposedService) {
                        val status = Status(
                            serviceConnected = true,
                            frameworkName = service.frameworkName,
                            frameworkVersion = service.frameworkVersion?.toString() ?: "unknown",
                            scope = service.scope?.toList().orEmpty(),
                        )
                        lastStatus = status
                        notifyStatus(status)
                    }

                    override fun onServiceDied(service: XposedService) {
                        val status = Status(serviceConnected = false)
                        lastStatus = status
                        notifyStatus(status)
                    }
                },
            )
        } catch (e: LinkageError) {
            registered.set(false)
            Log.w(TAG, "XposedServiceHelper API mismatch, falling back to static status hint", e)
            notifyStatus(Status(serviceConnected = false))
        } catch (e: Exception) {
            registered.set(false)
            // Missing/mismatched service artifact, or no framework support on this device/LSPosed
            // version - fail soft to the static setup-hint string rather than crash the app.
            Log.w(TAG, "XposedServiceHelper unavailable, falling back to the static status hint", e)
            notifyStatus(Status(serviceConnected = false))
        }
    }

    /** Clears the active UI listener reference (call from Activity.onDestroy). */
    fun unregister() {
        listenerRef = null
    }

    private fun notifyStatus(status: Status) {
        mainHandler.post {
            listenerRef?.get()?.onStatusChanged(status)
        }
    }
}
