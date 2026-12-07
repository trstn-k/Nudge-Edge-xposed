package com.nudge.edge.xposed

import android.graphics.Canvas
import android.os.Build
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface

/**
 * libxposed (API 101+) entry point, listed in META-INF/xposed/java_init.list. Scope: com.android.systemui.
 *
 * Replaces the drawing of SystemUI's back arrow (BackPanel.onDraw) with a Nudge edge-pop bulge.
 * Gesture handling, haptics and the actual back dispatch stay 100 % stock: onMotionEvent always proceeds.
 *
 * Safety rules: every hook body is wrapped in try/catch and falls back to chain.proceed();
 * hooks are installed with ExceptionMode.PROTECTIVE as a second net.
 *
 * Hook approach (BackPanel.onDraw + BackPanelController.onMotionEvent, config via Settings.Global) follows
 * EdgeBackCustomizer by cq61tech (MIT): https://github.com/cq61tech/EdgeBackCustomizer. No code copied.
 */
class BackHookModule : XposedModule() {

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        try {
            if (param.packageName != BackHookContract.SYSTEMUI_PACKAGE || !param.isFirstPackage) return
            BackHookRuntime.frameworkLogger = { msg -> log(Log.INFO, TAG, msg) }
            BackHookRuntime.frameworkInfo = runCatching {
                "$frameworkName $frameworkVersion ($frameworkVersionCode) api=$apiVersion"
            }.getOrDefault("?")
            BackHookRuntime.log(
                "loaded in SystemUI: ${BackHookRuntime.frameworkInfo} sdk=${Build.VERSION.SDK_INT} " +
                    "hookVersion=${BackHookContract.HOOK_VERSION}"
            )
            installHooks(param.classLoader)
            BackHookRuntime.lookupContextLater()
        } catch (t: Throwable) {
            BackHookRuntime.logError("onPackageReady", t)
        }
    }

    private fun installHooks(classLoader: ClassLoader) {
        val installed = ArrayList<String>(3)

        val panelClass = runCatching { Class.forName("$GESTURE_PKG.BackPanel", false, classLoader) }
            .onFailure { BackHookRuntime.logError("find BackPanel", it) }.getOrNull()
        val controllerClass = runCatching { Class.forName("$GESTURE_PKG.BackPanelController", false, classLoader) }
            .onFailure { BackHookRuntime.logError("find BackPanelController", it) }.getOrNull()

        val panelAccess = panelClass?.let { cls ->
            runCatching { BackPanelAccess.bind(cls) }
                .onSuccess { BackHookRuntime.log("BackPanel fields OK") }
                .onFailure { BackHookRuntime.logError("bind BackPanel fields", it) }
                .getOrNull()
        }
        val controllerAccess = controllerClass?.let { cls ->
            runCatching { BackControllerAccess.bind(cls) }
                .onSuccess { BackHookRuntime.log("BackPanelController fields OK") }
                .onFailure { BackHookRuntime.logError("bind BackPanelController fields", it) }
                .getOrNull()
        }

        // 1) BackPanel.onDraw: draw the bulge instead of the stock arrow (only when enabled + fields resolved).
        if (panelClass != null && panelAccess != null) {
            try {
                val onDraw = panelClass.getDeclaredMethod("onDraw", Canvas::class.java)
                hook(onDraw)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        var handled = false
                        try {
                            val view = chain.thisObject as? View
                            val canvas = chain.getArg(0) as? Canvas
                            if (view != null && canvas != null) {
                                BackHookRuntime.attachContext(view.context, "BackPanel.onDraw")
                                handled = BackBulgeRenderer.draw(panelAccess, view, canvas)
                            }
                        } catch (t: Throwable) {
                            handled = false
                            reportDrawError(t)
                        }
                        if (handled) null else chain.proceed()
                    }
                installed += "onDraw"
                BackHookRuntime.log("hooked BackPanel.onDraw")
            } catch (t: Throwable) {
                BackHookRuntime.logError("hook BackPanel.onDraw", t)
            }
        }

        // 2) BackPanelController.onMotionEvent: observe only (cutout mode + per-gesture diagnostics), always proceed.
        if (controllerClass != null && controllerAccess != null) {
            try {
                val onMotionEvent = controllerClass.getDeclaredMethod("onMotionEvent", MotionEvent::class.java)
                hook(onMotionEvent)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val controller = chain.thisObject
                        val event = chain.getArg(0) as? MotionEvent
                        try {
                            if (controller != null && event != null) beforeMotion(controllerAccess, controller, event)
                        } catch (t: Throwable) {
                            BackHookRuntime.logError("onMotionEvent(before)", t)
                        }
                        val result = chain.proceed()
                        try {
                            if (controller != null && event != null) afterMotion(controllerAccess, controller, event)
                        } catch (t: Throwable) {
                            BackHookRuntime.logError("onMotionEvent(after)", t)
                        }
                        result
                    }
                installed += "onMotionEvent"
                BackHookRuntime.log("hooked BackPanelController.onMotionEvent")
            } catch (t: Throwable) {
                BackHookRuntime.logError("hook BackPanelController.onMotionEvent", t)
            }

            // 3) BackPanelController.onViewAttached: earliest reliable SystemUI context.
            try {
                val onViewAttached = controllerClass.getDeclaredMethod("onViewAttached")
                hook(onViewAttached)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val result = chain.proceed()
                        try {
                            val controller = chain.thisObject
                            if (controller != null) {
                                BackHookRuntime.attachContext(
                                    controllerAccess.panel(controller)?.context,
                                    "BackPanelController.onViewAttached"
                                )
                            }
                        } catch (t: Throwable) {
                            BackHookRuntime.logError("onViewAttached", t)
                        }
                        result
                    }
                installed += "onViewAttached"
            } catch (t: Throwable) {
                BackHookRuntime.logError("hook BackPanelController.onViewAttached", t)
            }
        }

        BackHookRuntime.hookStatus = if (installed.isEmpty()) "none" else installed.joinToString("+")
        BackHookRuntime.log("hooks installed: ${BackHookRuntime.hookStatus}")
    }

    private fun beforeMotion(access: BackControllerAccess, controller: Any, event: MotionEvent) {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) return
        BackBulgeRenderer.resetGestureStats()
        val panel = access.panel(controller)
        BackHookRuntime.attachContext(panel?.context, "BackPanelController.onMotionEvent")
        // The panel window touches the screen edge, but with the DEFAULT cutout mode a camera cutout on the
        // gesture edge (landscape) would push it inwards and the bulge would float. Stock calls
        // updateViewLayout() right after the edge slop, which applies this.
        val lp = access.layoutParams(controller) ?: return
        val wanted = if (BackHookRuntime.config.enabled) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        }
        if (lp.layoutInDisplayCutoutMode != wanted &&
            (wanted == WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS || cutoutModeChanged)
        ) {
            lp.layoutInDisplayCutoutMode = wanted
            cutoutModeChanged = wanted == WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
    }

    private fun afterMotion(access: BackControllerAccess, controller: Any, event: MotionEvent) {
        val action = event.actionMasked
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) return
        if (BackBulgeRenderer.gestureFrames == 0 || gestureLogsLeft <= 0) return
        gestureLogsLeft--
        val panel = access.panel(controller)
        val lp = access.layoutParams(controller)
        BackHookRuntime.log(
            "gesture ${if (action == MotionEvent.ACTION_UP) "UP" else "CANCEL"} -> ${access.stateName(controller)}: " +
                "frames=${BackBulgeRenderer.gestureFrames} maxProgress=${BackPanelAccess.fmt(BackBulgeRenderer.gestureMaxProgress)} " +
                "window=${panel?.width}x${panel?.height} at ${BackBulgeRenderer.gestureWindowX},${BackBulgeRenderer.gestureWindowY} " +
                "gravity=${lp?.gravity} cutoutMode=${lp?.layoutInDisplayCutoutMode} " +
                "rot=${panel?.display?.rotation} enabled=${BackHookRuntime.config.enabled} " +
                "theme=${BackHookRuntime.config.theme} systemLight=${BackBulgeRenderer.gestureSystemLight}"
        )
    }

    private fun reportDrawError(t: Throwable) {
        if (drawErrorsLogged < 3) {
            drawErrorsLogged++
            BackHookRuntime.logError("BackPanel.onDraw (fell back to stock arrow)", t)
        }
    }

    private companion object {
        const val TAG = "NudgeBackHook"
        const val GESTURE_PKG = "com.android.systemui.navigationbar.gestural"

        @Volatile
        var cutoutModeChanged = false

        @Volatile
        var gestureLogsLeft = 20

        @Volatile
        var drawErrorsLogged = 0
    }
}
