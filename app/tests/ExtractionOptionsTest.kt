import com.local.pickup.ExtractionOptions
import com.local.pickup.SmsParser
import com.local.pickup.ImageParcelParser

fun main() {
    val plain = "包裹到了，凭【字段：取件码】领取。"
    val fixed = com.local.pickup.SmsRule(plain, "校园配送")
    check(com.local.pickup.SmsRule.read(fixed.json())!!.match("包裹到了，凭A7-3985领取。")!!.carrier == "校园配送")
    check(fixed.match("其他短信，凭A7-3985领取。") == null)
    val tagged = "【字段：快递商】" + plain
    val incoming = "南门驿站包裹到了，凭1234领取。"
    check(com.local.pickup.SmsRule.read(tagged)!!.match(incoming)!!.carrier == "南门驿站")
    check(com.local.pickup.SmsRule(tagged, "自定义速运").match(incoming)!!.carrier == "自定义速运")
    val pattern = com.local.pickup.SmsTemplate.compile("订单【字段：忽略】 / 【字段：快递商】已到【字段：地址】，凭【字段：取件码】领取。")
    val next = pattern.match("订单2026 / 蓝鸟已到南门，凭A2-125领取。")!!
    check(next.code == "A2-125" && next.station == "南门" && next.carrier == "蓝鸟")
    check(pattern.match("其他通知，凭A2-125领取。") == null)
    check(pattern.match("订单1 / 蓝鸟已到南门，凭!领取。") == null)
    check(runCatching { com.local.pickup.SmsTemplate.compile("【字段：快递商】【字段：取件码】领取") }.isFailure)
    val companies = mapOf("校园配送" to "蓝鸟、北区配送")
    check(SmsParser.parse("【蓝鸟】快递取件码：8-2066", companies).single().carrier == "校园配送")
    val cards = "快递公司：蓝鸟\n取件码：8-2066\n\n快递公司：中通快递\n取件码：8-2067"
    val preview = com.local.pickup.ImageParcelText.preview(cards, companies)
    check(ImageParcelParser.parse(preview, companies).parcels.map { it.carrier } == listOf("校园配送", "中通快递"))
    val sms = SmsParser.parse("【中通快递】包裹已到达南门驿站，取件码：8-2066。").single()
    val image = ImageParcelParser.parse("取件码：8-2066\n快递公司：中通快递\n驿站名称：南门驿站\n取件地址：大学路123号").parcels.single()
    for (result in listOf(sms, image)) {
        check(result.station.isNotBlank())
        for (carrier in listOf(false, true)) for (station in listOf(false, true)) {
            val filtered = ExtractionOptions(carrier, station).apply(result)
            check(filtered.code == result.code)
            check(filtered.carrier == if (carrier) result.carrier else "其他")
            check(filtered.station == if (station) result.station else "")
        }
        check(ExtractionOptions().apply(result).station.isEmpty())
    }
    val longAddress = "南门驿站".repeat(30)
    check(ExtractionOptions.widgetMetadata("中通快递", longAddress, false) == "中通快递")
    check(ExtractionOptions.widgetMetadata("中通快递", longAddress, true) == "中通快递 · $longAddress")
    check(ExtractionOptions.widgetMetadata("其他", longAddress, false) == "待取包裹")
    check(ExtractionOptions.widgetMetadata("其他", longAddress, true) == longAddress)
    check(ExtractionOptions.widgetMetadata("中通快递", "中通快递", true) == "中通快递")
    println("Extraction options: SMS/image field combinations and widget metadata passed")
}
