import com.local.pickup.PickupLive
import com.local.pickup.Store

fun main() {
    val a = Store.Parcel(id = "a", code = "A7-7-3985")
    val b = Store.Parcel(id = "b", code = "7249")
    val rows = listOf(Store.Parcel(id = "empty"), a, b, b.copy(id = "done", completed = 1))
    check(PickupLive.select(rows, "", false) == (a to 2))
    check(PickupLive.select(rows, "b", false) == (b to 2))
    check(PickupLive.select(rows, "b", true) == (a to 2))
    check(PickupLive.select(rows, "a", true) == (b to 2))
    check(PickupLive.select(rows.drop(2), "a", false) == (b to 1))
    check(PickupLive.select(rows + b.copy(id = "new", created = 2), "", false)?.first?.id == "new")
    a.code = "123456"
    check(PickupLive.select(rows, "a", false)?.first?.code == "123456")
    a.completed = 1
    check(PickupLive.select(rows, "a", false) == (b to 1))
    b.completed = 1
    check(PickupLive.select(rows, "b", false) == null)
    println("PASS: live pickup selection, rotation, edits, removal and completion")
}
