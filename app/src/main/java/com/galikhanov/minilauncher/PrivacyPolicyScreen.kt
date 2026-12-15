package com.galikhanov.minilauncher

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable

/**
 * PRIVACY.md's text, which Google Play wants inside the app as well as behind
 * the listing's link: change both together.
 */
@Composable
fun PrivacyPolicyScreen(scroll: ScrollState) {
    MenuScaffold(
        title = "Privacy Policy",
        footer = { HintBars(leading = emptyList(), trailing = listOf("B" to "BACK")) },
    ) {
        ScrollingBody(scroll) {
            Paragraph("MiniLauncher, by Azat Galikhanov. Last updated 15 December 2026.")
            Paragraph(
                "MiniLauncher collects no personal data. It has no account, no ads, no analytics and no crash " +
                    "reporting, and it sends nothing about you or your device to the developer or to anyone else."
            )

            Heading("What Stays on Your Device")
            Paragraph(
                "The consoles you add, the folders you pick, your games' details and box art, and how often and how " +
                    "long you play. These are kept in MiniLauncher's own storage, which Android deletes when you " +
                    "uninstall MiniLauncher. MiniLauncher opts out of Android's backup to your Google account, so " +
                    "they are not copied there."
            )
            Paragraph(
                "The RetroArch settings, saves and states MiniLauncher keeps for you. These are in a folder inside " +
                    "RetroArch's folder, Android/media/com.retroarch.aarch64/MiniLauncher unless you picked another. " +
                    "Uninstalling MiniLauncher leaves them; delete the folder yourself if you no longer want them. " +
                    "Uninstalling RetroArch deletes RetroArch's media folder, this one included."
            )
            Paragraph(
                "Your apps. The apps with a home screen icon are listed under Games and Apps, as Android reports " +
                    "them. The list is not stored or sent anywhere; the category you pick for an app is kept in " +
                    "MiniLauncher's storage."
            )
            Paragraph(
                "MiniLauncher reads only the folders you pick in Android's folder picker. It has no permission to " +
                    "the rest of your storage."
            )

            Heading("What Goes over the Network")
            Paragraph(
                "MiniLauncher goes online only when you choose Options > Metadata > Download. It then downloads " +
                    "libretro's game databases and box art from GitHub (raw.githubusercontent.com). Like any " +
                    "download, the request lets GitHub see your IP address and which files were fetched, and box art " +
                    "files are named after your games. GitHub handles that under the GitHub General Privacy " +
                    "Statement, at docs.github.com. MiniLauncher sends nothing else with those requests."
            )
            Paragraph(
                "The in-game menu works through a small server inside MiniLauncher that RetroArch calls when you " +
                    "press the menu button. It listens on the device's own loopback address, so no other device can " +
                    "reach it."
            )

            Heading("Permissions")
            Paragraph("Home app: to be your home screen.")
            Paragraph("Draw over other apps: the in-game menu, drawn over RetroArch.")
            Paragraph(
                "Run in the foreground: the service behind the in-game menu runs from the start of a game until you " +
                    "are back in MiniLauncher and RetroArch has closed. Android lists it as running meanwhile. " +
                    "MiniLauncher never asks to show notifications; this one appears only on Android 12 and earlier, " +
                    "or once you allow it."
            )
            Paragraph("Internet: the metadata download above.")
            Paragraph(
                "Delete apps: Delete in an app's menu asks Android to uninstall that app, and Android confirms with " +
                    "you first."
            )

            Heading("Changes")
            Paragraph(
                "Any change to this policy is made in PRIVACY.md at github.com/galikhanov/MiniLauncher, and its " +
                    "history is kept there."
            )

            Heading("Contact")
            Paragraph(
                "Questions about this policy can be raised as an issue at github.com/galikhanov/MiniLauncher/issues."
            )
        }
    }
}

@ScreenPreviews
@Composable
private fun PrivacyPolicyScreenPreview() {
    PrivacyPolicyScreen(scroll = rememberScrollState())
}
