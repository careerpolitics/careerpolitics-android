package com.murari.careerpolitics.webclients

import android.net.Uri
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView

class CustomWebChromeClient(
    private val listener: CustomListener
) : WebChromeClient() {

    override fun onShowFileChooser(
        webView: WebView?,
        filePathCallback: ValueCallback<Array<Uri>>?,
        fileChooserParams: FileChooserParams?
    ): Boolean {
        // Delegate file chooser handling to the listener
        filePathCallback?.let {
            listener.showFileChooser(it, fileChooserParams)
            return true
        }
        return false
    }

    override fun onProgressChanged(view: WebView, newProgress: Int) {
        super.onProgressChanged(view, newProgress)
        listener.onPageProgress(newProgress)
    }

    // Fullscreen button of embedded players (YouTube, Vimeo, <video>) in articles
    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
        listener.onShowFullscreen(view, callback)
    }

    override fun onHideCustomView() {
        listener.onHideFullscreen()
    }

    interface CustomListener {
        /** `<input type=file>`: must eventually call [filePathCallback] (with `null` on cancel). */
        fun showFileChooser(filePathCallback: ValueCallback<Array<Uri>>, params: FileChooserParams?)

        /** Page load progress, 0–100. */
        fun onPageProgress(progress: Int)

        /** Show [view] fullscreen; call [callback] if the user leaves fullscreen natively. */
        fun onShowFullscreen(view: View, callback: CustomViewCallback)

        /** The page left fullscreen: remove the view passed to [onShowFullscreen]. */
        fun onHideFullscreen()
    }
}