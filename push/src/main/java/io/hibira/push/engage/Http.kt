package io.hibira.push.engage

import io.hibira.push.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Small JSON requests for the engagement endpoints, off the main thread. */
internal object Http {
  val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
    Thread(r, "hibira-push-engage").apply { isDaemon = true }
  }

  /** Sends a request and returns the status and body; throws on network errors. */
  fun request(method: String, url: String, body: JSONObject? = null): Pair<Int, String> {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
      conn.requestMethod = method
      conn.connectTimeout = 10_000
      conn.readTimeout = 15_000
      conn.setRequestProperty("Accept", "application/json")
      conn.setRequestProperty("x-hibira-library", "hibira-push-android ${BuildConfig.VERSION_NAME}")
      if (body != null) {
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
      }
      val code = conn.responseCode
      val stream = if (code in 200..299) conn.inputStream else conn.errorStream
      val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
      return code to text
    } finally {
      conn.disconnect()
    }
  }
}
