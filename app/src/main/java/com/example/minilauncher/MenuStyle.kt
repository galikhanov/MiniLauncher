package com.example.minilauncher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Nothing here paints a screen background: the launcher gets black from the
 * activity's android:windowBackground (res/values/themes.xml) and the overlay
 * gets its scrim from the service's root view (OverlayService).
 */

private val MenuFont = FontFamily(Font(R.font.mplus_rounded1c_extrabold))

private val BaseFontSize = 26.sp

object MenuTextSize {
    val Menu = BaseFontSize
    val Caption = BaseFontSize * 0.7f

    // A button hint's label, and the sizes of the badge beside it: one letter
    // (A, B) or a whole word (SELECT)
    val Hint = BaseFontSize * 0.7f
    val KeyLetter = Hint * 0.85f
    val KeyWord = Hint * 0.5f
}

object MenuDimens {
    /** Every pill insets its text by this much - it is what makes titles line up with rows. */
    val PillInsetH = 14.dp
    val PillInsetV = 3.dp
    val PillInsets = PaddingValues(horizontal = PillInsetH, vertical = PillInsetV)

    // The hint bar is a pill too, tighter around its smaller badges. It is
    // set in from the footer's edge by what that takes off, so a badge at the
    // left end still starts where the rows' text does.
    val HintBarInsetH = 6.dp
    val HintBarInsets = PaddingValues(horizontal = HintBarInsetH, vertical = PillInsetV)
    val HintBarOffset = PillInsetH - HintBarInsetH
    val HintKeyGap = PillInsetH / 2
    val HintGroupGap = HintKeyGap * 2
    val HintKeyWordInset = PillInsetH / 2

    val ScreenPadding = 20.dp
    val SectionGap = 12.dp
    val RowGap = 4.dp

    // The overlay's slot panel (SlotPicker.kt). The caps are what stop a
    // savestate thumbnail, drawn at the core's few hundred pixels, from being
    // blown up across a large phone's screen.
    val SlotFrameInset = 10.dp
    val SlotDot = 8.dp
    val SlotDotGap = 10.dp
    val SlotPanelMaxWidth = 360.dp
    val SlotPanelMaxHeight = 300.dp

    // The game screen's box art (GameScreen.kt), capped for the same reason:
    // libretro's thumbnails are a few hundred pixels on a side.
    val BoxArtMaxWidth = 360.dp
    val BoxArtMaxHeight = 400.dp

    /** Below this body width the overlay stacks the slot panel under the menu (OverlayScreen.kt). */
    val OverlayColumnsMinWidth = 500.dp

    /**
     * Height of a button hint's badge, sized to the text beside it. Taken from
     * the font rather than fixed in dp so it holds up at a system font scale
     * other than 1; 1.15 approximates this font's line box.
     */
    val HintKeySize: Dp
        @Composable get() = with(LocalDensity.current) { MenuTextSize.Hint.toDp() * 1.15f }

    /** The battery icon (BatteryIcon.kt), sized to the title beside it for the same reason. */
    val BatteryIconSize: DpSize
        @Composable get() = with(LocalDensity.current) {
            val height = MenuTextSize.Menu.toDp() * 0.7f
            DpSize(height * 1.75f, height)
        }
}

object MenuColors {
    val Content = Color.White
    val ContentInverted = Color.Black

    /**
     * A row that cannot be activated. Opaque rather than [Content] at an alpha,
     * so it dims against the launcher's black without letting a game show
     * through the glyphs on the overlay.
     */
    val ContentDisabled = Color(0xFF666666)

    /** The charging bolt, laid over the battery icon's white fill. */
    val BatteryBolt = Color(0xFF4D4D4D)

    val PillFocused = Color.White
    val PillIdle = Color.Transparent

    /** The title pill and the hint bar: invisible on black, legible over a game. */
    val PillSolid = Color.Black

    /** Dims the game behind the in-game overlay. */
    val Scrim = Color(0xB3000000)
}

val PillShape = RoundedCornerShape(percent = 50)

fun Modifier.pill(background: Color): Modifier = this
    .clip(PillShape)
    .background(background)
    .padding(MenuDimens.PillInsets)

fun Modifier.menuRowFocus(onFocused: (Boolean) -> Unit): Modifier = this
    .onFocusChanged { onFocused(it.isFocused) }

/**
 * Puts the focus on this row once it is in the composition, for the row a
 * screen opens on (MenuList.MenuPosition). Asked for from the row rather
 * than from the list around it: a lazy row exists only once the list has
 * measured, so a request issued alongside the list would find no row yet
 * and throw. Runs after the row's first frame - the row paints itself
 * highlighted from that frame so nothing is seen of the wait.
 */
@Composable
fun Modifier.menuInitialFocus(take: Boolean): Modifier {
    if (!take) return this
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { requester.requestFocus() }
    return focusRequester(requester)
}

/**
 * The gap above a row. Applied after [menuRowKeys], inside the focus target:
 * what the list scrolls into view is the focusable's rect, and a gap outside it
 * would leave a scrolled list one gap short of a row boundary.
 */
fun Modifier.menuRowGap(): Modifier = this.padding(top = MenuDimens.RowGap)

/**
 * Every key a menu row answers to, in one place. [onActivate] is A, and the
 * touch click, which is the same act; [onStart] and [onX] are the row's second
 * and third actions, where it has them - a game list launches from START and
 * resumes from X. [onStep] is the options rows' left/right, walking a value.
 *
 * A null action is a key this row does not take: it is left to the focus
 * search, which is what lets left/right move between columns on a row with no
 * value to step.
 */
class RowKeys(
    val onActivate: () -> Unit,
    val onStart: (() -> Unit)? = null,
    val onX: (() -> Unit)? = null,
    val onStep: ((delta: Int) -> Unit)? = null,
)

/**
 * A row's whole input contract: the keys of [keys], and touch under them. One
 * handler for all of them, so what a row listens to can be read in one place -
 * a list row and an options row then differ in what they draw, not in how they
 * listen.
 *
 * It also makes the row focusable for the D-pad focus search. indication =
 * null: the default ripple draws a gray focus state layer over the pill; the
 * inverted pill IS our focus indication. [enabled] false is clickable's own
 * disabled state, which drops the row out of the focus search - so the D-pad
 * steps over it - and marks it disabled for accessibility. Pair it with
 * [PillLabel]'s enabled for the matching colour.
 */
@Composable
fun Modifier.menuRowKeys(enabled: Boolean = true, keys: RowKeys): Modifier = this
    // clickable activates on the key UP, which costs the length of the hold.
    // Preview rather than onKeyEvent: dispatch starts at the last key-input node
    // in the chain (clickable's) and bubbles outwards, but every preview handler
    // runs before all of those. clickable is left below to handle touch.
    .onPreviewKeyEvent { event ->
        if (!enabled) return@onPreviewKeyEvent false
        val down = event.type == KeyEventType.KeyDown
        val press = when {
            event.isMenuActivate -> keys.onActivate
            event.key == Key.ButtonStart -> keys.onStart
            event.key == Key.ButtonX -> keys.onX
            else -> null
        }
        if (press != null) {
            if (down && event.nativeKeyEvent.repeatCount == 0) press()
            return@onPreviewKeyEvent true // the UP and any repeats too, so no one sees half a press
        }
        val delta = when (event.key) {
            Key.DirectionLeft -> -1
            Key.DirectionRight -> 1
            else -> return@onPreviewKeyEvent false
        }
        val step = keys.onStep ?: return@onPreviewKeyEvent false
        // A repeat steps again, so a held key walks a long list of values.
        // Only the downs are consumed, which is all it takes to stop the focus
        // search wandering sideways out of the row.
        if (down) step(delta)
        down
    }
    .clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        enabled = enabled,
        onClick = keys.onActivate,
    )

private val KeyEvent.isMenuActivate: Boolean
    get() = key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter

@Composable
fun PillLabel(
    text: String,
    focused: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    MenuText(
        text,
        color = when {
            focused -> MenuColors.ContentInverted
            enabled -> MenuColors.Content
            else -> MenuColors.ContentDisabled
        },
        modifier = modifier.pill(if (focused) MenuColors.PillFocused else MenuColors.PillIdle),
        singleLine = true,
    )
}

private val BaseTextStyle = TextStyle(fontFamily = MenuFont)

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
    // MinUI-style truncation: a name that doesn't fit is clipped to one line
    // and fades out at the end (no wrap, no ellipsis). The mask is applied
    // only once layout has reported the text really overflows.
    //
    // Never read this during composition: onTextLayout writes it from the
    // measure pass, so a composition read costs a second composition and
    // layout. The draw and layer blocks below are the only readers.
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
        // softWrap off so the clipped line runs to the edge (into the fade)
        // instead of ending early at the last word boundary that would fit
        softWrap = !singleLine,
        onTextLayout = { if (singleLine) clipped.value = it.hasVisualOverflow },
    )
}

// DstIn keeps the text's pixels where the mask is opaque and erases them
// where it is transparent; Offscreen compositing scopes the mask to this
// node's own drawing, so the pill background behind the text stays solid.
// The font size doubles as the fade's width - it spans about one glyph.
private fun Modifier.fadeClippedEnd(clipped: State<Boolean>): Modifier = this
    .graphicsLayer {
        // Offscreen costs a buffer per row, so only a row that draws the mask
        // asks for one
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
