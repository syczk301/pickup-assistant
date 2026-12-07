package com.local.pickup

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

object Store {
    data class Parcel(
        var id: String = "",
        var code: String = "",
        var carrier: String = "其他",
        var station: String = "",
        var note: String = "",
        var source: String = "",
        var created: Long = 0,
        var completed: Long = 0,
    ) {
        fun json(): JSONObject =
            JSONObject()
                .put("id", id)
                .put("code", code)
                .put("carrier", carrier)
                .put("station", station)
                .put("note", note)
                .put("source", source)
                .put("created", created)
                .put("completed", completed)

        companion object {
            fun from(j: JSONObject): Parcel {
                val p =
                    Parcel(
                        j.getString("id"),
                        j.getString("code"),
                        j.optString("carrier", "其他"),
                        j.optString("station"),
                        j.optString("note"),
                        j.optString("source", "导入"),
                        j.getLong("created"),
                        j.optLong("completed"),
                    )
                if (
                    !SmsParser.valid(p.code) ||
                        p.id.length > 100 ||
                        p.created < 0 ||
                        p.completed < 0
                )
                    throw JSONException("无效记录")
                return p
            }
        }
    }

    fun prefs(c: Context): SharedPreferences =
        c.getSharedPreferences("pickup", Context.MODE_PRIVATE)

    fun extractionOptions(c: Context) = ExtractionOptions(
        prefs(c).getBoolean("extract_carrier", true),
        prefs(c).getBoolean("extract_station", false),
    )

    fun customCarriers(c: Context): Map<String, String> = prefs(c).all.entries
        .filter { it.key.startsWith("carrier_keywords_") && it.value is String }
        .associate { it.key.removePrefix("carrier_keywords_") to it.value as String }

    fun companies(c: Context) = (SmsParser.CARRIERS.dropLast(1) + customCarriers(c).keys.sorted() + "其他").toTypedArray()

    fun smsTemplates(c: Context): List<String> {
        val raw = prefs(c).all["sms_templates"] as? String ?: return emptyList()
        val json = try {
            JSONArray(raw)
        } catch (_: JSONException) {
            return emptyList()
        }
        return List(json.length()) { json.opt(it) }.filterIsInstance<String>()
    }

    fun saveTemplates(c: Context, templates: List<String>) {
        val preferences = prefs(c)
        val editor = preferences.edit()
        val previous = preferences.all["sms_templates"]
        if (previous != null && !preferences.contains("sms_templates_recovery")) {
            val damaged = try {
                previous !is String || JSONArray(previous).length() != smsTemplates(c).size
            } catch (_: JSONException) { true }
            if (damaged) editor.putString("sms_templates_recovery", previous.toString())
        }
        editor.putString("sms_templates", JSONArray(templates).toString()).apply()
    }

    fun matchTemplate(c: Context, text: String): SmsParser.Result? =
        smsTemplates(c).firstNotNullOfOrNull { source ->
            // Keep invalid templates editable, but skip them during automatic recognition.
            try { SmsTemplate.compile(source).match(text) }
            catch (_: IllegalArgumentException) { null }
        }

    fun carrierOptions(c: Context, company: String): ExtractionOptions? {
        val rule = prefs(c).all["carrier_rule_$company"] as? String ?: return extractionOptions(c)
        return if (rule == "skip") null else ExtractionOptions("carrier" in rule, "station" in rule)
    }

    fun extract(c: Context, candidates: List<SmsParser.Result>) = candidates.mapNotNull { candidate ->
        carrierOptions(c, candidate.carrier)?.apply(candidate)
    }

    @Synchronized
    fun load(c: Context): MutableList<Parcel> {
        try {
            val j = JSONArray(prefs(c).getString("parcels", "[]"))
            return MutableList(j.length()) { Parcel.from(j.getJSONObject(it)) }
        } catch (e: JSONException) {
            throw IllegalStateException("本地取件记录损坏，请保留数据后恢复备份", e)
        }
    }

    @Synchronized
    fun save(c: Context, parcels: List<Parcel>) {
        val json = JSONArray().apply { parcels.forEach { put(it.json()) } }
        check(prefs(c).edit().putString("parcels", json.toString()).commit()) { "保存失败，存储空间可能不足" }
        PickupWidget.refresh(c)
    }

    fun make(code: String, carrier: String, station: String, note: String, source: String) =
        Parcel(
            UUID.randomUUID().toString(),
            code,
            carrier,
            station,
            note,
            source,
            System.currentTimeMillis(),
        )

    /** Validate the whole reviewed batch before writing; skip pending duplicates. */
    @Synchronized
    fun addReviewed(c: Context, candidates: List<Parcel>): Int {
        require(candidates.all { SmsParser.valid(it.code) }) { "请核对所有取件码后再保存" }
        val parcels = load(c)
        var added = 0
        for (candidate in candidates) {
            if (parcels.none { it.completed == 0L && it.code.equals(candidate.code, true) && it.carrier == candidate.carrier }) {
                parcels.add(candidate)
                added++
            }
        }
        if (added > 0) save(c, parcels)
        return added
    }

    @Synchronized
    fun ingest(c: Context, text: String, time: Long): Int {
        val parcels = load(c)
        var added = 0
        val results = matchTemplate(c, text)?.let { listOf(it) } ?: extract(c, SmsParser.parse(text, customCarriers(c)))
        for (r in results) {
            val duplicate =
                parcels.any {
                    it.code.equals(r.code, true) &&
                        it.carrier == r.carrier &&
                        (it.completed == 0L || kotlin.math.abs(it.created - time) < 86400000L)
                }
            if (!duplicate) {
                parcels.add(
                    make(r.code, r.carrier, r.station, text, "短信识别").apply { created = time }
                )
                added++
            }
        }
        if (added > 0) save(c, parcels)
        return added
    }

    fun pending(c: Context) = load(c).count { it.completed == 0L }
}
