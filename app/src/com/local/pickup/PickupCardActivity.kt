package com.local.pickup

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.text.TextUtils
import android.util.TypedValue
import android.view.*
import android.widget.*
import android.widget.LinearLayout.LayoutParams as LP

/** A user-opened floating activity. The system notification remains eligible for Live Updates. */
class PickupCardActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var holder: FrameLayout
    private val changes = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "parcels") lastRows = emptyList()
    }
    private var deadline = 0L
    private var shown = ""
    private var lastRows = emptyList<Store.Parcel>()
    private val sync = object : Runnable {
        override fun run() {
            val session = PickupLive.session(this@PickupCardActivity)
            if (session == null || deadline != 0L && deadline != session.second) {
                finish()
                return
            }
            deadline = session.second
            val rows = lastRows.ifEmpty { PickupLive.pending(Store.load(this@PickupCardActivity)) }
            if (rows.isEmpty()) return finish()
            if (lastRows.isEmpty() || shown != session.first) drawCard(rows, session.first)
            handler.postDelayed(this, 1000)
        }
    }

    private fun dp(value: Int) = (resources.displayMetrics.density * value + .5f).toInt()
    private fun round(fill: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        holder = FrameLayout(this)
        setContentView(holder)
        setFinishOnTouchOutside(true)
        window.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        window.attributes = window.attributes.apply { y = dp(12) }
        val blur = Build.VERSION.SDK_INT >= 31 && windowManager.isCrossWindowBlurEnabled
        window.setBackgroundDrawable(GradientDrawable(GradientDrawable.Orientation.TL_BR,
            if (blur) intArrayOf(0xee080c17.toInt(), 0xaa25334d.toInt())
            else intArrayOf(0xff101320.toInt(), 0xf2293652.toInt())).apply {
            cornerRadius = dp(30).toFloat()
            setStroke(1, 0x44ffffff)
        })
        if (blur && Build.VERSION.SDK_INT >= 31) window.setBackgroundBlurRadius(dp(28))
        window.setLayout(dp(minOf(440, resources.configuration.screenWidthDp - 28)), LP.WRAP_CONTENT)
    }

    override fun onResume() {
        super.onResume()
        lastRows = emptyList()
        Store.prefs(this).registerOnSharedPreferenceChangeListener(changes)
        sync.run()
    }

    override fun onPause() {
        Store.prefs(this).unregisterOnSharedPreferenceChangeListener(changes)
        handler.removeCallbacks(sync)
        super.onPause()
    }

    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun label(value: String, size: Int) = TextView(this).apply {
        text = value
        setTextColor(0xcedde6fa.toInt())
        textSize = size.toFloat()
        includeFontPadding = false
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun drawCard(rows: List<Store.Parcel>, id: String) {
        val index = rows.indexOfFirst { it.id == id }.coerceAtLeast(0)
        lastRows = rows
        shown = id
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(10))
        }
        val header = row()
        header.addView(ImageView(this).apply { setImageResource(R.mipmap.ic_launcher) }, LP(dp(20), dp(20)))
        header.addView(label("取件码", 14), LP(0, -2, 1f).apply { leftMargin = dp(7) })
        header.addView(label("待取 ${rows.size} 件", 13).apply { setTextColor(0xffb7dfff.toInt()) })
        card.addView(header, LP(-1, dp(26)))
        val rowHeight = dp(47)
        val list = ListView(this).apply {
            divider = null
            isVerticalScrollBarEnabled = false
            setSelector(android.R.color.transparent)
            adapter = object : BaseAdapter() {
                override fun getCount() = rows.size
                override fun getItem(position: Int) = rows[(index + position) % rows.size]
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
                    val parcel = getItem(position)
                    val item = row()
                    item.layoutParams = AbsListView.LayoutParams(-1, rowHeight)
                    item.addView(CarrierLogos.view(this@PickupCardActivity, parcel.carrier).apply {
                        background = round(Color.WHITE, 9)
                        setPadding(dp(3), dp(3), dp(3), dp(3))
                    }, LP(dp(30), dp(30)))
                    item.addView(label(parcel.code, 22).apply {
                        gravity = Gravity.CENTER_VERTICAL or Gravity.START
                        setTextColor(Color.WHITE)
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        setHorizontallyScrolling(false)
                        setAutoSizeTextTypeUniformWithConfiguration(9, 22, 1, TypedValue.COMPLEX_UNIT_SP)
                    }, LP(0, dp(38), 1f).apply { leftMargin = dp(11); rightMargin = dp(6) })
                    item.addView(label(parcel.carrier, 14).apply {
                        gravity = Gravity.END or Gravity.CENTER_VERTICAL
                        maxWidth = dp(81)
                    })
                    return item
                }
            }
            setOnItemLongClickListener { parent, _, position, _ ->
                val parcel = parent.getItemAtPosition(position) as Store.Parcel
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("取件码", parcel.code))
                if (Build.VERSION.SDK_INT < 33) Toast.makeText(this@PickupCardActivity, "取件码已复制", Toast.LENGTH_SHORT).show()
                true
            }
        }
        val maxHeight = dp((resources.configuration.screenHeightDp - 100).coerceAtLeast(47))
        card.addView(list, LP(-1, minOf(maxHeight, rowHeight * minOf(5, rows.size))))
        holder.removeAllViews()
        holder.addView(card, FrameLayout.LayoutParams(-1, -2))
    }
}
