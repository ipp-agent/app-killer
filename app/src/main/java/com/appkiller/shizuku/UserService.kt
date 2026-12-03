package com.appkiller.shizuku

import android.os.RemoteException
import com.appkiller.IUserService
import java.util.concurrent.TimeUnit

/**
 * Runs in a separate process launched by Shizuku with the shell (uid 2000) identity.
 *
 * This is the modern replacement for the deprecated `Shizuku.newProcess`, which can hang and
 * produce no output on current Shizuku server versions. Because this process really runs as
 * shell, plain `Runtime.exec` against `/system/bin/sh` works reliably for `ps`, `/proc` reads
 * and `am force-stop`.
 *
 * The class is NOT registered in the manifest — Shizuku instantiates it directly from the
 * `ComponentName` passed to `UserServiceArgs`.
 */
class UserService : IUserService.Stub() {

    @Throws(RemoteException::class)
    override fun destroy() {
        System.exit(0)
    }

    @Throws(RemoteException::class)
    override fun exec(command: String, timeoutMs: Int): Array<String> {
        val process = try {
            Runtime.getRuntime().exec(arrayOf("/system/bin/sh", "-c", command))
        } catch (t: Throwable) {
            return arrayOf("-1", "", "exec failed: ${t.message}")
        }

        val stdout = StringBuilder()
        val stderr = StringBuilder()
        val stdoutReader = Thread {
            runCatching { process.inputStream.bufferedReader().use { stdout.append(it.readText()) } }
        }
        val stderrReader = Thread {
            runCatching { process.errorStream.bufferedReader().use { stderr.append(it.readText()) } }
        }
        stdoutReader.start()
        stderrReader.start()
        // Close the child's stdin so commands that read stdin receive EOF instead of hanging.
        runCatching { process.outputStream.close() }

        val finished = runCatching {
            process.waitFor(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
        }.getOrDefault(false)
        if (!finished) {
            runCatching { process.destroy() }
        }
        runCatching { stdoutReader.join(1_000L) }
        runCatching { stderrReader.join(1_000L) }

        val exitCode = if (finished) runCatching { process.exitValue() }.getOrDefault(-1) else -1
        return arrayOf(exitCode.toString(), stdout.toString(), stderr.toString())
    }
}
