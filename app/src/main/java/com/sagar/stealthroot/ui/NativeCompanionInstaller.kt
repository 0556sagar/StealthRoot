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

    /** Reads module.prop as root and verifies the companion isn't disabled/removed and has a .so. */
    fun checkStatus(): Status {
        val result = RootShell.run(
            listOf(
                "test -f $MODULE_DIR/module.prop && " +
                    "test ! -f $MODULE_DIR/disable && " +
                    "test ! -f $MODULE_DIR/remove && " +
                    "ls $MODULE_DIR/zygisk/*.so >/dev/null 2>&1 && " +
                    "cat $MODULE_DIR/module.prop"
            )
        )
        if (!result.granted || result.exitCode != 0 || result.output.isBlank()) {
            return Status(installed = false)
        }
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

        // Prefer the ABI matching nativeLibraryDir itself if recognized, falling back to the
        // device's primary ABI.
        val dirAbi = File(nativeLibDir).name.takeIf { it in SUPPORTED_ABIS }
        val primaryAbi = dirAbi ?: availableAbis.first()
        val sourcePath = "$nativeLibDir/$soName"
        if (!File(sourcePath).exists()) return false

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
        val targetSo = "$MODULE_DIR/zygisk/$primaryAbi.so"

        val commands = listOf(
            "set -e",
            "mkdir -p $MODULE_DIR/zygisk",
            "cp '${stagedProp.absolutePath}' $MODULE_DIR/module.prop",
            "touch $MODULE_DIR/skip_mount",
            "cp '$sourcePath' $targetSo",
            "chmod 644 $MODULE_DIR/module.prop $targetSo",
            "chmod 755 $MODULE_DIR $MODULE_DIR/zygisk",
            "chcon u:object_r:system_file:s0 $targetSo 2>/dev/null || true",
            "test -s $targetSo",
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
