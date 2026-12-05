package com.murari.careerpolitics.ui.shell

import androidx.activity.ComponentActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.murari.careerpolitics.R
import com.murari.careerpolitics.databinding.ActivityMainBinding
import com.murari.careerpolitics.events.PushReceivedEvent
import com.murari.careerpolitics.util.AppEventBus
import com.murari.careerpolitics.util.NotificationCount
import com.murari.careerpolitics.util.UserSession
import kotlinx.coroutines.launch

/** The unread count on the top bar's bell (signed in only): from the server, from pages as they load, and after pushes. */
class NotificationBadge(
    private val activity: ComponentActivity,
    private val binding: () -> ActivityMainBinding?
) {

    fun show(count: Int) {
        val b = binding() ?: return
        val shown = if (UserSession.userId(activity) == null) 0 else count
        b.notificationBadge.isVisible = shown > 0
        b.notificationBadge.text = if (shown > 99) "99+" else shown.toString()
        b.topBarNotifications.contentDescription =
            if (shown > 0) activity.resources.getQuantityString(R.plurals.notifications_unread, shown, shown)
            else activity.getString(R.string.nav_notifications)
    }

    /** The count from the server (signed in only); pages also send theirs as they load. */
    fun refresh() {
        if (UserSession.userId(activity) == null) return
        activity.lifecycleScope.launch {
            NotificationCount.fetch()?.let(::show)
        }
    }

    /** A push arrived while the app is on screen: its count is probably one higher now. */
    fun watchPushes() {
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                AppEventBus.on<PushReceivedEvent>().collect { refresh() }
            }
        }
    }
}
