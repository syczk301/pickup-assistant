package com.local.pickup

import org.json.JSONObject

data class SmsRule(val source: String, val fixedCarrier: String = "") {
    fun match(text: String): SmsParser.Result? {
        val result = SmsTemplate.compile(source).match(text) ?: return null
        return if (fixedCarrier.isBlank()) result else result.copy(carrier = fixedCarrier)
    }

    fun json() = JSONObject().put("source", source).put("fixedCarrier", fixedCarrier)

    companion object {
        fun read(value: Any?): SmsRule? = when (value) {
            is String -> SmsRule(value)
            is JSONObject -> (value.opt("source") as? String)?.let {
                SmsRule(it, (value.opt("fixedCarrier") as? String).orEmpty().trim())
            }
            else -> null
        }
    }
}

/** Literal text anchors each variable in a whole-message template. */
class SmsTemplate private constructor(private val literals: List<String>, private val fields: List<String>) {
    fun match(message: String): SmsParser.Result? {
        val text = message.trim()
        if (!text.startsWith(literals.first())) return null
        var pos = literals.first().length
        val values = mutableMapOf<String, String>()
        for ((i, field) in fields.withIndex()) {
            val next = literals[i + 1]
            val end = if (i == fields.lastIndex) {
                if (!text.endsWith(next)) return null
                text.length - next.length
            } else text.indexOf(next, pos)
            if (end < pos) return null
            val value = text.substring(pos, end).trim()
            if (field != "忽略") values[field] = value
            pos = end + next.length
        }
        val code = values["取件码"] ?: return null
        if (!SmsParser.valid(code)) return null
        return SmsParser.Result(code, values["快递商"].orEmpty().ifBlank { "其他" }, values["地址"].orEmpty())
    }

    companion object {
        val labels = listOf("取件码", "快递商", "地址", "忽略")
        private val token = Regex("【字段：(取件码|快递商|地址|忽略)】")

        fun compile(source: String): SmsTemplate {
            val text = source.trim()
            val fields = mutableListOf<String>()
            val literals = mutableListOf<String>()
            var pos = 0
            for (m in token.findAll(text)) {
                val literal = text.substring(pos, m.range.first)
                require(fields.isEmpty() || literal.isNotEmpty()) { "两个字段之间需要保留固定文字或标点" }
                val field = m.groupValues[1]
                require(field == "忽略" || field !in fields) { "同一个提取字段只能标一次" }
                literals.add(literal)
                fields.add(field)
                pos = m.range.last + 1
            }
            literals.add(text.substring(pos))
            require("取件码" in fields) { "请先标出取件码" }
            require(literals.any { it.isNotBlank() }) { "请保留一些固定文字，用来识别这种短信" }
            return SmsTemplate(literals, fields)
        }
    }
}
