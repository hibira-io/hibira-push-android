package io.hibira.push.engage

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import io.hibira.push.internal.InstanceDeviceStateStore
import io.hibira.push.internal.SDKConfiguration
import io.hibira.push.logging.Logger
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/**
 * Device data for segments: tags, and a session report each time the app
 * comes to the foreground after 30 minutes or more away (last active,
 * session count, language and app version). Hibira extensions to the
 * Beams device API.
 */
internal object Engage {
  private val log = Logger.get(this::class)
  const val SESSION_GAP_MS = 30 * 60 * 1000L
  private val listeners = mutableListOf<(Context, String, Boolean) -> Unit>()
  private val installed = mutableSetOf<String>()
  private var backgroundAt = 0L
  private var sessionStarted = false

  fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

  fun endpoint(context: Context) = SDKConfiguration(context).endpoint

  fun deviceId(context: Context, instanceId: String): String? =
    InstanceDeviceStateStore.obtain(instanceId, context.applicationContext).deviceId

  fun locale(): String = Locale.getDefault().toLanguageTag()

  fun appVersion(context: Context): String? = try {
    val pm = context.packageManager
    val info = if (Build.VERSION.SDK_INT >= 33) {
      pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
      @Suppress("DEPRECATION") pm.getPackageInfo(context.packageName, 0)
    }
    info.versionName
  } catch (_: Exception) {
    null
  }

  /**
   * Starts session tracking for an instance (idempotent). listener is
   * called on the main thread at each new session, with isNewSession true,
   * and at each return to the foreground within a session with false.
   */
  fun install(context: Context, instanceId: String, listener: ((Context, String, Boolean) -> Unit)? = null) {
    val app = context.applicationContext ?: context
    Handler(Looper.getMainLooper()).post {
      if (listener != null) synchronized(listeners) { listeners.add(listener) }
      if (!installed.add(instanceId)) {
        // Already tracking: a listener added late still gets this session.
        if (listener != null && sessionStarted) listener(app, instanceId, true)
        return@post
      }
      val lifecycle = ProcessLifecycleOwner.get().lifecycle
      lifecycle.addObserver(LifecycleEventObserver { _, event ->
        when (event) {
          Lifecycle.Event.ON_START -> {
            val now = System.currentTimeMillis()
            val isNew = !sessionStarted || now - backgroundAt >= SESSION_GAP_MS
            sessionStarted = true
            if (isNew) reportSession(app, instanceId)
            synchronized(listeners) { listeners.toList() }.forEach { it(app, instanceId, isNew) }
          }
          Lifecycle.Event.ON_STOP -> backgroundAt = System.currentTimeMillis()
          else -> {}
        }
      })
    }
  }

  fun reportSession(context: Context, instanceId: String) {
    val device = deviceId(context, instanceId) ?: return
    val body = JSONObject()
      .put("event", "session")
      .put("deviceId", device)
      .put("locale", locale())
    appVersion(context)?.let { body.put("appVersion", it) }
    report(context, instanceId, body)
  }

  private val eventName = Regex("^[A-Za-z0-9_.:\\-]{1,64}$")

  /** Whether name can name a journey event. */
  fun validEventName(name: String) = eventName.matches(name)

  /** The report body for a journey event. */
  fun trackBody(device: String, name: String): JSONObject =
    JSONObject().put("event", "track").put("name", name).put("deviceId", device)

  /** Reports an event that can start a journey; false when not registered yet. */
  fun track(context: Context, instanceId: String, name: String): Boolean {
    require(validEventName(name)) { "Event names are 1 to 64 letters, digits, _ . : or -" }
    val device = deviceId(context, instanceId) ?: return false
    report(context, instanceId, trackBody(device, name))
    return true
  }

  fun report(context: Context, instanceId: String, body: JSONObject) {
    val url = "${endpoint(context)}/reporting_api/v2/instances/${enc(instanceId)}/events"
    Http.executor.execute {
      try {
        Http.request("POST", url, body)
      } catch (e: Exception) {
        log.w("Hibira Push: report failed", e)
      }
    }
  }

  /** Sets tags on the device: null values delete the key. */
  fun setTags(context: Context, instanceId: String, tags: Map<String, String?>, done: ((Exception?) -> Unit)?) {
    val device = deviceId(context, instanceId)
    if (device == null) {
      done?.invoke(IllegalStateException("The device is not registered yet: call PushNotifications.start first"))
      return
    }
    val obj = JSONObject()
    tags.forEach { (k, v) -> obj.put(k, v ?: JSONObject.NULL) }
    val url = "${endpoint(context)}/device_api/v1/instances/${enc(instanceId)}/devices/fcm/${enc(device)}/tags"
    Http.executor.execute {
      val err = try {
        val (code, text) = Http.request("PUT", url, JSONObject().put("tags", obj))
        if (code in 200..299) null else IllegalArgumentException("setTags failed ($code): $text")
      } catch (e: Exception) {
        e
      }
      if (done != null) Handler(Looper.getMainLooper()).post { done(err) }
    }
  }
}
