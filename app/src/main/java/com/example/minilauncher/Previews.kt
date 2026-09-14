package com.example.minilauncher

import androidx.compose.ui.tooling.preview.Preview

/*
 * The displays every screen's preview is rendered at: the Retroid's near-square
 * panel (1240x1080 at 2x), which the layout is made for, and a Pixel-class 19.5:9 phone held
 * both ways round, to catch what only a narrower or taller screen shows.
 * Sizes are in dp, so a phone's pixel density does not enter. Multipreview
 * annotations, so a preview function is written once. The screens paint no
 * background of their own (the launcher's is the activity theme's), hence
 * the black; the overlay's previews sit on a green that stands in for the
 * game its scrim dims.
 */

@Preview(name = "Retroid", widthDp = 620, heightDp = 540, showBackground = true, backgroundColor = 0xFF000000)
@Preview(name = "Phone landscape", widthDp = 891, heightDp = 411, showBackground = true, backgroundColor = 0xFF000000)
@Preview(name = "Phone portrait", widthDp = 411, heightDp = 891, showBackground = true, backgroundColor = 0xFF000000)
annotation class ScreenPreviews

@Preview(name = "Retroid", widthDp = 620, heightDp = 540, showBackground = true, backgroundColor = 0xFF8B9A6D)
@Preview(name = "Phone landscape", widthDp = 891, heightDp = 411, showBackground = true, backgroundColor = 0xFF8B9A6D)
@Preview(name = "Phone portrait", widthDp = 411, heightDp = 891, showBackground = true, backgroundColor = 0xFF8B9A6D)
annotation class OverlayPreviews
