package io.hibira.push.engage

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import io.hibira.push.internal.AppActivityLifecycleCallbacks
import io.hibira.push.logging.Logger
import org.json.JSONObject

/** Handles a button yourself; return true to skip the default action. */
fun interface InAppActionHandler {
  fun onAction(message: InAppMessage, button: InAppButton): Boolean
}

/** Called when a message appears. */
fun interface InAppShowListener {
  fun onShow(message: InAppMessage)
}

/**
 * In-app messages made in the Hibira portal or API, shown inside the app.
 *
 * ```
 * HibiraInApp.start(context, "YOUR_INSTANCE_ID")
 * HibiraInApp.trigger("checkout")
 * ```
 *
 * Messages load at each app session (after 30 minutes away) and those set to
 * "When the app opens" show then; event messages show on trigger(name). One
 * message per trigger, the highest priority that may show; frequency is kept
 * on the device. Before the device is registered for push, only messages for
 * every device are shown.
 */
object HibiraInApp {
  private val log = Logger.get(this::class)
  private val main = Handler(Looper.getMainLooper())
  private var appContext: Context? = null
  private var instanceId: String? = null
  private var messages: List<InAppMessage> = emptyList()
  private var loaded = false
  private val pendingTriggers = mutableListOf<String>()
  private val session = mutableSetOf<String>()
  private var current: InAppView? = null
  private val queue = ArrayDeque<InAppMessage>()

  @JvmStatic var style: InAppStyle = InAppStyle()
  @JvmStatic var actionHandler: InAppActionHandler? = null
  @JvmStatic var showListener: InAppShowListener? = null
  /** Language for translated messages when there is no registered device; defaults to the system's. */
  @JvmStatic var locale: String? = null

  /** Starts in-app messages for an instance. Call once, for example in Application.onCreate. */
  @JvmStatic
  fun start(context: Context, instanceId: String) {
    val app = context.applicationContext ?: context
    this.appContext = app
    this.instanceId = instanceId
    Engage.install(app, instanceId) { ctx, inst, isNew ->
      if (isNew) {
        session.clear()
        load(ctx, inst) { fire { it.triggerType == "session_start" } }
      }
    }
  }

  /** Shows the messages set to trigger(event). */
  @JvmStatic
  fun trigger(event: String) {
    main.post {
      if (!loaded) {
        pendingTriggers.add(event)
        return@post
      }
      fire { it.triggerType == "event" && it.triggerEvent == event }
    }
  }

  /** Removes the message on screen and forgets queued ones. */
  @JvmStatic
  fun stop() {
    main.post {
      queue.clear()
      current?.dismissSilently()
      current = null
    }
  }

  /** Forgets which messages this device has seen. */
  @JvmStatic
  fun resetFrequency(context: Context) {
    val inst = instanceId ?: return
    prefs(context, inst).edit().clear().apply()
    session.clear()
  }

  /** The messages loaded for this session. */
  @JvmStatic
  fun messages(): List<InAppMessage> = messages

  private fun load(context: Context, inst: String, then: () -> Unit) {
    val endpoint = Engage.endpoint(context)
    val device = Engage.deviceId(context, inst)
    val url = if (device != null) {
      "$endpoint/device_api/v1/instances/${Engage.enc(inst)}/devices/fcm/${Engage.enc(device)}/in-app"
    } else {
      "$endpoint/device_api/v1/instances/${Engage.enc(inst)}/in-app?locale=${Engage.enc(locale ?: Engage.locale())}"
    }
    Http.executor.execute {
      val list = try {
        val (code, text) = Http.request("GET", url)
        if (code in 200..299) InAppMessage.parseList(text) else emptyList()
      } catch (e: Exception) {
        log.w("Hibira Push: could not load in-app messages", e)
        emptyList()
      }
      main.post {
        messages = list
        loaded = true
        then()
        val pending = pendingTriggers.toList()
        pendingTriggers.clear()
        pending.forEach { e -> fire { it.triggerType == "event" && it.triggerEvent == e } }
      }
    }
  }

  private fun fire(match: (InAppMessage) -> Boolean) {
    val ctx = appContext ?: return
    val inst = instanceId ?: return
    val m = InAppRules.pick(messages, match, { readShown(ctx, inst, it) }, session, System.currentTimeMillis()) ?: return
    main.postDelayed({ enqueue(m) }, m.delaySeconds * 1000L)
  }

  private fun enqueue(m: InAppMessage) {
    if (current != null) {
      if (queue.none { it.id == m.id }) queue.addLast(m)
      return
    }
    show(m, 0)
  }

  private fun show(m: InAppMessage, attempt: Int) {
    val ctx = appContext ?: return
    val inst = instanceId ?: return
    if (!InAppRules.eligible(m, readShown(ctx, inst, m.id), m.id in session, System.currentTimeMillis())) return next()
    val activity: Activity? = AppActivityLifecycleCallbacks.currentActivity?.get()
    if (activity == null || activity.isFinishing) {
      // Between activities: try again shortly.
      if (attempt < 10) main.postDelayed({ show(m, attempt + 1) }, 300)
      return
    }
    val view = InAppView(activity, m, style,
      onButton = { b -> closed(m, b) },
      onDismiss = { closed(m, null) })
    current = view
    try {
      view.show()
    } catch (e: Exception) {
      log.w("Hibira Push: could not show an in-app message", e)
      current = null
      return next()
    }
    recordShown(ctx, inst, m.id)
    session.add(m.id)
    report(ctx, inst, "iam_impression", m.id, null)
    showListener?.onShow(m)
  }

  private fun closed(m: InAppMessage, b: InAppButton?) {
    val ctx = appContext ?: return
    val inst = instanceId ?: return
    current = null
    if (b == null || b.action == "dismiss") {
      report(ctx, inst, "iam_dismiss", m.id, b?.id)
    } else {
      report(ctx, inst, "iam_click", m.id, b.id)
      act(ctx, inst, m, b)
    }
    next()
  }

  private fun next() {
    queue.removeFirstOrNull()?.let { show(it, 0) }
  }

  private fun act(ctx: Context, inst: String, m: InAppMessage, b: InAppButton) {
    if (actionHandler?.onAction(m, b) == true) return
    when (b.action) {
      "url", "deeplink" -> {
        val ok = if (b.action == "url") b.url?.startsWith("https://") == true else InAppRules.safeDeepLink(b.url)
        if (!ok) return
        val activity = AppActivityLifecycleCallbacks.currentActivity?.get()
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(b.url))
        try {
          if (activity != null) activity.startActivity(intent)
          else ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
          log.w("Hibira Push: no app opens ${b.url}", e)
        }
      }
      "tag" -> b.tagKey?.let { Engage.setTags(ctx, inst, mapOf(it to (b.tagValue ?: "")), null) }
    }
  }

  private fun report(ctx: Context, inst: String, event: String, messageId: String, buttonId: String?) {
    val body = JSONObject().put("event", event).put("messageId", messageId)
    if (buttonId != null) body.put("buttonId", buttonId)
    Engage.deviceId(ctx, inst)?.let { body.put("deviceId", it) }
    Engage.report(ctx, inst, body)
  }

  private fun prefs(ctx: Context, inst: String) =
    ctx.getSharedPreferences("io.hibira.push.InApp.$inst", Context.MODE_PRIVATE)

  private fun readShown(ctx: Context, inst: String, id: String): Shown? {
    val v = prefs(ctx, inst).getString(id, null) ?: return null
    val parts = v.split(',')
    return Shown(parts.getOrNull(0)?.toIntOrNull() ?: 0, parts.getOrNull(1)?.toLongOrNull() ?: 0)
  }

  private fun recordShown(ctx: Context, inst: String, id: String) {
    val c = readShown(ctx, inst, id) ?: Shown(0, 0)
    prefs(ctx, inst).edit().putString(id, "${c.count + 1},${System.currentTimeMillis()}").apply()
  }
}
