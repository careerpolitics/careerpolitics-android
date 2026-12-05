package com.murari.careerpolitics.ui.shell

import android.app.Activity
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * An embedded video's fullscreen (WebChromeClient.onShowCustomView): the page's video view over everything, system
 * bars hidden (a swipe shows them for a moment), back leaves fullscreen. Add [backCallback] to the activity's
 * back dispatcher after the page's own callbacks, so back leaves fullscreen first.
 */
class FullscreenVideo(private val activity: Activity) {

    private var view: View? = null
    private var callback: WebChromeClient.CustomViewCallback? = null

    val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = exit()
    }

    fun show(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (this.view != null) {
            callback.onCustomViewHidden()
            return
        }
        this.view = view
        this.callback = callback

        view.setBackgroundColor(Color.BLACK)
        view.keepScreenOn = true
        (activity.window.decorView as ViewGroup).addView(
            view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        backCallback.isEnabled = true
    }

    /** The page left fullscreen (or the renderer is gone): remove the view. */
    fun hide() {
        val shown = view ?: return
        view = null
        callback = null
        (activity.window.decorView as ViewGroup).removeView(shown)
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).show(WindowInsetsCompat.Type.systemBars())
        backCallback.isEnabled = false
    }

    /** Back pressed in fullscreen: tell the page, then remove the view. */
    private fun exit() {
        callback?.onCustomViewHidden()
        hide()
    }
}
