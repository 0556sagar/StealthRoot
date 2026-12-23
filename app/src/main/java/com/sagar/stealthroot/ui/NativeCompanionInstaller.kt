package com.sagar.stealthroot.ui

import android.content.Context
import android.os.Build
import java.io.File

/**
 * Roadmap: "Zygisk/native companion for non-Java checks". The native code itself
 * (cpp/companion.cpp) is built as an ordinary jniLibs .so and ships inside this app's APK like
 * any other native library - but Zygisk only loads modules that Magisk/KernelSU/APatch's own
 * module manager has placed under /data/adb/modules/<id>/zygisk/<abi>.so, it cannot load a
 * .so straight out of a regular app's nativeLibraryDir. So "installing" the companion means: as
 * root, create that module directory, write module.prop, and copy this app's own already-built
 * .so there under the ABI-named filenames Zygisk expects - the same pattern used by several
 * published "Zygisk helper bundled inside a normal app" projects.
 *
 * This assumes a Zygisk-compatible root solution (Magisk, KernelSU + Zygisk Next/its own
 * built-in Zygisk, or APatch) is present and `su` grants root; it does not attempt to detect
 * *which* one, since all three read /data/adb/modules the same way.
 */
object NativeCompanionInstaller {

    private const val MODULE_ID = "stealthroot_zygisk"
    private const val MODULE_DIR = "/data/adb/modules/$MODULE_ID"

    // Maps this process's reported ABI names onto the .so filenames Zygisk looks for under
    // <module>/zygisk/. These happen to already match Android's own ABI names 1:1.
    private val SUPPORTED_ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

    data class Status(val installed: Boolean, val versionName: String? = null)

    /** Reads module.prop as root; cheap enough to call on a button tap rather than caching. */
    fun checkStatus(): Status {
        val result = RootShell.run(listOf("cat $MODULE_DIR/module.prop 2>/dev/null"))
        if (!result.granted || result.exitCode != 0 || result.output.isBlank()) return Status(installed = false)
        val version = result.output.lineSequence()
            .firstOrNull { it.startsWith("version=") }
            ?.substringAfter("version=")
        return Status(installed = true, versionName = version)
    }

    /**
     * Copies this app's own native library (built from cpp/companion.cpp - see
     * app/build.gradle's externalNativeBuild block) into a new Magisk-format module directory.
     * Returns true only if root was granted and every step succeeded; the caller still needs to
     * tell the user to reboot, since Zygisk only (re)loads modules at boot.
     */
    fun install(context: Context): Boolean {
        val nativeLibDir = context.applicationInfo.nativeLibraryDir
        val soName = "libstealthroot_zygisk.so"
        val availableAbis = Build.SUPPORTED_ABIS.filter { it in SUPPORTED_ABIS }
        if (availableAbis.isEmpty()) return false

        // This app only has its *own* ABI's .so already extracted on disk (nativeLibraryDir); for
        // a multi-ABI device, the other ABIs' libraries live inside the APK itself. Rather than
        // unzip the APK here, we only install for the device's primary (first-listed, already
        // running) ABI - the overwhelmingly common case on real devices - and note the
        // limitation rather than silently installing something that won't load on a secondary ABI.
        val primaryAbi = availableAbis.first()
        val sourcePath = "$nativeLibDir/$soName"

        val moduleProp = buildString {
            appendLine("id=$MODULE_ID")
            appendLine("name=StealthRoot Zygisk Companion")
            appendLine("version=v1")
            appendLine("versionCode=1")
            appendLine("author=sagar")
            appendLine(
                "description=Native Zygisk companion for StealthRoot - unmounts Magisk/module " +
                    "mounts from a hooked app's own mount namespace. Managed from the StealthRoot app."
            )
        }

        val stagedProp = File(context.cacheDir, "module.prop").apply { writeText(moduleProp) }

        val commands = listOf(
            "mkdir -p $MODULE_DIR/zygisk",
            "cp '${stagedProp.absolutePath}' $MODULE_DIR/module.prop",
            "touch $MODULE_DIR/skip_mount",
            "cp '$sourcePath' $MODULE_DIR/zygisk/$primaryAbi.so",
            "chmod 644 $MODULE_DIR/module.prop $MODULE_DIR/zygisk/$primaryAbi.so",
            "chmod 755 $MODULE_DIR $MODULE_DIR/zygisk",
            "chcon u:object_r:system_file:s0 $MODULE_DIR/zygisk/$primaryAbi.so 2>/dev/null || true",
        )
        val result = RootShell.run(commands)
        stagedProp.delete()
        return result.granted && result.exitCode == 0
    }

    fun uninstall(): Boolean {
        val result = RootShell.run(listOf("rm -rf $MODULE_DIR"))
        return result.granted && result.exitCode == 0
    }
}
