package com.kite.zmusic.overlay

import android.app.Application
import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.kite.zmusic.R
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.ui.recognize.RecognizeListenPanel

/** 系统悬浮窗。挂上之后不录音，等面板里点开始。 */
internal object RecognizeOverlayWindow {
    private var composeView: ComposeView? = null
    private var host: RecognizeComposeHost? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var windowManager: WindowManager? = null

    fun show(app: ZMusicApplication) {
        if (composeView != null) return
        if (!Settings.canDrawOverlays(app)) return
        val context = createRecognizeWindowContext(app)
        val wm = context.getSystemService(WindowManager::class.java)
        windowManager = wm
        val owner = RecognizeComposeHost().also { host = it }
        owner.onCreate()
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 48
            y = 180
        }
        layoutParams = lp
        val view = ComposeView(ContextThemeWrapper(context, R.style.Theme_ZMusic)).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                RecognizeListenPanel(
                    center = app.songRecognize,
                    onDrag = { dx, dy -> moveBy(dx, dy) },
                    onClose = { app.songRecognize.closeAmbient() },
                )
            }
        }
        val added = runCatching { wm.addView(view, lp) }.isSuccess
        if (!added) {
            owner.onDestroy()
            host = null
            layoutParams = null
            windowManager = null
            return
        }
        composeView = view
    }

    fun hide() {
        val view = composeView ?: return
        runCatching { windowManager?.removeViewImmediate(view) }
        composeView = null
        layoutParams = null
        windowManager = null
        host?.onDestroy()
        host = null
    }

    private fun moveBy(dx: Float, dy: Float) {
        val lp = layoutParams ?: return
        val view = composeView ?: return
        val wm = windowManager ?: return
        lp.x += dx.toInt()
        lp.y += dy.toInt()
        runCatching { wm.updateViewLayout(view, lp) }
    }
}

private fun createRecognizeWindowContext(app: Application): Context {
    val wm = app.getSystemService(WindowManager::class.java)
    val display = app.getSystemService(DisplayManager::class.java)
        ?.getDisplay(Display.DEFAULT_DISPLAY)
        ?: return app
    val displayContext = app.createDisplayContext(display)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return displayContext
    return runCatching {
        displayContext.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    }.getOrDefault(displayContext)
}

private class RecognizeComposeHost : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    fun onCreate() {
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun onDestroy() {
        if (lifecycleRegistry.currentState == Lifecycle.State.INITIALIZED) return
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.CREATED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        store.clear()
    }
}
