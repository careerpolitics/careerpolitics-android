package com.murari.careerpolitics.ui.shell

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import com.murari.careerpolitics.R
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.databinding.ActivityMainBinding
import com.murari.careerpolitics.ui.theme.CareerPoliticsTheme
import com.murari.careerpolitics.util.NavigationLinks
import com.murari.careerpolitics.util.RemoteImages
import com.murari.careerpolitics.util.SiteBrandColors
import com.murari.careerpolitics.util.UserSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * The menu drawer (from the avatar, or swiped open from the left edge) and the signed-in user's avatar in the top
 * bar and the drawer's header. The site's sidebar links ([links]) fill its Explore and Other sections, except the
 * ones that are tabs ([tabPaths]).
 */
class ShellDrawer(
    private val activity: ComponentActivity,
    private val binding: () -> ActivityMainBinding?,
    private val links: () -> List<NavigationLinks.Link>,
    private val tabPaths: () -> Set<String>,
    private val onOpenPath: (path: String) -> Unit,
    private val onOpenUrl: (url: String) -> Unit,
    private val onOpenAppSettings: () -> Unit
) {

    private var model by mutableStateOf(DrawerModel())
    private var avatarUrlShown: String? = null
    private var avatarBitmap: Bitmap? = null

    /** Back closes the open drawer first. */
    val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = close()
    }

    fun attach() {
        val b = binding() ?: return
        b.drawer.setContent {
            CareerPoliticsTheme {
                AppDrawer(
                    model = model,
                    onOpenPath = { path ->
                        close()
                        onOpenPath(path)
                    },
                    onOpenUrl = { url ->
                        close()
                        onOpenUrl(url)
                    },
                    onOpenAppSettings = {
                        close()
                        onOpenAppSettings()
                    }
                )
            }
        }
        b.drawerLayout.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerOpened(drawerView: View) {
                backCallback.isEnabled = true
            }

            override fun onDrawerClosed(drawerView: View) {
                backCallback.isEnabled = false
            }

            // Swiped open from the edge: show current details
            override fun onDrawerStateChanged(newState: Int) {
                if (newState == DrawerLayout.STATE_DRAGGING) refresh()
            }
        })
    }

    fun open() {
        refresh()
        binding()?.drawerLayout?.openDrawer(GravityCompat.START)
    }

    fun close() {
        binding()?.drawerLayout?.closeDrawer(GravityCompat.START)
    }

    fun refresh() {
        val tabPaths = tabPaths()
        val links = links()
        model = DrawerModel(
            profile = UserSession.profile(activity),
            avatar = avatarBitmap,
            explore = links.filter {
                it.section == NavigationLinks.Section.MAIN && ShellRoutes.pathOf(it.url) !in tabPaths
            },
            other = links.filter { it.section == NavigationLinks.Section.OTHER },
            authPrompt = NavigationLinks.cachedAuthPrompt(activity),
            // The drawer follows the app's theme
            brandColors = SiteBrandColors.cached(activity, dark = isNightMode())
        )
    }

    /** Avatar in the top bar and the drawer's profile header. */
    fun refreshUser() {
        val profile = UserSession.profile(activity)
        val avatarUrl = profile?.avatarUrl?.let { if (it.startsWith("/")) AppConfig.url(it) else it }
        if (avatarUrl != avatarUrlShown) {
            avatarUrlShown = avatarUrl
            avatarBitmap = null
            showAvatar(null)
            if (avatarUrl != null) {
                activity.lifecycleScope.launch {
                    val sizePx = (AVATAR_SIZE_DP * activity.resources.displayMetrics.density).roundToInt()
                    val bitmap = withContext(Dispatchers.IO) {
                        RemoteImages.loadCached(File(activity.cacheDir, AVATAR_CACHE_DIR), avatarUrl, sizePx)
                            ?.let(RemoteImages::circleCrop)
                    }
                    if (bitmap != null && avatarUrlShown == avatarUrl) {
                        avatarBitmap = bitmap
                        showAvatar(bitmap)
                        refresh()
                    }
                }
            }
        }
        refresh()
    }

    private fun showAvatar(bitmap: Bitmap?) {
        val avatar = binding()?.topBarAvatar ?: return
        if (bitmap != null) {
            avatar.imageTintList = null
            avatar.setImageBitmap(bitmap)
        } else {
            avatar.setImageResource(R.drawable.ic_nav_account)
            avatar.imageTintList = ColorStateList.valueOf(activity.getColor(R.color.on_surface_variant))
        }
    }

    private fun isNightMode(): Boolean =
        activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private companion object {
        const val AVATAR_SIZE_DP = 56
        const val AVATAR_CACHE_DIR = "avatars"
    }
}
