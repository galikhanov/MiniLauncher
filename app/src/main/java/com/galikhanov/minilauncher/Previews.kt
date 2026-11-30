package com.galikhanov.minilauncher

import androidx.compose.ui.tooling.preview.Preview

/*
 * The Retroid's near-square panel (1240x1080 at 2x), which the layout is made
 * for, and a 19.5:9 phone both ways round. The overlay's previews sit on a
 * green standing in for the game its scrim dims.
 */
@Preview(name = "Retroid", widthDp = 620, heightDp = 540, showBackground = true, backgroundColor = 0xFF000000)
@Preview(name = "Phone landscape", widthDp = 891, heightDp = 411, showBackground = true, backgroundColor = 0xFF000000)
@Preview(name = "Phone portrait", widthDp = 411, heightDp = 891, showBackground = true, backgroundColor = 0xFF000000)
annotation class ScreenPreviews

@Preview(name = "Retroid", widthDp = 620, heightDp = 540, showBackground = true, backgroundColor = 0xFF8B9A6D)
@Preview(name = "Phone landscape", widthDp = 891, heightDp = 411, showBackground = true, backgroundColor = 0xFF8B9A6D)
@Preview(name = "Phone portrait", widthDp = 411, heightDp = 891, showBackground = true, backgroundColor = 0xFF8B9A6D)
annotation class OverlayPreviews
