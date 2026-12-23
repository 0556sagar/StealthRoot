package com.sagar.stealthroot.hooks

import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method

object HookUtils {

    fun log(module: XposedModule, tag: String, message: String, tr: Throwable? = null) {
        try {
            if (tr != null) {
                module.log(Log.WARN, "StealthRoot", "[StealthRoot/$tag] $message", tr)
            } else {
                module.log(Log.INFO, "StealthRoot", "[StealthRoot/$tag] $message")
            }
        } catch (_: Throwable) {
        }
    }

    fun declaresThrowable(method: Method, type: Class<out Throwable>): Boolean {
        return try {
            method.exceptionTypes.any { it.isAssignableFrom(type) }
        } catch (_: Throwable) {
            false
        }
    }

    inline fun runGuarded(
        module: XposedModule,
        tag: String,
        description: String,
        block: () -> Unit
    ) {
        try {
            block()
        } catch (t: Throwable) {
            log(module, tag, "$description failed: ${t.message}", t)
        }
    }

    fun findClassOrNull(classLoader: ClassLoader, name: String): Class<*>? {
        return try {
            Class.forName(name, false, classLoader)
        } catch (_: Throwable) {
            null
        }
    }

    fun hookMethod(
        module: XposedModule,
        tag: String,
        method: Method,
        handler: (XposedInterface.Chain) -> Any?
    ) {
        try {
            module.hook(method).intercept { chain ->
                handler(chain)
            }
        } catch (t: Throwable) {
            log(
                module,
                tag,
                "Failed to hook ${method.declaringClass.name}.${method.name}: ${t.message}",
                t
            )
        }
    }

    fun hookMethodsByName(
        module: XposedModule,
        tag: String,
        clazz: Class<*>,
        names: Set<String>,
        handler: (Method, XposedInterface.Chain) -> Any?
    ) {
        try {
            clazz.declaredMethods
                .filter { it.name in names }
                .forEach { method ->
                    hookMethod(module, tag, method) { chain ->
                        handler(method, chain)
                    }
                }
        } catch (t: Throwable) {
            log(module, tag, "Failed to enumerate methods on ${clazz.name}: ${t.message}", t)
        }
    }
}
