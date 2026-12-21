package com.sagar.stealthroot.hooks

import android.os.Build
import java.lang.reflect.Field

/**
 * Best-effort patch of a few android.os.Build fields that rootbeer-style
 * checks read directly (no method call involved, so there's nothing to
 * "hook" in the usual sense - the only lever is overwriting the field).
 *
 * Known limitation, and why this defaults OFF: on current ART, code that
 * reads Build.TAGS can have the value inlined by the Kotlin/Java compiler at
 * the *caller's* build time if it was treated as a compile-time constant,
 * in which case changing the field here at runtime changes nothing for that
 * caller. It still helps against the much more common case of code that
 * reads the field dynamically/reflectively. Treat this as a bonus layer, not
 * a guarantee - RootHider's su-binary and PackageHider's package-manager
 * hooks above are the parts doing most of the real work.
 */
object BuildPropHider {

    fun patch() {
        setStaticField(Build::class.java, "TAGS", "release-keys")
        setStaticField(Build::class.java, "TYPE", "user")
        setStaticField(Build::class.java, "FINGERPRINT", sanitizeFingerprint(Build.FINGERPRINT))
    }

    private fun sanitizeFingerprint(original: String): String =
        original.replace("test-keys", "release-keys").replace("userdebug", "user")

    private fun setStaticField(clazz: Class<*>, name: String, value: String) {
        val field: Field = clazz.getDeclaredField(name)
        field.isAccessible = true
        field.set(null, value)
    }
}
