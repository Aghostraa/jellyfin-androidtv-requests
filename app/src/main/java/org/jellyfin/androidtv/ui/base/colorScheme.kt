package org.jellyfin.androidtv.ui.base

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import org.jellyfin.design.Tokens

// Marquee palette (S18 pick A), with B's frosted glass on buttons
object MarqueeColors {
	val Background = Color(0xFF05070C)
	val Surface = Color(0xFF121826)
	val Surface2 = Color(0xFF1B2333)
	val Surface3 = Color(0xFF273147)
	val Text = Color(0xFFF3F6FB)
	val Muted = Color(0xFFA4AEC0)
	val Accent = Color(0xFF5CC2FF)
	val Danger = Color(0xFFFF7B7B)
	val Line = Color(0xFF2C3547)

	// Frosted glass fill and edge (B), used on buttons and nav bars
	val Glass = Color(0x1FFFFFFF)
	val GlassEdge = Color(0x24FFFFFF)
	val GlassBar = Color(0x12FFFFFF)
	val GlassBarEdge = Color(0x21FFFFFF)

	// Focused button: iris -> lagoon gradient with dark text and an iris glow
	val FocusIris = Color(0xFFB9AEFF)
	val FocusLagoon = Color(0xFF5BE3D3)
	val OnFocus = Color(0xFF0B0D1A)
	val FocusGlow = Color(0xFF7C5CFF)
}

fun colorScheme(): ColorScheme = ColorScheme(
	background = MarqueeColors.Background,
	onBackground = MarqueeColors.Text,
	button = MarqueeColors.Glass,
	onButton = MarqueeColors.Text,
	buttonFocused = MarqueeColors.FocusLagoon,
	onButtonFocused = MarqueeColors.OnFocus,
	buttonDisabled = Color(0x0FFFFFFF),
	onButtonDisabled = Color(0xFF6B7385),
	buttonActive = Color(0x38FFFFFF),
	onButtonActive = MarqueeColors.Text,
	input = MarqueeColors.Glass,
	onInput = MarqueeColors.Text,
	inputFocused = Color(0x33FFFFFF),
	onInputFocused = MarqueeColors.Text,
	rangeControlBackground = MarqueeColors.Surface3,
	rangeControlFill = MarqueeColors.Accent,
	rangeControlKnob = MarqueeColors.Text,
	seekbarBuffer = MarqueeColors.Muted,
	recording = Tokens.Color.colorRed300,
	onRecording = Tokens.Color.colorRed25,
	badge = MarqueeColors.Accent,
	onBadge = MarqueeColors.Background,
	listHeader = MarqueeColors.Text,
	listOverline = MarqueeColors.Muted,
	listHeadline = MarqueeColors.Text,
	listCaption = MarqueeColors.Muted,
	listButton = Color.Transparent,
	listButtonFocused = MarqueeColors.Surface3,
	surface = MarqueeColors.Surface,
	scrim = Tokens.Color.colorBlack.copy(alpha = 0.67f),
)

@Immutable
data class ColorScheme(
	val background: Color,
	val onBackground: Color,

	val button: Color,
	val onButton: Color,
	val buttonFocused: Color,
	val onButtonFocused: Color,
	val buttonDisabled: Color,
	val onButtonDisabled: Color,
	val buttonActive: Color,
	val onButtonActive: Color,

	val input: Color,
	val onInput: Color,
	val inputFocused: Color,
	val onInputFocused: Color,

	val rangeControlBackground: Color,
	val rangeControlFill: Color,
	val rangeControlKnob: Color,
	val seekbarBuffer: Color,

	val recording: Color,
	val onRecording: Color,

	val badge: Color,
	val onBadge: Color,

	val listHeader: Color,
	val listOverline: Color,
	val listHeadline: Color,
	val listCaption: Color,
	val listButton: Color,
	val listButtonFocused: Color,

	val surface: Color,
	val scrim: Color,
)

val LocalColorScheme = staticCompositionLocalOf { colorScheme() }
