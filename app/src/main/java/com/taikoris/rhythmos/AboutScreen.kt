package com.taikoris.rhythmos

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun AboutScreen(version: String, close: () -> Unit, showThirdParty: () -> Unit, modifier: Modifier) {
    val openLink = aboutLinkOpener()
    SettingsLayout("About", modifier, close) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface).padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(painterResource(R.drawable.ic_rhythmos), contentDescription = null, modifier = Modifier.size(56.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Rhythmos", style = MaterialTheme.typography.headlineSmall)
                Text("An open-source product by TAIKORIS", color = Secondary, style = MaterialTheme.typography.bodyMedium)
                Text("Version $version", color = Amber, style = MaterialTheme.typography.labelLarge)
            }
        }
        SettingsSection("Credits") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Image(
                    painterResource(R.drawable.farhanzihadi_avatar),
                    contentDescription = null,
                    modifier = Modifier.size(48.dp).clip(CircleShape),
                    contentScale = ContentScale.Crop,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("FarhanZihadi", style = MaterialTheme.typography.titleMedium)
                    Text("Core development and maintenance", color = Secondary, style = MaterialTheme.typography.bodyMedium)
                }
            }
            FlowRow(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { openLink("https://github.com/FarhanZihadi") }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("GitHub")
                }
                TextButton(onClick = { openLink("https://www.facebook.com/Farhan.Zihadi") }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Facebook")
                }
                TextButton(onClick = { openLink("https://www.instagram.com/farhan.zihadi") }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Instagram")
                }
            }
            SettingsDivider()
            SettingsLink(Icons.Outlined.Lightbulb, "Sakibul Hasan Nirob (Heisenberg)", "Original idea · Facebook", external = true) {
                openLink("https://www.facebook.com/ThunderEmper0r")
            }
            SettingsDivider()
            SettingsLink(Icons.Outlined.Groups, "GitHub contributors", external = true) { openLink("$PROJECT_URL/graphs/contributors") }
        }
        SettingsSection("Project") {
            SettingsLink(Icons.Outlined.Code, "Source code", "taikoris/Rhythmos on GitHub", external = true) { openLink(PROJECT_URL) }
            SettingsDivider()
            SettingsLink(Icons.Outlined.History, "Release history", external = true) { openLink(RELEASES_URL) }
            SettingsDivider()
            SettingsLink(Icons.Outlined.BugReport, "Report an issue", external = true) { openLink("$PROJECT_URL/issues") }
        }
        SettingsSection("Acknowledgments") {
            SettingsLink(Icons.AutoMirrored.Outlined.Article, "Third-party credits", "Libraries, services, and design references", open = showThirdParty)
        }
    }
}

@Composable
internal fun ThirdPartyCreditsScreen(close: () -> Unit, modifier: Modifier) {
    val openLink = aboutLinkOpener()
    var license by rememberSaveable { mutableStateOf<ThirdPartyLicense?>(null) }
    SettingsLayout("Third-party credits", modifier, close, backLabel = "Back to About") {
        SettingsSection("Libraries and assets") {
            CreditLinks(libraryCredits, openLink)
            for (notice in ThirdPartyLicense.entries) {
                SettingsDivider()
                SettingsLink(Icons.AutoMirrored.Outlined.Article, notice.title, notice.type) { license = notice }
            }
        }
        SettingsSection("Services") { CreditLinks(serviceCredits, openLink) }
        SettingsSection("Inspiration") { CreditLinks(inspirationCredits, openLink) }
    }
    license?.let { LicenseDialog(it) { license = null } }
}

private enum class ThirdPartyLicense(val title: String, val type: String, val fileName: String) {
    InstrumentSans("Instrument Sans license", "SIL Open Font License 1.1", "Instrument-Sans-OFL.txt"),
    ShazamIO("ShazamIO license", "MIT License", "ShazamIO-MIT.txt"),
}

private data class CreditLink(val name: String, val contribution: String, val url: String)

private val libraryCredits = listOf(
    CreditLink("Jetpack Compose and Material 3", "Android interface", "https://developer.android.com/compose"),
    CreditLink("Jetpack Media3", "Playback, media sessions, and downloads", "https://developer.android.com/media/media3"),
    CreditLink("WorkManager", "Scheduled update checks", "https://developer.android.com/topic/libraries/architecture/workmanager"),
    CreditLink("Coil", "Artwork loading", "https://coil-kt.github.io/coil/"),
    CreditLink("OkHttp", "Network requests", "https://square.github.io/okhttp/"),
    CreditLink("Instrument Sans", "Typeface by the Instrument Sans Project Authors", "https://github.com/Instrument/instrument-sans"),
    CreditLink("ShazamIO and shazamio-core", "Audio fingerprint format and recognition client reference", "https://github.com/shazamio/ShazamIO"),
)

private val serviceCredits = listOf(
    CreditLink("YouTube Music", "Catalog and media", "https://music.youtube.com/"),
    CreditLink("LRCLIB", "Song lyrics", "https://lrclib.net/"),
    CreditLink("Shazam", "Default song recognition provider", "https://www.shazam.com/"),
    CreditLink("AudD", "Song recognition", "https://audd.io/"),
)

private val inspirationCredits = listOf(
    CreditLink("ytm-rs", "Native music player reference", "https://github.com/grapedjuice/ytm-rs"),
    CreditLink("Brave Shields", "Content filtering reference", "https://brave.com/shields/"),
)

@Composable
private fun CreditLinks(credits: List<CreditLink>, open: (String) -> Unit) {
    credits.forEachIndexed { index, credit ->
        if (index > 0) SettingsDivider()
        SettingsLink(Icons.Outlined.Link, credit.name, credit.contribution, external = true) { open(credit.url) }
    }
}

@Composable
private fun LicenseDialog(license: ThirdPartyLicense, close: () -> Unit) {
    val assets = LocalContext.current.assets
    val text by produceState<String?>(null, assets, license) {
        value = withContext(Dispatchers.IO) {
            try {
                assets.open(license.fileName).bufferedReader().use { it.readText() }
            } catch (_: IOException) {
                "The license text couldn't be opened."
            }
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(license.title) },
        text = {
            SelectionContainer {
                Text(text ?: "Loading license…", Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()))
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Done") } },
    )
}

@Composable
private fun aboutLinkOpener(): (String) -> Unit {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    return { url ->
        try {
            handler.openUri(url)
        } catch (_: IllegalArgumentException) {
            Toast.makeText(context, "No app could open this link.", Toast.LENGTH_SHORT).show()
        }
    }
}
