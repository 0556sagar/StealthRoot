package com.sagar.stealthroot.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Roadmap: "libxposed/service for a real 'loaded' status indicator".
 *
 * Wraps the io.github.libxposed:service artifact, which is the Modern-API-correct way for a
 * module's OWN app to learn whether the framework currently has it loaded. Under the legacy
 * XposedBridge API, a module could just hook something in its own process and check a flag at
 * runtime; under the Modern API the module is deliberately NOT injected into its own app's
 * process any more (see the "Known issue" callouts other Modern-API modules' release notes use
 * the exact same wording for), so that trick no longer works - the framework instead pushes a
 * service connection to the module's app once it recognises it, which is what this listens for.
 *
 * IMPORTANT - verify before relying on this: this is written against the documented shape of
 * XposedServiceHelper (an OnServiceListener with onServiceBind(XposedService)/onServiceDied(),
 * and XposedService exposing frameworkName/frameworkVersion/scope), reconstructed from public
 * release notes for other Modern-API modules rather than copied from the AAR's own javadoc.
 * Double-check the exact method/property names against whatever io.github.libxposed:service
 * version Gradle actually resolves (see the dependency comment in app/build.gradle) before
 * shipping - same "scaffold, not finished" caveat the project already applies to the native
 * companion in cpp/companion.cpp.
 */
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
                context.applicationContext,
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

                    override fun onServiceDied() {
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
