
package com.murari.careerpolitics.ui.shell

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.murari.careerpolitics.R
import com.murari.careerpolitics.util.NavigationLinks
import com.murari.careerpolitics.util.SiteBrandColors
import com.murari.careerpolitics.util.UserSession

/** What the menu drawer shows. */
data class DrawerModel(
    val profile: UserSession.Profile? = null,
    val avatar: Bitmap? = null,
    /** The site's sidebar links that aren't already bottom tabs. */
    val explore: List<NavigationLinks.Link> = emptyList(),
    /** The site's "Other" links (policies, contact). */
    val other: List<NavigationLinks.Link> = emptyList(),
    /** Signed out: the site's sign-up prompt (`null` until it has been loaded once). */
    val authPrompt: NavigationLinks.AuthPrompt? = null,
    /** The site's branded button colours for Create account (`null` until read from a page). */
    val brandColors: SiteBrandColors.Colors? = null
)

private val LinkBlue = Color(0xFF3B49DF)

/**
 * Menu drawer, opened from the avatar: the site header's avatar menu plus its sidebar
 * (which the app frame replaces). Site pages are opened via [onOpenPath] / [onOpenUrl].
 */
@Composable
fun AppDrawer(
    model: DrawerModel,
    onOpenPath: (path: String) -> Unit,
    onOpenUrl: (url: String) -> Unit,
    onOpenAppSettings: () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .systemBarsPadding()
            .padding(vertical = 8.dp)
    ) {
        val profile = model.profile

        if (profile != null) {
            SignedInHeader(profile, model.avatar) {
                onOpenPath(profile.username)
            }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            DrawerItem(stringResource(R.string.account_dashboard)) {
                onOpenPath("dashboard")
            }
            DrawerItem(stringResource(R.string.drawer_settings)) {
                onOpenPath("settings")
            }
        } else {
            val prompt = model.authPrompt
            SignedOutHeader(
                prompt = prompt,
                brandColors = model.brandColors,
                onLogIn = {
                    prompt?.let { onOpenUrl(it.logInUrl) } ?: onOpenPath("enter")
                },
                onCreateAccount = {
                    prompt?.let { onOpenUrl(it.createAccountUrl) }
                        ?: onOpenPath("enter?state=new-user")
                }
            )
        }

        if (model.explore.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            SectionTitle(stringResource(R.string.drawer_explore))
            model.explore.forEach { link ->
                DrawerItem(link.name) {
                    onOpenUrl(link.url)
                }
            }
        }

        if (profile != null && (profile.isAdmin || profile.isTrusted)) {
            HorizontalDivider(Modifier.padding(vertical = 6.dp))

            if (profile.isAdmin) {
                DrawerItem(stringResource(R.string.drawer_admin)) {
                    onOpenPath("admin")
                }
                DrawerItem(stringResource(R.string.drawer_agent_sessions)) {
                    onOpenPath("agent_sessions")
                }
            }

            // The site shows Moderator Center to trusted users (trusted-visible-block)
            DrawerItem(stringResource(R.string.drawer_moderator_center)) {
                onOpenPath("mod")
            }
        }

        if (model.other.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            SectionTitle(stringResource(R.string.drawer_other))
            model.other.forEach { link ->
                SmallItem(link.name) {
                    onOpenUrl(link.url)
                }
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 6.dp))

        DrawerItem(
            stringResource(R.string.account_app_settings),
            onClick = onOpenAppSettings
        )

        if (profile != null) {
            DrawerItem(stringResource(R.string.account_sign_out)) {
                onOpenPath("signout_confirm")
            }
        }
    }
}

@Composable
private fun SignedInHeader(
    profile: UserSession.Profile,
    avatar: Bitmap?,
    onOpenProfile: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenProfile)
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Avatar(avatar, size = 56)

        Text(
            profile.name ?: profile.username,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp)
        )

        Text(
            "@${profile.username}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text(
            stringResource(R.string.drawer_view_profile),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = LinkBlue,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}

/**
 * The site's own sign-up prompt, as in its menu: community title and tagline (set in the site's
 * admin), a Create account button in the site's brand colour and a Log in link.
 */
@Composable
private fun SignedOutHeader(
    prompt: NavigationLinks.AuthPrompt?,
    brandColors: SiteBrandColors.Colors?,
    onLogIn: () -> Unit,
    onCreateAccount: () -> Unit
) {
    Column(
        Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Text(
            prompt?.title ?: stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        prompt?.tagline?.let { tagline ->
            Text(
                tagline,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        Button(
            onClick = onCreateAccount,
            colors = ButtonDefaults.buttonColors(
                containerColor = brandColors?.let {
                    Color(it.background)
                } ?: MaterialTheme.colorScheme.onSurface,
                contentColor = brandColors?.let {
                    Color(it.content)
                } ?: MaterialTheme.colorScheme.surface
            ),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
        ) {
            Text(
                prompt?.createAccountLabel ?: stringResource(R.string.account_create),
                fontWeight = FontWeight.SemiBold
            )
        }

        TextButton(
            onClick = onLogIn,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
        ) {
            Text(
                prompt?.logInLabel ?: stringResource(R.string.account_sign_in),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/** Round profile picture, or a person icon while it loads / if there's none. */
@Composable
fun Avatar(bitmap: Bitmap?, size: Int) {
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier
                .size(size.dp)
                .clip(CircleShape)
        )
    } else {
        Box(
            Modifier
                .size(size.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(R.drawable.ic_nav_account),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size((size * 0.6f).dp)
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(
            start = 20.dp,
            end = 20.dp,
            top = 10.dp,
            bottom = 4.dp
        )
    )
}

@Composable
private fun DrawerItem(title: String, onClick: () -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.bodyLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp)
    )
}

@Composable
private fun SmallItem(title: String, onClick: () -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp)
    )
}
