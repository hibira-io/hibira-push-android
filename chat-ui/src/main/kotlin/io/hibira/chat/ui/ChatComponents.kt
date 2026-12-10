package io.hibira.chat.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.hibira.chat.Attachment
import io.hibira.chat.ChatClient
import io.hibira.chat.Conversation
import io.hibira.chat.LinkPreview
import io.hibira.chat.Message
import io.hibira.chat.Quote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The reactions offered on a long press, in order. */
val DefaultReactions = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

private val AvatarColors = listOf(0xFFE5484D, 0xFFF76B15, 0xFFFFB224, 0xFF30A46C, 0xFF12A594, 0xFF0090FF, 0xFF6E56CF, 0xFFD6409F).map { Color(it) }

/** A user's picture, or their initials on a colour picked from their ID. */
@Composable
fun ChatAvatar(userId: String?, modifier: Modifier = Modifier, name: String? = null, size: Dp = 36.dp) {
    val ui = chatUi
    val url = userId?.let(ui.avatarUrl)
    val shape = modifier.size(size).clip(CircleShape)
    if (url != null) {
        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = shape)
        return
    }
    val label = name ?: userId?.let(ui.displayName).orEmpty()
    Box(shape.background(AvatarColors[avatarColorIndex(userId ?: label, AvatarColors.size)]), contentAlignment = Alignment.Center) {
        Text(initials(label), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.4f).sp)
    }
}

/**
 * The user's conversations, latest first, with avatar, title, last-message
 * preview, time and unread badge. Live: new messages move a conversation to
 * the top. Pages load as the user scrolls.
 *
 * @param previews ask the server for each conversation's last message.
 * @param title the row title (default: the name, or the other members' names).
 */
@Composable
fun ConversationList(
    client: ChatClient,
    onSelect: (Conversation) -> Unit,
    modifier: Modifier = Modifier,
    previews: Boolean = true,
    pageSize: Int = 30,
    title: ((Conversation) -> String)? = null,
) {
    val ui = chatUi
    val c = ui.colors
    val controller = remember(client, pageSize, previews) { client.conversationList(pageSize, previews) }
    DisposableEffect(controller) {
        controller.start()
        onDispose { controller.close() }
    }
    val state by controller.state.collectAsState()
    val listState = rememberLazyListState()
    val nearEnd by remember { derivedStateOf { (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= listState.layoutInfo.totalItemsCount - 3 } }
    LaunchedEffect(nearEnd, state.hasMore) { if (nearEnd && state.hasMore) controller.loadMore() }
    val me = client.userId

    Box(modifier.fillMaxSize().background(c.background)) {
        when {
            state.loading && state.conversations.isEmpty() -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = c.accent)
            state.conversations.isEmpty() -> Text(ui.strings.noConversations, Modifier.align(Alignment.Center).padding(24.dp), color = c.mutedText)
            else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize().testTag("chat-conversations")) {
                items(state.conversations, key = { it.id }) { conv ->
                    ConversationRow(conv, me, title?.invoke(conv) ?: conversationTitle(conv, me, ui.displayName)) { onSelect(conv) }
                }
                if (state.loadingMore) item { Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { CircularProgressIndicator(color = c.accent) } }
            }
        }
    }
}

@Composable
private fun ConversationRow(conv: Conversation, me: String, name: String, onClick: () -> Unit) {
    val ui = chatUi
    val c = ui.colors
    val unread = conv.unread ?: 0
    val others = conv.members.filter { it.userId != me }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = if (unread > 0) "$name, $unread" else name },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (others.size == 1) ChatAvatar(others[0].userId, size = 48.dp) else ChatAvatar(conv.id, name = name, size = 48.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f).padding(end = 8.dp), color = c.text, fontSize = 16.sp, fontWeight = if (unread > 0) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatListTime(conv.lastMessage?.createdAt ?: conv.updatedAt, ui.strings), color = if (unread > 0) c.accent else c.mutedText, fontSize = 12.sp)
            }
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    previewText(conv.lastMessage, ui.strings, me, ui.displayName, ui.locale),
                    Modifier.weight(1f).padding(end = 8.dp), color = if (unread > 0) c.text else c.mutedText, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (unread > 0) {
                    Box(Modifier.heightIn(min = 20.dp).widthIn(min = 20.dp).clip(RoundedCornerShape(10.dp)).background(c.accent).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                        Text(if (unread > 99) "99+" else unread.toString(), color = c.onAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
    HorizontalDivider(color = c.border, thickness = 0.5.dp)
}

/** "Ann is typing…" for the members typing now. */
@Composable
fun TypingIndicator(users: Collection<String>, modifier: Modifier = Modifier) {
    if (users.isEmpty()) return
    val ui = chatUi
    val s = ui.strings
    val text = if (users.size == 1) s.format(s.typingOne, "name" to ui.displayName(users.first())) else s.format(s.typingMany, "count" to users.size)
    Text(text, modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = ui.colors.mutedText, fontSize = 12.sp)
}

/**
 * The message box: grows with the text, calls [onTyping] as the user types,
 * and shows a file button when [onAttach] is given.
 */
@Composable
fun ChatComposer(
    onSend: suspend (String) -> Unit,
    modifier: Modifier = Modifier,
    onTyping: () -> Unit = {},
    onAttach: (() -> Unit)? = null,
    editing: Message? = null,
    onCancelEdit: () -> Unit = {},
    enabled: Boolean = true,
    replyTo: Message? = null,
    onCancelReply: () -> Unit = {},
) {
    val ui = chatUi
    val c = ui.colors
    val s = ui.strings
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(editing) { if (editing != null) text = editing.text }
    val canSend = text.isNotBlank() && !busy && enabled
    Column(modifier.fillMaxWidth().background(c.background)) {
        HorizontalDivider(color = c.border, thickness = 0.5.dp)
        if (editing != null) {
            Row(Modifier.fillMaxWidth().background(c.surface).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(s.editing, Modifier.weight(1f), color = c.mutedText, fontSize = 12.sp)
                Text(s.cancel, Modifier.clickable { text = ""; onCancelEdit() }, color = c.accent, fontSize = 12.sp)
            }
        } else if (replyTo != null) {
            Row(Modifier.fillMaxWidth().background(c.surface).padding(horizontal = 16.dp, vertical = 6.dp).testTag("chat-replying"), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.replyingTo.replace("{name}", replyTo.name ?: ui.displayName(replyTo.sender.orEmpty())), color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(replyTo.text.ifEmpty { replyTo.attachments.firstOrNull()?.name.orEmpty() }, color = c.mutedText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(s.cancel, Modifier.clickable { onCancelReply() }, color = c.accent, fontSize = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
            if (onAttach != null && editing == null) {
                RoundButton(s.attach, c.surface, enabled && !busy, onAttach, Modifier.testTag("chat-attach")) {
                    Icon(Icons.Filled.Add, null, tint = c.mutedText)
                }
            }
            BasicTextField(
                value = text,
                onValueChange = { text = it; if (it.isNotEmpty() && editing == null) onTyping() },
                enabled = enabled,
                textStyle = TextStyle(color = c.text, fontSize = c.fontSize),
                cursorBrush = SolidColor(c.accent),
                maxLines = 6,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp).heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(c.surface)
                    .padding(horizontal = 14.dp, vertical = 10.dp).semantics { contentDescription = s.placeholder }.testTag("chat-input"),
                decorationBox = { inner ->
                    if (text.isEmpty()) Text(s.placeholder, color = c.mutedText, fontSize = c.fontSize)
                    inner()
                },
            )
            RoundButton(if (editing != null) s.save else s.send, if (canSend) c.accent else c.surface, canSend, {
                val value = text.trim()
                busy = true
                scope.launch {
                    try {
                        onSend(value)
                        text = ""
                    } catch (_: Exception) {
                    } finally {
                        busy = false
                    }
                }
            }, Modifier.testTag("chat-send")) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = c.onAccent, strokeWidth = 2.dp)
                else Icon(if (editing != null) Icons.Filled.Check else Icons.AutoMirrored.Filled.Send, null, tint = if (canSend) c.onAccent else c.mutedText, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun RoundButton(label: String, bg: Color, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.size(40.dp).clip(CircleShape).background(bg).clickable(enabled = enabled, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/**
 * One conversation, ready to use: messages grouped by sender with day
 * separators (older pages load as the user scrolls up), "Seen", typing,
 * reactions, images and files, and a long-press menu to react, copy, edit,
 * delete, translate or report. The composer sits at the bottom and follows
 * the keyboard.
 *
 * @param language show messages translated into this language and offer
 *   Translate (default: the theme's locale when messages carry translations).
 * @param allowAttachments show the file button (the system file picker).
 * @param onOpenAttachment opens a tapped file (default: its link).
 * @param showNames senders' names above their messages (default: in groups of 3+).
 * @param onForward offers Forward in the menu and gets the message; pick the
 *   target and call [ChatClient.forward] (default: no Forward).
 * @param pins offer Pin / Unpin and show the pinned bar at the top.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ConversationView(
    client: ChatClient,
    conversationId: String,
    modifier: Modifier = Modifier,
    pageSize: Int = 50,
    language: String? = null,
    reactions: List<String> = DefaultReactions,
    allowAttachments: Boolean = true,
    onOpenAttachment: ((Attachment) -> Unit)? = null,
    showNames: Boolean? = null,
    onForward: ((Message) -> Unit)? = null,
    pins: Boolean = true,
) {
    val ui = chatUi
    val c = ui.colors
    val s = ui.strings
    val controller = remember(client, conversationId, pageSize) { client.conversationController(conversationId, pageSize) }
    DisposableEffect(controller) {
        controller.start()
        onDispose { controller.close() }
    }
    val state by controller.state.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val uri = LocalUriHandler.current
    val me = client.userId
    var editing by remember { mutableStateOf<Message?>(null) }
    var replyTo by remember { mutableStateOf<Message?>(null) }
    var pinned by remember(conversationId) { mutableStateOf<List<Message>>(emptyList()) }
    LaunchedEffect(conversationId, pins) { if (pins) runCatching { client.pins(conversationId) }.onSuccess { pinned = it } }
    // Keep the pinned bar current with pins and unpins that arrive live.
    LaunchedEffect(state.messages) {
        if (!pins) return@LaunchedEffect
        val bySeq = state.messages.associateBy { it.seq }
        val kept = pinned.mapNotNull { p -> bySeq[p.seq]?.let { if (it.isPinned && !it.isDeleted) it else null } ?: p.takeIf { it.seq !in bySeq } }
        val added = state.messages.filter { it.isPinned && !it.isDeleted && kept.none { k -> k.seq == it.seq } }
        pinned = (added + kept).sortedByDescending { it.pinnedAt.orEmpty() }
    }
    var notice by remember { mutableStateOf("") }
    val rows = remember(state.messages, s) { messageRows(state.messages, s) }
    val group = showNames ?: ((state.conversation?.members?.size ?: 0) > 2)
    val seenSeq = remember(state.messages, state.reads) {
        state.messages.lastOrNull { it.sender == me && !it.isDeleted }?.let { if (state.readBy(it.seq, me).isNotEmpty()) it.seq else 0L } ?: 0L
    }
    val listState = rememberLazyListState()
    val nearTop by remember { derivedStateOf { (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= listState.layoutInfo.totalItemsCount - 3 } }
    LaunchedEffect(nearTop, state.hasOlder) { if (nearTop && state.hasOlder) controller.loadOlder() }
    LaunchedEffect(state.lastSeq, state.loading) { if (!state.loading && state.lastSeq > 0) runCatching { controller.markRead() } }
    LaunchedEffect(notice) { if (notice.isNotEmpty()) { delay(3000); notice = "" } }
    val open: (Attachment) -> Unit = { a -> onOpenAttachment?.invoke(a) ?: a.url?.let { runCatching { uri.openUri(it) } } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { picked: Uri? ->
        if (picked != null) scope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) { readPicked(context, picked) }
                val att = client.upload(conversationId, file.first, file.second, file.third)
                controller.send("", attachments = listOf(att))
            }
        }
    }

    Column(modifier.fillMaxSize().background(c.background).imePadding()) {
        pinned.firstOrNull()?.let { p ->
            Row(Modifier.fillMaxWidth().background(c.surface).padding(horizontal = 16.dp, vertical = 8.dp).testTag("chat-pinned"), verticalAlignment = Alignment.CenterVertically) {
                Text("📌", Modifier.padding(end = 8.dp), fontSize = 14.sp)
                Column(Modifier.weight(1f)) {
                    Text(if (pinned.size > 1) "${s.pinned} · ${pinned.size}" else s.pinned, color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(p.textIn(language).ifEmpty { p.attachments.firstOrNull()?.name.orEmpty() }, color = c.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(color = c.border, thickness = 0.5.dp)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.loading && state.messages.isEmpty() -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = c.accent)
                state.error != null && state.messages.isEmpty() && !state.closed -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(s.loadError, color = c.mutedText)
                    Text(s.retry, Modifier.padding(12.dp).clickable { scope.launch { controller.refresh() } }, color = c.accent, fontWeight = FontWeight.SemiBold)
                }
                rows.isEmpty() -> Text(s.noMessages, Modifier.align(Alignment.Center), color = c.mutedText)
                else -> LazyColumn(
                    state = listState, reverseLayout = true, modifier = Modifier.fillMaxSize().testTag("chat-messages"),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    items(rows, key = { it.key }) { row ->
                        when (row) {
                            is MessageRow.Day -> Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), Alignment.Center) {
                                Text(row.label, Modifier.clip(RoundedCornerShape(10.dp)).background(c.surface).padding(horizontal = 10.dp, vertical = 3.dp), color = c.mutedText, fontSize = 12.sp)
                            }
                            is MessageRow.System -> Text(row.message.textIn(language), Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp), color = c.mutedText, fontSize = 12.sp, textAlign = TextAlign.Center)
                            is MessageRow.Item -> MessageBubble(
                                row, me, language, group, row.message.seq == seenSeq, reactions, open,
                                onReact = { e -> scope.launch { runCatching { controller.toggleReaction(row.message.seq, e) } } },
                                actions = buildList {
                                    val m = row.message
                                    if (!state.closed) add(s.reply to { editing = null; replyTo = m })
                                    if (m.text.isNotEmpty()) add(s.copy to { clipboard.setText(AnnotatedString(m.textIn(language))) })
                                    if (onForward != null) add(s.forward to { onForward(m) })
                                    if (pins) add((if (m.isPinned) s.unpin else s.pin) to { scope.launch { runCatching { controller.pin(m.seq, !m.isPinned) } }; Unit })
                                    if (m.sender == me && m.forwarded == null) add(s.edit to { replyTo = null; editing = m })
                                    if (language != null && m.language != language && m.translations[language] == null) {
                                        add(s.translate to { scope.launch { runCatching { controller.translate(m.seq, language) } }; Unit })
                                    }
                                    if (m.sender != me) add(s.report to { scope.launch { runCatching { client.report(conversationId, m.seq) }.onSuccess { notice = s.reported } }; Unit })
                                    if (m.sender == me) add(s.delete to { scope.launch { runCatching { controller.delete(m.seq) } }; Unit })
                                },
                            )
                        }
                    }
                    if (state.loadingOlder) item { Box(Modifier.fillMaxWidth().padding(12.dp), Alignment.Center) { CircularProgressIndicator(color = c.accent) } }
                }
            }
        }
        TypingIndicator(state.typing)
        if (notice.isNotEmpty()) Text(notice, Modifier.fillMaxWidth().padding(6.dp), color = c.mutedText, fontSize = 12.sp, textAlign = TextAlign.Center)
        if (state.closed) {
            HorizontalDivider(color = c.border, thickness = 0.5.dp)
            Text(s.closed, Modifier.fillMaxWidth().padding(16.dp), color = c.mutedText, textAlign = TextAlign.Center)
        } else {
            ChatComposer(
                onSend = { text ->
                    val e = editing
                    if (e != null) {
                        controller.edit(e.seq, text)
                        editing = null
                    } else {
                        controller.send(text, replyTo = replyTo?.seq)
                        replyTo = null
                    }
                },
                onTyping = controller::typing,
                onAttach = if (allowAttachments) ({ picker.launch("*/*") }) else null,
                editing = editing,
                onCancelEdit = { editing = null },
                replyTo = replyTo,
                onCancelReply = { replyTo = null },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    row: MessageRow.Item,
    me: String,
    language: String?,
    showName: Boolean,
    seen: Boolean,
    reactions: List<String>,
    open: (Attachment) -> Unit,
    onReact: (String) -> Unit,
    actions: List<Pair<String, () -> Unit>>,
) {
    val ui = chatUi
    val c = ui.colors
    val s = ui.strings
    val m = row.message
    val mine = m.sender == me
    val deleted = m.isDeleted
    var menu by remember { mutableStateOf(false) }
    val r = c.radius
    val small = 6.dp
    val shape = if (mine) RoundedCornerShape(r, if (row.first) r else small, if (row.last) r else small, r)
    else RoundedCornerShape(if (row.first) r else small, r, r, if (row.last) r else small)
    val fg = if (mine) c.ownBubbleText else c.otherBubbleText
    Row(Modifier.fillMaxWidth().padding(top = if (row.first) 8.dp else 2.dp), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Bottom) {
        if (!mine) {
            Box(Modifier.width(40.dp)) { if (row.last) ChatAvatar(m.sender, name = m.name, size = 32.dp) }
        }
        Column(Modifier.widthIn(max = 300.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            if (showName && row.first && !mine) Text(m.name ?: ui.displayName(m.sender.orEmpty()), Modifier.padding(start = 4.dp, bottom = 2.dp), color = c.mutedText, fontSize = 12.sp)
            Box {
                Column(
                    Modifier.clip(shape)
                        .then(if (deleted) Modifier.border(1.dp, c.border, shape) else Modifier.background(if (mine) c.ownBubble else c.otherBubble))
                        .combinedClickable(enabled = !deleted, onClick = {}, onLongClick = { menu = true }, onLongClickLabel = s.react)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("message-${m.seq}"),
                ) {
                    if (!deleted) m.forwarded?.let { f ->
                        Text("↪ " + s.forwardedFrom.replace("{name}", f.name ?: ui.displayName(f.sender.orEmpty())), Modifier.padding(bottom = 2.dp), color = if (mine) Color.White.copy(alpha = 0.75f) else c.mutedText, fontSize = 12.sp, fontStyle = FontStyle.Italic)
                    }
                    if (!deleted) m.replyTo?.let { QuoteBlock(it, mine) }
                    m.attachments.forEach { a ->
                        if (a.contentType.startsWith("image/") && a.url != null) {
                            AsyncImage(a.url, a.name, Modifier.size(220.dp, 160.dp).clip(RoundedCornerShape(12.dp)).clickable { open(a) }.padding(bottom = 4.dp), contentScale = ContentScale.Crop)
                        } else {
                            Text("📎 ${a.name}", Modifier.padding(bottom = 4.dp).border(1.dp, if (mine) Color.White.copy(alpha = 0.35f) else c.border, RoundedCornerShape(10.dp)).clickable { open(a) }.padding(horizontal = 10.dp, vertical = 8.dp), color = fg, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    val text = if (deleted) s.deleted else m.textIn(language)
                    if (text.isNotEmpty()) Text(text, color = if (deleted) c.mutedText else fg, fontSize = c.fontSize, fontStyle = if (deleted) FontStyle.Italic else FontStyle.Normal)
                    if (!deleted) m.links.firstOrNull()?.let { LinkCard(it, mine) }
                    val translated = !deleted && language != null && m.translations[language] != null && m.language != language
                    Text(
                        listOfNotNull(if (m.isPinned && !deleted) "📌" else null, if (translated) s.translate else null, if (m.isEdited && !deleted) s.edited else null, clockTime(m.createdAt)).joinToString(" · "),
                        Modifier.align(Alignment.End).padding(top = 2.dp), color = if (mine && !deleted) Color.White.copy(alpha = 0.75f) else c.mutedText, fontSize = 11.sp,
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        reactions.forEach { e ->
                            Text(e, Modifier.clip(CircleShape).clickable { menu = false; onReact(e) }.padding(6.dp).semantics { contentDescription = "${s.react} $e" }, fontSize = 24.sp)
                        }
                    }
                    HorizontalDivider(color = c.border)
                    actions.forEach { (label, act) ->
                        DropdownMenuItem(text = { Text(label, color = if (label == s.delete) c.danger else Color.Unspecified) }, onClick = { menu = false; act() })
                    }
                }
            }
            val shown = m.reactions.filterValues { it.isNotEmpty() }
            if (shown.isNotEmpty()) {
                Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    shown.forEach { (emoji, users) ->
                        val mineReacted = me in users
                        Text(
                            "$emoji ${users.size}",
                            Modifier.clip(RoundedCornerShape(12.dp)).background(if (mineReacted) c.accent.copy(alpha = 0.13f) else c.surface)
                                .border(1.dp, if (mineReacted) c.accent else c.border, RoundedCornerShape(12.dp)).clickable { onReact(emoji) }.padding(horizontal = 8.dp, vertical = 2.dp),
                            color = c.text, fontSize = 13.sp,
                        )
                    }
                }
            }
            if (seen) Text(s.seen, Modifier.padding(top = 2.dp), color = c.mutedText, fontSize = 12.sp)
        }
    }
}

@Composable
private fun QuoteBlock(q: Quote, mine: Boolean) {
    val ui = chatUi
    val c = ui.colors
    val s = ui.strings
    val line = if (mine) Color.White.copy(alpha = 0.6f) else c.accent
    val fg = if (mine) c.ownBubbleText else c.otherBubbleText
    Row(Modifier.padding(bottom = 4.dp).clip(RoundedCornerShape(8.dp)).background(if (mine) Color.White.copy(alpha = 0.15f) else c.surface).testTag("quote-${q.seq}")) {
        Box(Modifier.width(3.dp).heightIn(min = 36.dp).background(line))
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            if (q.deleted) {
                Text(s.quoteDeleted, color = fg.copy(alpha = 0.7f), fontSize = 12.sp, fontStyle = FontStyle.Italic)
            } else {
                Text(q.name ?: ui.displayName(q.sender.orEmpty()), color = if (mine) fg else c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(q.text.ifEmpty { q.attachment?.let { "📎 $it" }.orEmpty() }, color = fg.copy(alpha = 0.85f), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun LinkCard(l: LinkPreview, mine: Boolean) {
    val c = chatUi.colors
    val uri = LocalUriHandler.current
    val fg = if (mine) c.ownBubbleText else c.otherBubbleText
    Column(
        Modifier.padding(top = 6.dp).widthIn(max = 260.dp).clip(RoundedCornerShape(10.dp)).background(if (mine) Color.White.copy(alpha = 0.15f) else c.surface)
            .clickable { runCatching { uri.openUri(l.url) } }.testTag("link-card"),
    ) {
        if (l.image != null) AsyncImage(l.image, null, Modifier.fillMaxWidth().heightIn(max = 130.dp), contentScale = ContentScale.Crop)
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            l.site?.let { Text(it, color = fg.copy(alpha = 0.7f), fontSize = 11.sp, maxLines = 1) }
            Text(l.title ?: l.url, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            l.description?.let { Text(it, color = fg.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/**
 * Searches one conversation's messages (whole words, as the server matches
 * them). [onSelect] gets the tapped result, e.g. to scroll to it.
 */
@Composable
fun MessageSearch(client: ChatClient, conversationId: String, modifier: Modifier = Modifier, onSelect: (Message) -> Unit = {}) {
    val ui = chatUi
    val c = ui.colors
    val s = ui.strings
    var q by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<Message>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val run: () -> Unit = {
        val v = q.trim()
        if (v.isEmpty()) hits = null else {
            busy = true
            scope.launch {
                hits = runCatching { client.search(conversationId, v).messages }.getOrDefault(emptyList())
                busy = false
            }
        }
    }
    Column(modifier.fillMaxSize().background(c.background)) {
        BasicTextField(
            value = q, onValueChange = { q = it }, singleLine = true,
            textStyle = TextStyle(color = c.text, fontSize = c.fontSize), cursorBrush = SolidColor(c.accent),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { run() }),
            modifier = Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(20.dp)).background(c.surface)
                .padding(horizontal = 14.dp, vertical = 10.dp).semantics { contentDescription = s.search }.testTag("chat-search"),
            decorationBox = { inner -> if (q.isEmpty()) Text(s.searchPlaceholder, color = c.mutedText, fontSize = c.fontSize); inner() },
        )
        if (busy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally), color = c.accent)
        if (hits?.isEmpty() == true) Text(s.noResults, Modifier.fillMaxWidth().padding(16.dp), color = c.mutedText, textAlign = TextAlign.Center)
        LazyColumn(Modifier.fillMaxSize()) {
            items(hits.orEmpty(), key = { it.seq }) { m ->
                Column(Modifier.fillMaxWidth().clickable { onSelect(m) }.padding(horizontal = 16.dp, vertical = 10.dp).testTag("search-${m.seq}")) {
                    Row {
                        Text(m.name ?: ui.displayName(m.sender.orEmpty()), Modifier.weight(1f), color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(clockTime(m.createdAt), color = c.mutedText, fontSize = 12.sp)
                    }
                    Text(m.text, color = c.mutedText, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider(color = c.border, thickness = 0.5.dp)
            }
        }
    }
}

private fun readPicked(context: Context, uri: Uri): Triple<String, String, ByteArray> {
    val resolver = context.contentResolver
    var name = "file"
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
        if (cur.moveToFirst()) cur.getString(0)?.let { name = it }
    }
    val type = resolver.getType(uri) ?: "application/octet-stream"
    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
    return Triple(name, type, bytes)
}
