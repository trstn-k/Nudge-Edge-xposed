package com.nudge.edge.plus

import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import com.topjohnwu.superuser.ipc.RootService
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * Runs as root (libsu starts it in its own process). Gives Nudge+ binders that call system services with root's
 * identity: the root counterpart of Shizuku's `ShizukuBinderWrapper`, used for features that talk to system services
 * directly (per-app volume through IAudioService).
 */
class PlusRootService : RootService() {

    override fun onBind(intent: Intent): IBinder = object : IPlusRootService.Stub() {
        override fun systemService(name: String?): IBinder? {
            if (name.isNullOrBlank()) return null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { HiddenApiBypass.addHiddenApiExemptions("L") }
            }
            val target = runCatching {
                Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String::class.java)
                    .invoke(null, name) as? IBinder
            }.getOrNull() ?: return null
            // Only the app that asked may use it: the binder acts as root.
            return ForwardingBinder(target, allowedUid = Binder.getCallingUid())
        }
    }
}

/** Passes every transaction on to [target] unchanged; the call is made from this (root) process. */
private class ForwardingBinder(private val target: IBinder, private val allowedUid: Int) : Binder() {
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (getCallingUid() != allowedUid) return false
        return target.transact(code, data, reply, flags)
    }
}
