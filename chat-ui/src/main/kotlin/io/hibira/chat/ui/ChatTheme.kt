package io.hibira.chat.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The colours and shapes of the chat UI. Start from [lightChatColors] or [darkChatColors]. */
@Immutable
data class ChatColors(
    val accent: Color,
    val onAccent: Color,
    val background: Color,
    val surface: Color,
    val text: Color,
    val mutedText: Color,
    val border: Color,
    val ownBubble: Color,
    val ownBubbleText: Color,
    val otherBubble: Color,
    val otherBubbleText: Color,
    val danger: Color,
    val radius: Dp = 18.dp,
    val fontSize: TextUnit = 16.sp,
)

/** The default light colours (the same values as the other Hibira Chat UI kits). */
fun lightChatColors() = ChatColors(
    accent = Color(0xFF2F6FED), onAccent = Color.White,
    background = Color.White, surface = Color(0xFFF2F3F5),
    text = Color(0xFF16181D), mutedText = Color(0xFF6B7280), border = Color(0xFFE5E7EB),
    ownBubble = Color(0xFF2F6FED), ownBubbleText = Color.White,
    otherBubble = Color(0xFFF2F3F5), otherBubbleText = Color(0xFF16181D),
    danger = Color(0xFFD93036),
)

/** The default dark colours. */
fun darkChatColors() = ChatColors(
    accent = Color(0xFF5B8CFF), onAccent = Color.White,
    background = Color(0xFF0F1115), surface = Color(0xFF1C1F26),
    text = Color(0xFFF3F4F6), mutedText = Color(0xFF9CA3AF), border = Color(0xFF2A2E37),
    ownBubble = Color(0xFF3A6FF0), ownBubbleText = Color.White,
    otherBubble = Color(0xFF1C1F26), otherBubbleText = Color(0xFFF3F4F6),
    danger = Color(0xFFFF6369),
)

/** Theme, strings and how users are shown, for every chat composable inside [HibiraChatTheme]. */
@Immutable
data class ChatUiConfig(
    val colors: ChatColors,
    val strings: ChatStrings,
    /** A BCP 47 tag; also the language messages are shown in when translated. */
    val locale: String?,
    val displayName: (String) -> String,
    val avatarUrl: (String) -> String?,
)

internal val LocalChatUi = staticCompositionLocalOf {
    ChatUiConfig(lightChatColors(), ChatStrings.English, "en", { it }, { null })
}

/** The current [ChatUiConfig]. */
val chatUi: ChatUiConfig
    @Composable get() = LocalChatUi.current

/**
 * Sets the look and words of the chat composables inside.
 *
 * @param colors [lightChatColors] or [darkChatColors] by default, following the system.
 * @param locale picks the built-in [ChatStrings] (en, zh-TW, zh-CN, ja, ko, th, vi).
 * @param strings replaces them.
 * @param displayName how a user ID is shown (your own user data).
 * @param avatarUrl a picture URL for a user ID, or null for initials.
 */
@Composable
fun HibiraChatTheme(
    colors: ChatColors = if (isSystemInDarkTheme()) darkChatColors() else lightChatColors(),
    locale: String? = java.util.Locale.getDefault().toLanguageTag(),
    strings: ChatStrings = ChatStrings.forLocale(locale),
    displayName: (String) -> String = { it },
    avatarUrl: (String) -> String? = { null },
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalChatUi provides ChatUiConfig(colors, strings, locale, displayName, avatarUrl), content = content)
}
