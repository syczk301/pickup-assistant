package com.local.pickup

import android.content.Context
import java.net.URL
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

object UsageStats {
    const val ENABLED = "usage_enabled"
    private const val LAST = "usage_day"
    private const val ID = "usage_install"
    private val busy = AtomicBoolean()
    private fun day() = LocalDate.now(ZoneOffset.ofHours(8)).toString()

    fun report(context: Context) {
        val app = context.applicationContext
        val endpoint = app.getString(R.string.usage_endpoint)
        if (!endpoint.startsWith("https://")) return
        val prefs = Store.prefs(app)
        if (!prefs.getBoolean(ENABLED, false) || prefs.getString(LAST, "") == day()) return
        if (!busy.compareAndSet(false, true)) return
        kotlin.concurrent.thread(name = "usage-report") {
            try {
                val id = prefs.getString(ID, null) ?: UUID.randomUUID().toString().replace("-", "").also {
                    if (!prefs.edit().putString(ID, it).commit()) return@thread
                }
                val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: return@thread
                val body = JSONObject().put("id", id).put("version", version).toString().toByteArray()
                val connection = URL(endpoint).openConnection() as HttpsURLConnection
                try {
                    connection.requestMethod = "POST"
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 5000
                    connection.readTimeout = 5000
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.setRequestProperty("User-Agent", "Pickup")
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(body.size)
                    if (!prefs.getBoolean(ENABLED, false)) return@thread
                    connection.outputStream.use { it.write(body) }
                    if (connection.responseCode == 204) prefs.edit().putString(LAST, day()).apply()
                } finally {
                    connection.disconnect()
                }
            } catch (_: java.io.IOException) {
                // Retry on a later foreground visit.
            } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                return@thread
            } finally {
                busy.set(false)
            }
        }
    }
}
