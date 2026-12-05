package com.murari.careerpolitics.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.murari.careerpolitics.R
import com.murari.careerpolitics.util.AppPreferences

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    initialTextZoom: Int,
    onTextZoomChange: (Int) -> Unit,
    isSignedIn: Boolean,
    versionLabel: String,
    onOpenNotificationSettings: () -> Unit,
    onClearCache: () -> Unit,
    onOpenSitePage: (path: String) -> Unit,
    initialUsageStatistics: Boolean,
    onUsageStatisticsChange: (Boolean) -> Unit,
    initialNativeLists: Boolean,
    onNativeListsChange: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    var textZoom by rememberSaveable { mutableIntStateOf(initialTextZoom) }
    var usageStatistics by rememberSaveable { mutableStateOf(initialUsageStatistics) }
    var nativeLists by rememberSaveable { mutableStateOf(initialNativeLists) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.search_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
        ) {
            SectionHeader(R.string.settings_reading)
            Text(
                stringResource(R.string.settings_text_size),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            val labels = listOf(
                R.string.settings_text_small,
                R.string.settings_text_default,
                R.string.settings_text_large,
                R.string.settings_text_larger
            )
            SingleChoiceSegmentedButtonRow(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                AppPreferences.TEXT_ZOOM_OPTIONS.forEachIndexed { index, zoom ->
                    SegmentedButton(
                        selected = textZoom == zoom,
                        onClick = {
                            textZoom = zoom
                            onTextZoomChange(zoom)
                        },
                        shape = SegmentedButtonDefaults.itemShape(index, AppPreferences.TEXT_ZOOM_OPTIONS.size)
                    ) { Text(stringResource(labels[index])) }
                }
            }

            SectionHeader(R.string.settings_notifications)
            SettingsItem(
                title = stringResource(R.string.settings_notification_settings),
                summary = stringResource(R.string.settings_notification_settings_summary),
                onClick = onOpenNotificationSettings
            )

            if (isSignedIn) {
                SectionHeader(R.string.settings_account)
                SettingsItem(stringResource(R.string.account_site_settings)) { onOpenSitePage("settings") }
                SettingsItem(stringResource(R.string.account_sign_out)) { onOpenSitePage("signout_confirm") }
                // Required by Google Play: account deletion easy to find (the site's account settings page)
                SettingsItem(
                    title = stringResource(R.string.account_delete),
                    summary = stringResource(R.string.account_delete_summary)
                ) { onOpenSitePage("settings/account") }
            }

            SectionHeader(R.string.settings_privacy_section)
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_usage_statistics)) },
                supportingContent = { Text(stringResource(R.string.settings_usage_statistics_summary)) },
                trailingContent = {
                    Switch(
                        checked = usageStatistics,
                        onCheckedChange = {
                            usageStatistics = it
                            onUsageStatisticsChange(it)
                        }
                    )
                }
            )

            SectionHeader(R.string.settings_lab)
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_native_lists)) },
                supportingContent = { Text(stringResource(R.string.settings_native_lists_summary)) },
                trailingContent = {
                    Switch(
                        checked = nativeLists,
                        onCheckedChange = {
                            nativeLists = it
                            onNativeListsChange(it)
                        }
                    )
                }
            )

            SectionHeader(R.string.settings_storage)
            SettingsItem(
                title = stringResource(R.string.settings_clear_cache),
                summary = stringResource(R.string.settings_clear_cache_summary),
                onClick = onClearCache
            )

            // These links were in the site footer, which the app's native shell hides
            SectionHeader(R.string.settings_about)
            SettingsItem(stringResource(R.string.settings_privacy)) { onOpenSitePage("privacy") }
            SettingsItem(stringResource(R.string.settings_terms)) { onOpenSitePage("terms") }
            SettingsItem(stringResource(R.string.settings_code_of_conduct)) { onOpenSitePage("code-of-conduct") }
            ListItem(headlineContent = { Text(versionLabel, style = MaterialTheme.typography.bodySmall) })
        }
    }
}

@Composable
private fun SectionHeader(titleRes: Int) {
    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(
        stringResource(titleRes),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun SettingsItem(title: String, summary: String? = null, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = summary?.let { { Text(it) } },
        modifier = Modifier.clickable(onClick = onClick)
    )
}
