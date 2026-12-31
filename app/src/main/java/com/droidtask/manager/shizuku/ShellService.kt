package com.droidtask.manager.shizuku

import com.droidtask.manager.IShellService
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

class ShellService : IShellService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun execCommand(command: String?): String {
        if (command.isNullOrBlank()) return ""
        return try {
            val process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()

            val reader = BufferedReader(InputStreamReader(process.inputStream))
            val sb = StringBuilder()
            val maxChars = 250_000
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                if (sb.length + (line?.length ?: 0) + 1 > maxChars) {
                    sb.append("\n...[Truncated]")
                    break
                }
                sb.append(line).append('\n')
            }
            val finished = process.waitFor(8, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                sb.append("\n[Timed out]")
            }
            sb.toString()
        } catch (e: Exception) {
            "ERROR: ${e.message}"
        }
    }
}
