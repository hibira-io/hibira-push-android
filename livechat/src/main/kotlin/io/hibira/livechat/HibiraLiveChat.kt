package io.hibira.livechat

import android.content.Context
import android.content.Intent
import java.util.concurrent.CopyOnWriteArrayList

/** Opens the chat and passes its events to the app. */
object HibiraLiveChat {
    private val listeners = CopyOnWriteArrayList<(LiveChatEvent) -> Unit>()

    /** Opens the chat full screen. */
    @JvmStatic
    fun open(context: Context, options: LiveChatOptions) {
        val i = Intent(context, LiveChatActivity::class.java).putExtra(LiveChatActivity.EXTRA_OPTIONS, options)
        if (context !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
    }

    /** Gets each [LiveChatEvent] on the main thread; returns a function that stops it. */
    @JvmStatic
    fun addListener(listener: (LiveChatEvent) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    internal fun emit(e: LiveChatEvent) = listeners.forEach { it(e) }
}
