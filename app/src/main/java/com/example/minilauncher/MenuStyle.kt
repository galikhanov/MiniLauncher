package com.example.minilauncher

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val MenuFont = FontFamily(Font(R.font.mplus_rounded1c_extrabold))

private val BaseFontSize = 26.sp

object MenuTextSize {
    val Menu = BaseFontSize
    val Caption = BaseFontSize * 0.7f
    val Hint = BaseFontSize * 0.7f
    val KeyLetter = Hint * 0.85f
    val KeyWord = Hint * 0.5f
}

object MenuDimens {
    // Applied only through Modifier.pill: it is what lines titles up with the rows
    val PillInsetH = 14.dp
    val PillInsetV = 3.dp
    val PillInsets = PaddingValues(horizontal = PillInsetH, vertical = PillInsetV)

    // Set in by what its tighter insets save, so a badge at the left end starts
    // where the rows' text does
    val HintBarInsetH = 6.dp
    val HintBarInsets = PaddingValues(horizontal = HintBarInsetH, vertical = PillInsetV)
    val HintBarOffset = PillInsetH - HintBarInsetH
    val HintKeyGap = PillInsetH / 2
    val HintGroupGap = HintKeyGap * 2
    val HintKeyWordInset = PillInsetH / 2

    val ScreenPadding = 20.dp
    val SectionGap = 12.dp
    val RowGap = 4.dp

    val ScrollArrow = DpSize(14.dp, 7.dp)
    val ScrollArrowStroke = 2.dp
    val ScrollArrowGap = 6.dp

    // Fixed, so a list can be cut to whole rows (MenuBody). The label's line
    // box is 1.395 em in this font; the gap above the pill is the headroom.
    val RowHeight: Dp
        @Composable get() = with(LocalDensity.current) { MenuTextSize.Menu.toDp() * 1.4f } + PillInsetV * 2 + RowGap

    val SecondaryInset = 80.dp

    // The caps keep a picture of a few hundred pixels from being blown up across a large phone
    val SlotFrameInset = 10.dp
    val SlotDot = 8.dp
    val SlotDotGap = 10.dp
    val SlotPanelMaxWidth = 360.dp
    val SlotPanelMaxHeight = 300.dp
    val BoxArtMaxWidth = 360.dp
    val BoxArtMaxHeight = 400.dp

    val OverlayColumnsMinWidth = 500.dp

    // The sizes below follow the font, so they hold up at a system font scale
    // other than 1. 1.15 approximates this font's line box.
    val HintKeySize: Dp
        @Composable get() = with(LocalDensity.current) { MenuTextSize.Hint.toDp() * 1.15f }

    val CheckMarkSize: Dp
        @Composable get() = with(LocalDensity.current) { MenuTextSize.Menu.toDp() * 0.7f }

    val LoaderSize: Dp
        @Composable get() = with(LocalDensity.current) { MenuTextSize.Menu.toDp() * 1.3f }

    val BatteryIconSize: DpSize
        @Composable get() = with(LocalDensity.current) {
            val height = MenuTextSize.Menu.toDp() * 0.7f
            DpSize(height * 1.75f, height)
        }
}

object MenuColors {
    val Content = Color.White
    val ContentInverted = Color.Black

    // Opaque rather than white at an alpha, so a game cannot show through the
    // glyphs on the overlay
    val ContentDisabled = Color(0xFF666666)

    val BatteryBolt = Color(0xFF4D4D4D)

    val PillSelected = Color.White
    val PillIdle = Color.Transparent

    // Invisible on the launcher's black, legible over a game
    val PillSolid = Color.Black

    val Scrim = Color(0xB3000000)
}

val PillShape = RoundedCornerShape(percent = 50)

fun Modifier.pill(background: Color): Modifier = this
    .clip(PillShape)
    .background(background)
    .padding(MenuDimens.PillInsets)

/** The gap above a row; applied after [menuRowTap] so it is part of the tap target. */
fun Modifier.menuRowGap(): Modifier = this.padding(top = MenuDimens.RowGap)

/**
 * A tap moves the highlight to the row and activates it. Deliberately not
 * clickable(), which makes the row focusable: a focused row and the
 * highlighted one would then be two things, and a key the host passes on
 * (a keyboard's Enter) would activate the focused one.
 */
@Composable
fun Modifier.menuRowTap(selected: Boolean, enabled: Boolean = true, onTap: () -> Unit): Modifier {
    val tap by rememberUpdatedState(onTap)
    val live by rememberUpdatedState(enabled)
    return this
        .semantics {
            role = Role.Button
            this.selected = selected
            if (!enabled) disabled()
            onClick {
                if (live) tap()
                live
            }
        }
        .pointerInput(Unit) { detectTapGestures { if (live) tap() } }
}

@Composable
fun PillLabel(text: String, selected: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true) {
    MenuText(
        text,
        color = when {
            !enabled -> MenuColors.ContentDisabled
            selected -> MenuColors.ContentInverted
            else -> MenuColors.Content
        },
        modifier = modifier.pill(if (selected) MenuColors.PillSelected else MenuColors.PillIdle),
        singleLine = true,
    )
}

private val BaseTextStyle = TextStyle(fontFamily = MenuFont)

/** [singleLine] text that does not fit is clipped and fades out at its end, MinUI-style. */
@Composable
fun MenuText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = MenuTextSize.Menu,
    singleLine: Boolean = false,
    textAlign: TextAlign? = null,
    minLines: Int = 1,
) {
    // Written from the measure pass: read only in the layer and draw blocks.
    // A read in composition costs a second composition and layout.
    val clipped = remember(text) { mutableStateOf(false) }
    val style = remember(color, fontSize, textAlign) {
        BaseTextStyle.copy(
            color = color,
            fontSize = fontSize,
            textAlign = textAlign ?: TextAlign.Unspecified,
        )
    }
    BasicText(
        text = text,
        modifier = if (singleLine) modifier.fadeClippedEnd(clipped) else modifier,
        style = style,
        minLines = minLines,
        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
        // Off, so the clipped line runs on into the fade instead of ending at a word
        softWrap = !singleLine,
        onTextLayout = { if (singleLine) clipped.value = it.hasVisualOverflow },
    )
}

// DstIn erases the text where the mask is transparent; Offscreen scopes that
// to the text, so a pill behind it stays solid. Offscreen costs a buffer, so
// only a clipped text asks for one.
private fun Modifier.fadeClippedEnd(clipped: State<Boolean>): Modifier = this
    .graphicsLayer {
        compositingStrategy =
            if (clipped.value) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }
    .drawWithContent {
        drawContent()
        if (!clipped.value) return@drawWithContent
        drawRect(
            brush = Brush.horizontalGradient(
                0f to Color.Black,
                1f to Color.Transparent,
                startX = size.width - MenuTextSize.Menu.toPx(),
                endX = size.width,
            ),
            blendMode = BlendMode.DstIn,
        )
    }
