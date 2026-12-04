package com.iosprovisioningrefresher

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessHandler
import java.nio.file.Path

data class CmdResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val timedOut: Boolean,
) {
    val output: String get() = if (stderr.isBlank()) stdout else "$stdout\n$stderr"
}

/** Minimal blocking process runner used for `xcodebuild` / `xcrun`. */
object Shell {

    fun run(
        command: String,
        args: List<String>,
        workDir: Path? = null,
        timeoutMs: Int = 60_000,
    ): CmdResult {
        val cmdLine = GeneralCommandLine(command).withParameters(args).withCharset(Charsets.UTF_8)
        workDir?.let { cmdLine.withWorkDirectory(it.toString()) }
        return run(cmdLine, timeoutMs)
    }

    fun run(cmdLine: GeneralCommandLine, timeoutMs: Int = 60_000): CmdResult {
        val processOutput = CapturingProcessHandler(cmdLine).runProcess(timeoutMs)
        return CmdResult(
            exitCode = if (processOutput.isTimeout) -1 else processOutput.exitCode,
            stdout = processOutput.stdout,
            stderr = processOutput.stderr,
            timedOut = processOutput.isTimeout,
        )
    }
}
