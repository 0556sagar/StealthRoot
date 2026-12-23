package com.sagar.stealthroot.ui

import java.io.DataOutputStream

/**
 * Deliberately tiny `su` wrapper - just enough to run a handful of shell commands as root for
 * [NativeCompanionInstaller]. Not a general-purpose root library (no libsu dependency, no output
 * streaming): this project only ever needs to run a short, fixed command sequence and read back
 * one exit code, so a full root-shell library would be a lot of new dependency surface for very
 * little benefit here.
 */
object RootShell {

    data class Result(val exitCode: Int, val granted: Boolean, val output: String = "")

    /**
     * Runs each of [commands] in one `su` session (so they share state, e.g. a `cd`), returning
     * the exit code of the whole session plus its combined stdout/stderr. [granted] is false when
     * `su` itself could not be started/denied - as opposed to a command inside the session merely
     * failing (that only affects [exitCode]/[output]).
     */
    fun run(commands: List<String>): Result {
        var process: Process? = null
        return try {
            process = ProcessBuilder("su").redirectErrorStream(true).start()
            DataOutputStream(process.outputStream).use { stdin ->
                for (command in commands) {
                    stdin.writeBytes("$command\n")
                }
                stdin.writeBytes("exit \$?\n")
                stdin.flush()
            }
            val output = process.inputStream.bufferedReader().readText()
            val exitCode = process.waitFor()
            Result(exitCode, granted = true, output = output)
        } catch (_: Throwable) {
            Result(exitCode = -1, granted = false)
        } finally {
            process?.destroy()
        }
    }
}
