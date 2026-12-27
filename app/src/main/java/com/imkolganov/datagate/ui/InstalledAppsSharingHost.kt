package com.imkolganov.datagate.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.imkolganov.datagate.R
import com.imkolganov.datagate.apps.InstalledAppsConsentStore
import com.imkolganov.datagate.apps.InstalledAppsSync
import com.imkolganov.datagate.ui.tv.tvFocusBorder

/** Asks once for consent, then keeps the server's installed-apps list up to date in the background. */
@Composable
fun InstalledAppsSharingHost(isLoggedIn: Boolean, sync: InstalledAppsSync) {
    if (!isLoggedIn) return

    val context = LocalContext.current.applicationContext
    val consentFlow = remember(context) { InstalledAppsConsentStore.consent(context) }
    val consent by consentFlow.collectAsState()

    LaunchedEffect(consent) { sync.sync(consent) }

    if (consent != null) return

    AlertDialog(
        // Dismissing is not an answer: only the two buttons are.
        onDismissRequest = {},
        title = { Text(stringResource(R.string.installed_apps_consent_title)) },
        text = { Text(stringResource(R.string.installed_apps_consent_message)) },
        confirmButton = {
            TextButton(
                onClick = { InstalledAppsConsentStore.setConsent(context, true) },
                modifier = Modifier.tvFocusBorder(),
            ) {
                Text(stringResource(R.string.installed_apps_consent_allow))
            }
        },
        dismissButton = {
            TextButton(
                onClick = { InstalledAppsConsentStore.setConsent(context, false) },
                modifier = Modifier.tvFocusBorder(),
            ) {
                Text(stringResource(R.string.installed_apps_consent_decline))
            }
        },
    )
}
