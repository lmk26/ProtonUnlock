package io.github.lmk26.protonunlock

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.SystemClock
import java.io.File
import java.util.zip.ZipFile

internal object NativeLoader {
    private const val LIB_NAME = "libproton_unlock.so"
    private const val LIB_ENTRY = "lib/arm64-v8a/libproton_unlock.so"
    private const val RETRY_TIMEOUT_MS = 60_000L
    private const val RETRY_INTERVAL_MS = 100L

    @Volatile
    private var started = false

    fun patchAsync(context: Context, moduleInfo: ApplicationInfo?) {
        synchronized(this) {
            if (started) return
            started = true
        }
        val appContext = context.applicationContext ?: context
        Thread({ work(appContext, moduleInfo) }, "ProtonUnlock-Patcher").apply {
            isDaemon = true
        }.start()
    }

    private fun work(context: Context, moduleInfo: ApplicationInfo?) {
        if (!loadNative(context, moduleInfo)) {
            XLog.e("failed to load $LIB_NAME")
            return
        }

        val deadline = SystemClock.elapsedRealtime() + RETRY_TIMEOUT_MS
        while (SystemClock.elapsedRealtime() < deadline) {
            val code = try {
                patchWhenReady()
            } catch (t: Throwable) {
                XLog.e("patchWhenReady failed", t)
                return
            }
            when (code) {
                0 -> {
                    XLog.i("free account limit disabled")
                    return
                }
                1 -> {
                    XLog.i("already patched")
                    return
                }
                -1 -> Unit
                -2 -> {
                    XLog.e("target signature not found in libmail_uniffi.so (unsupported version?)")
                    return
                }
                else -> {
                    XLog.e("native patch failed: code=$code")
                    return
                }
            }
            SystemClock.sleep(RETRY_INTERVAL_MS)
        }
        XLog.e("timeout waiting for libmail_uniffi.so")
    }

    private fun loadNative(context: Context, moduleInfo: ApplicationInfo?): Boolean {
        val attempts = mutableListOf<Pair<String, () -> Unit>>()
        attempts += "System.loadLibrary" to { System.loadLibrary("proton_unlock") }

        moduleInfo?.nativeLibraryDir?.let { nativeDir ->
            val file = File(nativeDir, LIB_NAME)
            attempts += "nativeLibraryDir $file" to { System.load(file.absolutePath) }
        }

        val modulePath = moduleInfo?.sourceDir
        if (!modulePath.isNullOrEmpty()) {
            val packageDir = File(modulePath).parentFile
            if (packageDir != null) {
                for (relative in listOf("lib/arm64", "lib/arm64-v8a")) {
                    val file = File(packageDir, "$relative/$LIB_NAME")
                    attempts += "module dir $file" to { System.load(file.absolutePath) }
                }
            }
            val extracted = File(context.codeCacheDir, LIB_NAME)
            attempts += "extract from module apk" to {
                extractLibrary(modulePath, extracted)
                System.load(extracted.absolutePath)
            }
        }

        for ((name, load) in attempts) {
            try {
                load()
                XLog.i("native library loaded via $name")
                return true
            } catch (_: Throwable) {
            }
        }
        return false
    }

    private fun extractLibrary(modulePath: String, output: File) {
        ZipFile(modulePath).use { zip ->
            val entry = zip.getEntry(LIB_ENTRY)
                ?: error("missing $LIB_ENTRY in module apk")
            zip.getInputStream(entry).use { input ->
                output.outputStream().use { outputStream ->
                    input.copyTo(outputStream)
                }
            }
        }
        output.setReadable(true, false)
        output.setExecutable(true, false)
    }
}
