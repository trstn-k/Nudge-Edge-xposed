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
                    "hookVersion=${BackHookContract.HOOK_VERSION} loader=${loaderName(param.classLoader)}"
            )
            // Vector can report System UI's package more than once per process (seen with Vector 2.2), the later
            // time with a class loader that can't see System UI's classes. A feature that is already hooked is
            // never looked up again, so a later call can't overwrite its "active" status with "not supported".
            if (backInstalled) {
                BackHookRuntime.log("back gesture: already active, this load is skipped")
            } else {
                installHooks(param.classLoader)
            }
            BrightnessSwipe.install(this, param.classLoader)
            BackHookRuntime.lookupContextLater()
        } catch (t: Throwable) {
            BackHookRuntime.logError("onPackageReady", t)
        }
    }

    private fun loaderName(loader: ClassLoader?): String =
        runCatching { loader?.javaClass?.simpleName + "@" + Integer.toHexString(System.identityHashCode(loader)) }
            .getOrDefault("?")

    private fun installHooks(classLoader: ClassLoader) {
        val installed = ArrayList<String>(3)
        val missing = HookReflect.Missing()

        // AOSP back arrow since Android 13 (default since 14). No OEM-only names: ROMs that replace it are reported
        // as "not supported" and keep their stock arrow.
        val controllerClass = HookReflect.findClass(classLoader, "$GESTURE_PKG.BackPanelController")
        val panelClass = HookReflect.findClass(classLoader, "$GESTURE_PKG.BackPanel")
            ?: controllerClass?.let { HookReflect.fieldOfType(it, View::class.java)?.type }
                ?.takeIf { it.simpleName.contains("BackPanel") }
        missing.need("class BackPanel", panelClass)
        missing.want("class BackPanelController", controllerClass)

        val panelBound = panelClass?.let { BackPanelAccess.bind(it) }
        panelBound?.missing?.let { missing.required += it.required; missing.optional += it.optional }
        val panelAccess = panelBound?.access
        val controllerMissing = HookReflect.Missing()
        val controllerAccess = controllerClass?.let { BackControllerAccess.bind(it, panelClass, controllerMissing) }
        // The controller only adds the landscape cutout fix and diagnostics: anything missing there is optional.
        missing.optional += controllerMissing.required + controllerMissing.optional

        // 1) BackPanel.onDraw: draw the bulge instead of the stock arrow (only when enabled + fields resolved).
        val onDraw = missing.need(
            "BackPanel.onDraw(Canvas)",
            HookReflect.declaredMethod(panelClass, arrayOf("onDraw"), Canvas::class.java)
        )
        if (panelAccess != null && onDraw != null) {
            try {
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
            } catch (t: Throwable) {
                missing.required += "hook BackPanel.onDraw"
                BackHookRuntime.logError("hook BackPanel.onDraw", t)
            }
        }

        // 2) BackPanelController.onMotionEvent: observe only (cutout mode + per-gesture diagnostics), always proceed.
        val onMotionEvent = controllerAccess?.let {
            missing.want(
                "BackPanelController.onMotionEvent",
                HookReflect.declaredMethod(controllerClass, arrayOf("onMotionEvent"), MotionEvent::class.java)
            )
        }
        if (controllerAccess != null && onMotionEvent != null && "onDraw" in installed) {
            try {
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
            } catch (t: Throwable) {
                missing.optional += "hook BackPanelController.onMotionEvent"
                BackHookRuntime.logError("hook BackPanelController.onMotionEvent", t)
            }
        }

        // 3) BackPanelController.onViewAttached: earliest reliable SystemUI context (ActivityThread is the fallback).
        val onViewAttached = controllerAccess?.let {
            HookReflect.declaredMethod(controllerClass, arrayOf("onViewAttached"))
        }
        if (controllerAccess != null && onViewAttached != null && "onDraw" in installed) {
            try {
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

        val status = when {
            "onDraw" !in installed -> HookFeatureStatus(
                HookFeatureStatus.State.UNSUPPORTED,
                if (panelClass == null && legacyArrowClass(classLoader) != null) {
                    "this ROM uses the older back arrow (NavigationBarEdgePanel, Android 12)"
                } else {
                    "missing " + missing.required.joinToString(", ")
                }
            )
            missing.optional.isNotEmpty() -> HookFeatureStatus(
                HookFeatureStatus.State.PARTIAL,
                "defaults for " + missing.optional.joinToString(", ")
            )
            else -> HookFeatureStatus(HookFeatureStatus.State.ACTIVE)
        }
        if ("onDraw" in installed) backInstalled = true
        // A failed lookup only reports "not supported" if nothing was hooked by an earlier load (see onPackageReady).
        if (backInstalled && "onDraw" !in installed) return
        BackHookRuntime.hookStatus = if (installed.isEmpty()) "none" else installed.joinToString("+")
        BackHookRuntime.setFeature(HookFeatures.BACK, status)
        BackHookRuntime.log(
            "back gesture: " + when (status.state) {
                HookFeatureStatus.State.ACTIVE -> "active (hooks ${BackHookRuntime.hookStatus})"
                HookFeatureStatus.State.PARTIAL -> "active (hooks ${BackHookRuntime.hookStatus}), ${status.detail}"
                HookFeatureStatus.State.UNSUPPORTED -> "NOT SUPPORTED on this ROM, stock arrow stays: ${status.detail}"
            }
        )
        if (status.state != HookFeatureStatus.State.UNSUPPORTED) watchLegacyArrow(classLoader)
    }

    private fun legacyArrowClass(classLoader: ClassLoader): Class<*>? = HookReflect.findClass(
        classLoader,
        "$GESTURE_PKG.NavigationBarEdgePanel",
        "com.android.systemui.statusbar.phone.NavigationBarEdgePanel"
    )

    /**
     * Android 13 still ships the older NavigationBarEdgePanel next to BackPanel and picks one by feature flag. If the
     * older one ever draws, the bulge can't show: report that once instead of looking "active" but doing nothing.
     */
    private fun watchLegacyArrow(classLoader: ClassLoader) {
        val legacy = legacyArrowClass(classLoader) ?: return
        val onDraw = HookReflect.declaredMethod(legacy, arrayOf("onDraw"), Canvas::class.java) ?: return
        try {
            hook(onDraw)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (!legacyArrowSeen) {
                        legacyArrowSeen = true
                        try {
                            BackHookRuntime.setFeature(
                                HookFeatures.BACK,
                                HookFeatureStatus(
                                    HookFeatureStatus.State.UNSUPPORTED,
                                    "this ROM draws the older back arrow (NavigationBarEdgePanel)"
                                )
                            )
                            BackHookRuntime.log("back gesture: NOT SUPPORTED, System UI uses NavigationBarEdgePanel")
                        } catch (_: Throwable) {
                        }
                    }
                    chain.proceed()
                }
        } catch (t: Throwable) {
            BackHookRuntime.logError("watch NavigationBarEdgePanel", t)
        }
    }

    private fun beforeMotion(access: BackControllerAccess, controller: Any, event: MotionEvent) {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) return
        BackBulgeRenderer.resetGestureStats()
        val panel = access.panel(controller)
        BackHookRuntime.attachContext(panel?.context, "BackPanelController.onMotionEvent")
        // LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS is API 30 (the BackPanel itself is Android 13+ anyway).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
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
                "gravity=${lp?.gravity} cutoutMode=${if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) lp?.layoutInDisplayCutoutMode else "-"} " +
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

        /** Set once BackPanel.onDraw is hooked in this process; later package-ready calls don't touch the back hooks. */
        @Volatile
        private var backInstalled = false

        @Volatile
        var cutoutModeChanged = false

        @Volatile
        var gestureLogsLeft = 20

        @Volatile
        var drawErrorsLogged = 0

        @Volatile
        var legacyArrowSeen = false
    }
}
