package io.hibira.chat

/** A member of a conversation and how far they have read. */
data class Member(
    val userId: String,
    val readSeq: Long,
    val role: String? = null,
) {
    companion object {
        fun fromJson(m: Map<String, Any?>) = Member(
            userId = m.str("user_id") ?: "",
            readSeq = m.long("read_seq") ?: 0,
            role = m.str("role")?.takeIf { it.isNotEmpty() },
        )
    }
}

/** A conversation of the Chat API. */
data class Conversation(
    val id: String,
    val name: String? = null,
    val metadata: Map<String, Any?> = emptyMap(),
    val members: List<Member> = emptyList(),
    val lastSeq: Long = 0,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    /** In conversation lists: the messages after the user's read_seq that are not system messages. */
    val unread: Long? = null,
    /** In lists asked with previews: the newest message the user may see. */
    val lastMessage: Message? = null,
    /** The whole object as the API sent it. */
    val raw: Map<String, Any?> = emptyMap(),
) {
    /** How far [userId] has read, or 0. */
    fun readSeq(userId: String): Long = members.firstOrNull { it.userId == userId }?.readSeq ?: 0

    companion object {
        fun fromJson(m: Map<String, Any?>) = Conversation(
            id = m.str("id") ?: "",
            name = m.str("name")?.takeIf { it.isNotEmpty() },
            metadata = m["metadata"].asMap(),
            members = m["members"].asList().map { Member.fromJson(it.asMap()) },
            lastSeq = m.long("last_seq") ?: 0,
            createdAt = m.str("created_at"),
            updatedAt = m.str("updated_at"),
            unread = m.long("unread"),
            lastMessage = m["last_message"].asMap().takeIf { it.isNotEmpty() }?.let { Message.fromJson(it) },
            raw = m,
        )
    }
}

/** A file attached to a message. [url] downloads it for an hour. */
data class Attachment(
    val id: String,
    val name: String,
    val contentType: String,
    val size: Long = 0,
    val url: String? = null,
) {
    internal fun toJson(): Map<String, Any?> = mapOf("id" to id, "name" to name, "content_type" to contentType)

    companion object {
        fun fromJson(m: Map<String, Any?>) = Attachment(
            id = m.str("id") ?: "",
            name = m.str("name") ?: "",
            contentType = m.str("content_type") ?: "application/octet-stream",
            size = m.long("size") ?: 0,
            url = m.str("url"),
        )
    }
}

/** A stored message. A changed message keeps its [seq]. */
data class Message(
    val id: String,
    val seq: Long,
    /** The sender's user ID; null for system messages. */
    val sender: String? = null,
    val name: String? = null,
    /** "text", or "system" for messages your server posts about the conversation. */
    val kind: String = "text",
    val text: String = "",
    val metadata: Map<String, Any?> = emptyMap(),
    val createdAt: String? = null,
    val editedAt: String? = null,
    val deletedAt: String? = null,
    /** Each emoji and the members who reacted, in order. */
    val reactions: Map<String, List<String>> = emptyMap(),
    val attachments: List<Attachment> = emptyList(),
    /** The roles this message is limited to (internal notes), if any. */
    val visibleTo: List<String> = emptyList(),
    /** The language [text] was written in, when the app sets users' languages. */
    val language: String? = null,
    /** [text] translated, by BCP 47 language tag. */
    val translations: Map<String, String> = emptyMap(),
    /** The message this one quotes, as that message is now. */
    val replyTo: Quote? = null,
    /** Members the message mentions. */
    val mentions: List<String> = emptyList(),
    /** Set while the message is pinned. */
    val pinnedAt: String? = null,
    val pinnedBy: String? = null,
    /** Set on a forwarded copy: who wrote the original. */
    val forwarded: Forwarded? = null,
    /** A preview of the first link in [text]. */
    val links: List<LinkPreview> = emptyList(),
    val raw: Map<String, Any?> = emptyMap(),
) {
    /** The text to show a reader of [lang]: its translation when there is one, else [text]. */
    fun textFor(lang: String?): String = lang?.let { translations[it] } ?: text

    val isSystem get() = kind == "system"
    val isDeleted get() = deletedAt != null
    val isEdited get() = editedAt != null
    val isPinned get() = pinnedAt != null

    companion object {
        fun fromJson(m: Map<String, Any?>) = Message(
            id = m.str("id") ?: "",
            seq = m.long("seq") ?: 0,
            sender = m.str("sender")?.takeIf { it.isNotEmpty() },
            name = m.str("name")?.takeIf { it.isNotEmpty() },
            kind = m.str("kind")?.takeIf { it.isNotEmpty() } ?: "text",
            text = m.str("text") ?: "",
            metadata = m["metadata"].asMap(),
            createdAt = m.str("created_at"),
            editedAt = m.str("edited_at")?.takeIf { it.isNotEmpty() },
            deletedAt = m.str("deleted_at")?.takeIf { it.isNotEmpty() },
            reactions = m["reactions"].asMap().mapValues { (_, v) -> v.asList().map { it.toString() } },
            attachments = m["attachments"].asList().map { Attachment.fromJson(it.asMap()) },
            visibleTo = m["visible_to"].asList().map { it.toString() },
            language = m.str("language")?.takeIf { it.isNotEmpty() },
            translations = m["translations"].asMap().mapValues { (_, v) -> v.toString() },
            replyTo = m["reply_to"].asMap().takeIf { it.isNotEmpty() }?.let { Quote.fromJson(it) },
            mentions = m["mentions"].asList().map { it.toString() },
            pinnedAt = m.str("pinned_at")?.takeIf { it.isNotEmpty() },
            pinnedBy = m.str("pinned_by")?.takeIf { it.isNotEmpty() },
            forwarded = m["forwarded"].asMap().takeIf { it.isNotEmpty() }?.let { Forwarded(it.str("sender"), it.str("name")) },
            links = m["links"].asList().map { LinkPreview.fromJson(it.asMap()) },
            raw = m,
        )
    }
}

/** The quoted message of a reply: [text] is its first 200 characters. */
data class Quote(
    val seq: Long,
    val id: String? = null,
    val sender: String? = null,
    val name: String? = null,
    val text: String = "",
    /** The first file's name, when the quoted message had files. */
    val attachment: String? = null,
    val contentType: String? = null,
    /** The quoted message was deleted. */
    val deleted: Boolean = false,
) {
    companion object {
        fun fromJson(m: Map<String, Any?>) = Quote(
            seq = m.long("seq") ?: 0,
            id = m.str("id"),
            sender = m.str("sender")?.takeIf { it.isNotEmpty() },
            name = m.str("name")?.takeIf { it.isNotEmpty() },
            text = m.str("text") ?: "",
            attachment = m.str("attachment")?.takeIf { it.isNotEmpty() },
            contentType = m.str("content_type"),
            deleted = m["deleted"] == true,
        )
    }
}

/** Who wrote the original of a forwarded message. */
data class Forwarded(val sender: String?, val name: String?)

/** A preview of a link, read by the server. [image] is https. */
data class LinkPreview(
    val url: String,
    val title: String? = null,
    val description: String? = null,
    val image: String? = null,
    val site: String? = null,
) {
    companion object {
        fun fromJson(m: Map<String, Any?>) = LinkPreview(
            url = m.str("url") ?: "",
            title = m.str("title")?.takeIf { it.isNotEmpty() },
            description = m.str("description")?.takeIf { it.isNotEmpty() },
            image = m.str("image")?.takeIf { it.isNotEmpty() },
            site = m.str("site")?.takeIf { it.isNotEmpty() },
        )
    }
}

/** A message someone reported. */
data class Report(
    val id: String,
    val conversationId: String,
    val seq: Long,
    val reportedBy: String,
    val reason: String,
    val message: Message?,
) {
    companion object {
        fun fromJson(m: Map<String, Any?>) = Report(
            id = m.str("id") ?: "",
            conversationId = m.str("conversation_id") ?: "",
            seq = m.long("seq") ?: 0,
            reportedBy = m.str("reported_by") ?: "",
            reason = m.str("reason") ?: "",
            message = (m["message"] as? Map<*, *>)?.let { Message.fromJson(it.asMap()) },
        )
    }
}

/** A page of the user's conversations, latest activity first. Pass [next] as `before` for the next page. */
data class ConversationPage(val conversations: List<Conversation>, val next: String)

/** Messages, oldest first, and the conversation's newest sequence number. */
data class MessagePage(val messages: List<Message>, val lastSeq: Long)

/** Search results, newest first. Pass [next] as `before` for more. */
data class SearchPage(val messages: List<Message>, val next: String)

/** The answer to a send: the stored message, and how many members were pushed. */
data class SendResult(val message: Message, val pushedUsers: Int?, val pushError: String?)

/** An error answered by the Chat API, with its HTTP status (0 when the request did not reach it). */
class ChatException(val status: Int, message: String, cause: Throwable? = null) : Exception(message, cause)
