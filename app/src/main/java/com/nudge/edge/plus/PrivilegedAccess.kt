package com.nudge.edge.plus

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.nudge.edge.service.ShizukuManager
import com.nudge.edge.service.ShizukuStatus
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * The one way Nudge+ gets shell / system rights: **Shizuku (running and authorized) → root → none.**
 *
 * - Shell commands: Shizuku's `newProcess`, or root through libsu (`Shell.cmd`).
 * - Long-running commands (`getevent`): a Shizuku process or a `su -c` process.
 * - System-service binders: `ShizukuBinderWrapper`, or a forwarding binder from [PlusRootService] (libsu RootService).
 *
 * Root is only tried after the user asked for something privileged while Shizuku wasn't running (or tapped "Use root");
 * from then on it's remembered, so no root prompt appears out of nowhere. See docs/privileged-access.md.
 */
object PrivilegedAccess {

    enum class Mode(val label: String) {
        SHIZUKU("Shizuku"),
        ROOT("root"),
        NONE("none")
    }

    /** [mode] plus whether the root service is bound (system-service binders need it). */
    data class State(val mode: Mode = Mode.NONE, val rootServiceReady: Boolean = false)

    private const val PREFS = "nudge_plus"
    private const val KEY_ROOT_ALLOWED = "plus_root_allowed"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _mode = MutableStateFlow(Mode.NONE)
    val mode: StateFlow<Mode> = _mode.asStateFlow()

    @Volatile private var rootGranted = false
    @Volatile private var rootService: IPlusRootService? = null
    @Volatile private var rootServiceBinding = false
    private var appContext: Context? = null
    private var initialized = false

    /** True when a privileged command can run right now (Shizuku or root). */
    val isAvailable: Boolean get() = shizukuReady() || rootGranted

    val isRoot: Boolean get() = !shizukuReady() && rootGranted

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        appContext = context.applicationContext
        runCatching { Shell.setDefaultBuilder(Shell.Builder.create().setTimeout(15)) }
        scope.launch { ShizukuManager.status.collect { recompute() } }
        if (prefs(context).getBoolean(KEY_ROOT_ALLOWED, false)) probeRoot(onResult = null)
    }

    // ---- shell ------------------------------------------------------------------------------------------------------

    /** Runs [cmd] with `sh -c` semantics and returns its trimmed stdout, or "" when there's no access. Blocking. */
    fun run(cmd: String): String = when {
        shizukuReady() -> runShizuku(cmd)
        rootGranted -> runCatching { Shell.cmd(cmd).exec().out.joinToString("\n").trim() }.getOrDefault("")
        else -> ""
    }

    /** Starts a long-running command (e.g. `getevent`); the caller reads its output and destroys it. */
    fun newProcess(cmd: String): Process? = when {
        shizukuReady() -> runCatching {
            val newProcess = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            ).apply { isAccessible = true }
            newProcess.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        }.getOrNull()
        rootGranted -> runCatching { ProcessBuilder("su", "-c", cmd).start() }.getOrNull()
        else -> null
    }

    private fun runShizuku(cmd: String): String = runCatching {
        val process = newProcess(cmd) ?: return ""
        val output = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
        process.waitFor()
        output.trim()
    }.getOrDefault("")

    // ---- system services --------------------------------------------------------------------------------------------

    /**
     * A binder for system service [name] that carries Shizuku's or root's identity. [raw] is the service's own binder
     * (from `ServiceManager.getService`). Null while there's no access, or while the root service is still starting.
     */
    fun systemServiceBinder(name: String, raw: IBinder): IBinder? = when {
        shizukuReady() -> ShizukuBinderWrapper(raw)
        rootGranted -> rootService?.let { runCatching { it.systemService(name) }.getOrNull() }
            ?: run { bindRootService(); null }
        else -> null
    }

    // ---- requesting access ------------------------------------------------------------------------------------------

    /**
     * Asks for access: Shizuku's permission when Shizuku is running, otherwise root (root manager prompt / allow list);
     * if root isn't available either, opens Shizuku (or its website) like before.
     */
    fun requestAccess(context: Context, onResult: ((Boolean) -> Unit)? = null) {
        when {
            isAvailable -> onResult?.invoke(true)
            shizukuRunning() -> {
                ShizukuManager.requestPermission(context)
                onResult?.invoke(false)
            }
            else -> probeRoot { granted ->
                if (!granted) ShizukuManager.requestPermission(context)
                onResult?.invoke(granted)
            }
        }
    }

    /**
     * Runs [action] once Shizuku or root is available: right away if it is, after Shizuku's permission prompt if Shizuku
     * is running, otherwise after the root prompt (or opens Shizuku when there's no root either).
     */
    fun runWithAccess(context: Context, action: () -> Unit) = ShizukuManager.runWithShizuku(context, action)

    /** Asks for root only (the "Use root" button). */
    fun requestRoot(onResult: (Boolean) -> Unit) = probeRoot(onResult)

    /**
     * Hook for `ShizukuManager.runWithShizuku`: handles the cases Shizuku can't (Shizuku not running or not installed)
     * by using root. Returns false when Shizuku should handle it (ready, or running and only missing its permission).
     */
    fun runWithoutShizuku(context: Context, action: () -> Unit): Boolean {
        if (shizukuReady() || shizukuRunning()) return false
        if (rootGranted) {
            action()
            return true
        }
        probeRoot { granted -> if (granted) action() else ShizukuManager.requestPermission(context) }
        return true
    }

    // ---- internals --------------------------------------------------------------------------------------------------

    private fun shizukuRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    private fun shizukuReady(): Boolean = runCatching {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** Gets (or retries) a root shell; [onResult] runs on the main thread. */
    private fun probeRoot(onResult: ((Boolean) -> Unit)?) {
        runCatching {
            Shell.getCachedShell()?.takeIf { !it.isRoot }?.close()
            Shell.getShell { shell ->
                rootGranted = shell.isRoot
                appContext?.let { prefs(it).edit().putBoolean(KEY_ROOT_ALLOWED, rootGranted).apply() }
                recompute()
                onResult?.invoke(rootGranted)
            }
        }.onFailure {
            rootGranted = false
            recompute()
            onResult?.invoke(false)
        }
    }

    private fun recompute() {
        val next = when {
            shizukuReady() -> Mode.SHIZUKU
            rootGranted -> Mode.ROOT
            else -> Mode.NONE
        }
        val previous = _mode.value
        if (next == previous) return
        _mode.value = next
        _state.value = _state.value.copy(mode = next)
        when (next) {
            Mode.ROOT -> {
                bindRootService()
                // ShizukuManager only (re)starts key monitoring for Shizuku; with root it's started here.
                ShizukuManager.stopInputEventMonitoring()
                ShizukuManager.startInputEventMonitoring()
            }
            Mode.NONE -> ShizukuManager.stopInputEventMonitoring()
            Mode.SHIZUKU -> ShizukuManager.startInputEventMonitoring()
        }
    }

    private val rootConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            rootService = IPlusRootService.Stub.asInterface(service)
            rootServiceBinding = false
            _state.value = _state.value.copy(rootServiceReady = true)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            rootService = null
            rootServiceBinding = false
            _state.value = _state.value.copy(rootServiceReady = false)
        }
    }

    private fun bindRootService() {
        val context = appContext ?: return
        if (rootService != null || rootServiceBinding || !rootGranted) return
        rootServiceBinding = true
        mainHandler.post {
            runCatching {
                RootService.bind(Intent(context, PlusRootService::class.java), rootConnection)
            }.onFailure { rootServiceBinding = false }
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
