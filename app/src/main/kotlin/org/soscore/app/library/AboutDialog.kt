package org.soscore.app.library

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.soscore.app.R

/**
 * About soscore: its version, its licence and where its source is, its privacy policy, and the licences of what it's
 * built with, among them the Bravura font's, in full, as that licence asks. Each section's title is a heading for
 * screen readers, and the links open in the browser.
 */
@Composable
fun AboutDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val version = remember(context) { versionOf(context) }
    val fontLicence = remember(context) {
        context.resources.openRawResource(R.raw.bravura_ofl).bufferedReader().use { it.readText() }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("About soscore") },
        text = {
            // Focusable, so the text can be scrolled from the keyboard.
            Column(Modifier.focusable().verticalScroll(rememberScrollState())) {
                Text("Version $version", style = MaterialTheme.typography.bodyMedium)
                Section("Licence")
                Text(
                    "soscore is free software, under the GNU General Public License, version 3. You may share " +
                        "and change it under that licence's terms. It comes with no warranty. Its source code is " +
                        "on GitHub.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Link("Source code and licence", SOURCE)
                Section("Privacy")
                Text(
                    "soscore doesn't collect or share any data, and has no internet access. Your scores stay where " +
                        "you save them, and its list of recent scores and unsaved drafts stay on this device.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Link("Privacy policy", PRIVACY)
                Section("Built with")
                Text(
                    "Kotlin, Jetpack Compose and other AndroidX libraries, under the Apache License, version 2.0.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Link("Apache License 2.0", APACHE)
                Section("Music font: Bravura")
                Text(fontLicence, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

@Composable
private fun Section(title: String) = Text(
    title,
    style = MaterialTheme.typography.titleSmall,
    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
)

/** A button that opens [url] in the browser. */
@Composable
private fun Link(label: String, url: String) {
    val context = LocalContext.current
    TextButton(onClick = { open(context, url) }) { Text(label) }
}

private fun open(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        // No browser: nothing to open it with.
    }
}

private fun versionOf(context: Context): String =
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

private const val SOURCE = "https://github.com/Nokondi/soscore"
private const val PRIVACY = "https://github.com/Nokondi/soscore/blob/main/docs/privacy.md"
private const val APACHE = "https://www.apache.org/licenses/LICENSE-2.0"
