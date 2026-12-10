package com.nudge.edge.xposed

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import java.util.Calendar

/**
 * State that lives inside the SystemUI process: config, debug log ring buffer, heartbeat.
 *
 * All Settings.Global I/O happens on a private worker thread, never in onDraw / onMotionEvent.
 * Everything here swallows its own exceptions: SystemUI must never crash because of Nudge.
 */
internal object BackHookRuntime {
    private const val TAG = "NudgeBackHook"
    private const val FLUSH_DELAY_MS = 400L

    /** Current config. Starts disabled: until Nudge's config is read, SystemUI draws the stock arrow. */
    @Volatile
    var config: BackHookConfig = BackHookConfig()
        private set

    @Volatile
    var hookStatus: String = "none"

    /** Per-feature status ([HookFeatures]), reported in the heartbeat as `f.<feature>=…`. */
    private val features = java.util.concurrent.ConcurrentHashMap<String, HookFeatureStatus>()

    /** Records a feature's status; once the heartbeat has been written, a change rewrites it. */
    fun setFeature(feature: String, status: HookFeatureStatus) {
        try {
            if (features.put(feature, status) == status) return
            val ctx = appContext ?: return
            worker().post { writeHeartbeat(ctx) }
        } catch (_: Throwable) {
        }
    }

    /** Set by [BackHookModule]; used to mirror log lines into the framework (Vector) log. */
    @Volatile
    var frameworkLogger: ((String) -> Unit)? = null

    @Volatile
    var frameworkInfo: String = "?"

    @Volatile
    private var appContext: Context? = null

    /** How old a restart command may be and still be honoured (guards against replays). */
    private const val COMMAND_MAX_AGE_MS = 20_000L

    @Volatile
    private var restarting = false

    private val lines = ArrayDeque<String>()
    private var flushScheduled = false
    private var worker: Handler? = null

    private fun worker(): Handler {
        worker?.let { return it }
        synchronized(this) {
            worker?.let { return it }
            val thread = HandlerThread("NudgeBackHook").apply { start() }
            return Handler(thread.looper).also { worker = it }
        }
    }

    fun log(message: String) {
        try {
            val line = timestamp() + " " + message
            synchronized(lines) {
                lines.addLast(line)
                while (lines.size > BackHookContract.LOG_LINES) lines.removeFirst()
            }
            try {
                frameworkLogger?.invoke(message)
            } catch (_: Throwable) {
            }
            scheduleFlush()
        } catch (_: Throwable) {
        }
    }

    fun logError(where: String, t: Throwable) {
        log("ERROR in $where: ${Log.getStackTraceString(t).lineSequence().take(6).joinToString(" | ")}")
    }

    private fun timestamp(): String {
        val c = Calendar.getInstance()
        return String.format(
            java.util.Locale.ROOT,
            "%02d:%02d:%02d.%03d",
            c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), c.get(Calendar.SECOND), c.get(Calendar.MILLISECOND)
        )
    }

    private fun scheduleFlush() {
        if (appContext == null) return // flushed once the context is known
        synchronized(lines) {
            if (flushScheduled) return
            flushScheduled = true
        }
        worker().postDelayed({ flushNow() }, FLUSH_DELAY_MS)
    }

    private fun flushNow() {
        val ctx = appContext ?: return
        val text: String
        synchronized(lines) {
            flushScheduled = false
            text = lines.joinToString("\n")
        }
        try {
            Settings.Global.putString(ctx.contentResolver, BackHookContract.KEY_LOG, text)
        } catch (t: Throwable) {
            Log.w(TAG, "log flush failed", t)
        }
    }

    /**
     * Called from hooks with any SystemUI context. The first call wires up config + observer + heartbeat
     * on the worker thread; later calls are a cheap null check.
     */
    fun attachContext(context: Context?, source: String) {
        if (appContext != null || context == null) return
        synchronized(this) {
            if (appContext != null) return
            appContext = context.applicationContext ?: context
        }
        log("context attached via $source")
        worker().post {
            try {
                val ctx = appContext ?: return@post
                reloadConfig(ctx, "initial")
                ctx.contentResolver.registerContentObserver(
                    Settings.Global.getUriFor(BackHookContract.KEY_CONFIG),
                    false,
                    object : ContentObserver(worker()) {
                        override fun onChange(selfChange: Boolean) {
                            reloadConfig(ctx, "changed")
                        }
                    }
                )
                // Only changes are observed: a command written before this process started is ignored.
                ctx.contentResolver.registerContentObserver(
                    Settings.Global.getUriFor(BackHookContract.KEY_COMMAND),
                    false,
                    object : ContentObserver(worker()) {
                        override fun onChange(selfChange: Boolean) {
                            handleCommand(ctx)
                        }
                    }
                )
                writeHeartbeat(ctx)
                flushNow()
            } catch (t: Throwable) {
                logError("attachContext", t)
            }
        }
    }

    /** Fallback for when no hook has handed us a context yet: ask ActivityThread once the app is created. */
    fun lookupContextLater() {
        try {
            Handler(Looper.getMainLooper()).post {
                try {
                    val app = Class.forName("android.app.ActivityThread")
                        .getMethod("currentApplication")
                        .invoke(null) as? Context
                    attachContext(app, "ActivityThread")
                } catch (t: Throwable) {
                    log("ActivityThread lookup failed: ${t.javaClass.simpleName}")
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun reloadConfig(ctx: Context, why: String) {
        try {
            val raw = Settings.Global.getString(ctx.contentResolver, BackHookContract.KEY_CONFIG)
            val parsed = BackHookConfig.parse(raw)
            config = parsed
            log("config $why: ${raw ?: "<unset>"} -> enabled=${parsed.enabled}")
        } catch (t: Throwable) {
            config = BackHookConfig()
            logError("reloadConfig", t)
        }
    }

    private fun handleCommand(ctx: Context) {
        try {
            val raw = Settings.Global.getString(ctx.contentResolver, BackHookContract.KEY_COMMAND) ?: return
            val name = raw.substringBefore(':')
            val sentAt = raw.substringAfter(':', "").toLongOrNull() ?: return
            val age = System.currentTimeMillis() - sentAt
            if (name != BackHookContract.COMMAND_RESTART || age < -5_000L || age > COMMAND_MAX_AGE_MS) {
                log("ignored command '$raw' (age ${age}ms)")
                return
            }
            if (restarting) return
            restarting = true
            log("restart requested by Nudge: restarting System UI")
            flushNow()
            // SystemUI is a persistent process: ActivityManager starts it again right away,
            // and the framework then loads the currently installed Nudge hook code.
            Process.killProcess(Process.myPid())
        } catch (t: Throwable) {
            restarting = false
            logError("handleCommand", t)
        }
    }

    private fun writeHeartbeat(ctx: Context) {
        try {
            val value = "t=${System.currentTimeMillis()};up=${SystemClock.elapsedRealtime()};" +
                "hook=${BackHookContract.HOOK_VERSION};fw=${frameworkInfo.replace(';', ',').replace('\n', ' ')};hooks=$hookStatus" +
                features.entries.sortedBy { it.key }.joinToString("") { ";f.${it.key}=${it.value.encode()}" }
            Settings.Global.putString(ctx.contentResolver, BackHookContract.KEY_HEARTBEAT, value)
        } catch (t: Throwable) {
            logError("heartbeat", t)
        }
    }
}
