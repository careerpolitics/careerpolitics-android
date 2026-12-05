package com.murari.careerpolitics.ui.shell

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.view.ContextMenu
import android.view.View
import android.webkit.WebView
import android.widget.Toast
import androidx.core.net.toUri
import com.murari.careerpolitics.R
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.Downloads
import com.murari.careerpolitics.util.ExternalLinks

/** The long-press menu on the page's links (open in the browser, share, copy) and images (open, share, save). */
object LinkContextMenu {

    /** Fills [menu] for what was long-pressed in [view] (the WebView); nothing for text, fields, other schemes. */
    fun populate(activity: Activity, menu: ContextMenu, view: View) {
        val result = (view as? WebView)?.hitTestResult ?: return
        val url = result.extra ?: return
        val uri = url.toUri()
        if (!uri.scheme.equals("https", true) && !uri.scheme.equals("http", true)) return

        when (result.type) {
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                menu.setHeaderTitle(url)
                menu.addAction(R.string.context_open_in_browser) { ExternalLinks.openInCustomTab(activity, uri) }
                menu.addAction(R.string.context_share_link) { share(activity, url) }
                menu.addAction(R.string.context_copy_link) { copy(activity, url) }
            }
            WebView.HitTestResult.IMAGE_TYPE,
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                menu.setHeaderTitle(url)
                menu.addAction(R.string.context_open_image) { ExternalLinks.openInCustomTab(activity, uri) }
                menu.addAction(R.string.context_share_image) { share(activity, url) }
                menu.addAction(R.string.context_save_image) { Downloads.enqueue(activity, url, AppConfig.userAgent) }
            }
            else -> Unit
        }
    }

    private fun ContextMenu.addAction(titleRes: Int, action: () -> Unit) {
        add(titleRes).setOnMenuItemClickListener {
            action()
            true
        }
    }

    private fun share(activity: Activity, url: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
        }
        activity.startActivity(Intent.createChooser(intent, null))
    }

    private fun copy(activity: Activity, url: String) {
        val clipboard = activity.getSystemService(Activity.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(url, url))
        // Android 13+ shows its own clipboard confirmation
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(activity, R.string.context_link_copied, Toast.LENGTH_SHORT).show()
        }
    }
}
