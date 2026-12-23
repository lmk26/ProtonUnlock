package io.github.lmk26.protonunlock

import android.util.Log

internal object XLog {
    const val TAG = "ProtonUnlock"

    @Volatile
    var sink: ((priority: Int, message: String, throwable: Throwable?) -> Unit)? = null

    fun i(message: String) {
        Log.i(TAG, message)
        sink?.invoke(Log.INFO, message, null)
    }

    fun e(message: String, throwable: Throwable? = null) {
        Log.e(TAG, message, throwable)
        sink?.invoke(Log.ERROR, message, throwable)
    }
}
