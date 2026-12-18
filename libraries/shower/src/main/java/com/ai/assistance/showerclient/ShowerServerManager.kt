package com.ai.assistance.showerclient

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Helper to manage the lifecycle of the Shower server (shower-server.jar) on the device.
 *
 * This implementation is host-agnostic: it relies only on [ShellRunner] and Binder
 * registration via [ShowerBinderRegistry]. The host app is responsible for:
 * - Providing a [ShellRunner] via [ShowerEnvironment.shellRunner]
 * - Providing a staging directory via [ShowerEnvironment.stagingDirectoryProvider]
 * - Packaging `shower-server.jar` into its assets
 */
object ShowerServerManager {

    private const val TAG = "ShowerServerManager"
    private const val ASSET_JAR_NAME = "shower-server.jar"
    private const val LOCAL_JAR_NAME = "shower-server.jar"
    private val lifecycleMutex = Mutex()

    @Volatile
    var additionalTargetPackages: Set<String> = emptySet()

    @Volatile
    private var activeHost: ShowerHostIdentity? = null

    @Volatile
    private var activeLaunchNonce: String = ""

    fun currentLaunchNonce(): String = activeLaunchNonce

    private fun generateLaunchNonce(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Ensure the Shower server is started in the background.
     * Returns true if the start command was issued successfully and a Binder
     * was received within the timeout window.
     */
    suspend fun ensureServerStarted(context: Context): Boolean = lifecycleMutex.withLock {
        // 0) If we already have a responsive Binder from the handoff broadcast, just reuse it.
        if (ShowerBinderRegistry.hasAliveService()) {
            ShowerLog.d(TAG, "Shower Binder already cached and alive, skipping start")
            return@withLock true
        }

        val runner = ShowerEnvironment.shellRunner
        if (runner == null) {
            ShowerLog.e(TAG, "No ShellRunner configured in ShowerEnvironment; cannot start server")
            return@withLock false
        }

        val appContext = context.applicationContext
        val host = ShowerHostIdentity(appContext.packageName)
        activeHost = host
        val jarFile = try {
            copyJarToExternalDir(appContext)
        } catch (e: Exception) {
            ShowerLog.e(TAG, "Failed to copy shower-server.jar from assets", e)
            return@withLock false
        }

        // Clear any stale Binder / handshake before launching so polling only accepts the new server.
        ShowerBinderRegistry.setService(null)
        ShowerSessionClient.invalidateCache()

        // 1) Kill existing server (ignore errors about missing process).
        val killCmd = host.stopCommand
        ShowerLog.d(TAG, "Stopping existing Shower server (if any) with command: $killCmd")
        runner.run(killCmd, ShellIdentity.DEFAULT)

        // 2) With highest available identity, remove any stale jar and log under /data/local/tmp.
        val remoteJarPath = host.jarPath
        val remoteLogPath = host.logPath
        val cleanupCmd = "rm -f $remoteJarPath $remoteLogPath || true"
        ShowerLog.d(TAG, "Cleaning up previous Shower jar and log with command: $cleanupCmd")
        val cleanupResult = runner.run(cleanupCmd, ShellIdentity.DEFAULT)
        if (!cleanupResult.success) {
            ShowerLog.w(
                TAG,
                "Cleanup of Shower jar/log may have failed (exitCode=${cleanupResult.exitCode}). stdout='${cleanupResult.stdout}', stderr='${cleanupResult.stderr}'"
            )
        }

        // 3) Copy the jar from the host-owned public staging directory to /data/local/tmp using shell identity,
        // so that the resulting file is owned by the shell user.
        val escapedSource = jarFile.absolutePath.replace("'", "'\\''")
        val copyCmd = "cp '$escapedSource' $remoteJarPath"
        ShowerLog.d(TAG, "Copying Shower jar with shell identity using command: $copyCmd")
        val copyResult = runner.run(copyCmd, ShellIdentity.SHELL)
        if (!copyResult.success) {
            ShowerLog.e(
                TAG,
                "Failed to copy Shower jar to $remoteJarPath (exitCode=${copyResult.exitCode}). stdout='${copyResult.stdout}', stderr='${copyResult.stderr}'"
            )
            return@withLock false
        }

        // 4) Start app_process with CLASSPATH pointing to /data/local/tmp/shower-server.jar, in background.
        val targetPackagesArg = appContext.packageName
        val launchNonce = generateLaunchNonce()
        activeLaunchNonce = launchNonce
        val startCmd = "CLASSPATH=$remoteJarPath app_process -Dkiyori.shower.log=$remoteLogPath / --nice-name=${host.processName} com.ai.assistance.shower.Main $targetPackagesArg $launchNonce &"
        ShowerLog.d(TAG, "Starting Shower server with nonce handoff")
        val startResult = runner.run(startCmd, ShellIdentity.SHELL)
        if (!startResult.success) {
            ShowerLog.e(
                TAG,
                "Failed to start Shower server (exitCode=${startResult.exitCode}). stdout='${startResult.stdout}', stderr='${startResult.stderr}'"
            )
            return@withLock false
        }

        // 5) Poll for up to 10 seconds for the Binder handoff broadcast to be received and cached.
        for (attempt in 0 until 50) { // 50 * 200ms = 10s
            delay(200)
            if (ShowerBinderRegistry.hasAliveService()) {
                ShowerLog.d(
                    TAG,
                    "Shower Binder cached and alive after ~${(attempt + 1) * 200}ms"
                )
                return@withLock true
            }
        }

        ShowerLog.e(TAG, "Shower Binder was not received within the expected time")
        return@withLock false
    }

    /**
     * Stop the Shower server process if running.
     */
    suspend fun stopServer(): Boolean = lifecycleMutex.withLock {
        ShowerBinderRegistry.setService(null)
        ShowerSessionClient.invalidateCache()
        val runner = ShowerEnvironment.shellRunner
        if (runner == null) {
            ShowerLog.e(TAG, "No ShellRunner configured in ShowerEnvironment; cannot stop server")
            return@withLock false
        }
        val host = activeHost ?: return@withLock true
        val cmd = host.stopCommand
        val result = runner.run(cmd, ShellIdentity.DEFAULT)
        if (!result.success) {
            ShowerLog.e(TAG, "Failed to stop Shower server: ${result.stderr}")
        }
        return@withLock result.success
    }

    /**
     * Copy shower-server.jar from assets to an external directory.
     * The host must provide the directory owner through [ShowerEnvironment.stagingDirectoryProvider].
     */
    private suspend fun copyJarToExternalDir(context: Context): File = withContext(Dispatchers.IO) {
        val stagingDirectoryProvider = checkNotNull(ShowerEnvironment.stagingDirectoryProvider) {
            "No stagingDirectoryProvider configured in ShowerEnvironment"
        }
        val baseDir = stagingDirectoryProvider()
        check(baseDir.isDirectory || baseDir.mkdirs()) {
            "Unable to create Shower staging directory: ${baseDir.absolutePath}"
        }
        val outFile = File(baseDir, LOCAL_JAR_NAME)
        context.assets.open(ASSET_JAR_NAME).use { input ->
            FileOutputStream(outFile).use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
                output.flush()
            }
        }
        ShowerLog.d(TAG, "Copied $ASSET_JAR_NAME to ${outFile.absolutePath}")
        outFile
    }
}
