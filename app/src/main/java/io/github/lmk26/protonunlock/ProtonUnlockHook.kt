package io.github.lmk26.protonunlock

import android.app.Application
import android.content.Context
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface

class ProtonUnlockHook : XposedModule() {

    @Volatile
    private var processName: String? = null

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        processName = param.processName
        XLog.sink = { priority, message, throwable ->
            log(priority, XLog.TAG, message, throwable)
        }
    }

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        if (!param.isFirstPackage || param.packageName != TARGET_PACKAGE) return
        val currentProcess = processName
        if (!currentProcess.isNullOrEmpty() && currentProcess != TARGET_PACKAGE) return

        val moduleInfo = runCatching { getModuleApplicationInfo() }.getOrNull()
        try {
            val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
            hook(attach).intercept { chain ->
                val result = chain.proceed()
                val context = chain.getArg(0) as? Context
                if (context != null) {
                    NativeLoader.patchAsync(context, moduleInfo)
                }
                result
            }
        } catch (t: Throwable) {
            XLog.e("hook Application.attach failed", t)
        }
    }

    companion object {
        const val TARGET_PACKAGE = "ch.protonmail.android"
    }
}
