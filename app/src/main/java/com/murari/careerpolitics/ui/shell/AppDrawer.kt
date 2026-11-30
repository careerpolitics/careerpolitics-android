package com.murari.careerpolitics.ui.shell

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import com.murari.careerpolitics.util.UserSession

/** What the menu drawer shows. */
data class DrawerModel(
    val profile: UserSession.Profile? = null,
    val avatar: Bitmap? = null,
    /** The site's sidebar links that aren't already bottom tabs. */
    val explore: List<NavigationLinks.Link> = emptyList(),
    /** The site's "Other" links (policies, contact). */
    val other: List<NavigationLinks.Link> = emptyList()
)

private val LinkBlue = Color(0xFF3B49DF)

/**
 * Menu drawer, opened from the avatar: the site header's avatar menu plus its sidebar
 * (which the app frame replaces). Site pages are opened via [onOpenPath] / [onOpenLink].
 */
@Composable
fun AppDrawer(
    model: DrawerModel,
    onOpenPath: (path: String) -> Unit,
    onOpenLink: (NavigationLinks.Link) -> Unit,
    onOpenSavedArticles: () -> Unit,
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
            SignedInHeader(profile, model.avatar) { onOpenPath(profile.username) }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            DrawerItem(stringResource(R.string.account_dashboard)) { onOpenPath("dashboard") }
            DrawerItem(stringResource(R.string.drawer_settings)) { onOpenPath("settings") }
            // Reading List articles saved for offline reading (also reachable offline from the tab)
            DrawerItem(stringResource(R.string.drawer_saved_articles), onClick = onOpenSavedArticles)
        } else {
            SignedOutHeader(onLogIn = { onOpenPath("enter") }, onCreateAccount = { onOpenPath("enter?state=new-user") })
        }

        if (model.explore.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            SectionTitle(stringResource(R.string.drawer_explore))
            model.explore.forEach { link -> DrawerItem(link.name) { onOpenLink(link) } }
        }

        if (profile != null && (profile.isAdmin || profile.isTrusted)) {
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            if (profile.isAdmin) {
                DrawerItem(stringResource(R.string.drawer_admin)) { onOpenPath("admin") }
                DrawerItem(stringResource(R.string.drawer_agent_sessions)) { onOpenPath("agent_sessions") }
            }
            // The site shows Moderator Center to trusted users (trusted-visible-block)
            DrawerItem(stringResource(R.string.drawer_moderator_center)) { onOpenPath("mod") }
        }

        if (model.other.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            SectionTitle(stringResource(R.string.drawer_other))
            model.other.forEach { link -> SmallItem(link.name) { onOpenLink(link) } }
        }

        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        DrawerItem(stringResource(R.string.account_app_settings), onClick = onOpenAppSettings)
        if (profile != null) {
            DrawerItem(stringResource(R.string.account_sign_out)) { onOpenPath("signout_confirm") }
        }
    }
}

@Composable
private fun SignedInHeader(profile: UserSession.Profile, avatar: Bitmap?, onOpenProfile: () -> Unit) {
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

@Composable
private fun SignedOutHeader(onLogIn: () -> Unit, onCreateAccount: () -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(
            stringResource(R.string.account_signed_out_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Text(
            stringResource(R.string.drawer_signed_out_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
        )
        Button(onClick = onLogIn, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.account_sign_in))
        }
        OutlinedButton(
            onClick = onCreateAccount,
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.onSurface),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
        ) {
            Text(stringResource(R.string.account_create))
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
            modifier = Modifier.size(size.dp).clip(CircleShape)
        )
    } else {
        Box(
            Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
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
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp)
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