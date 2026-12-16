package app.lawnchair.x

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.android.launcher3.allapps.FloatingHeaderRow
import com.android.launcher3.allapps.FloatingHeaderView

/** Only filters the existing drawer. Android's profile and search boundaries stay intact. */
class TabStrip(context: Context, attrs: AttributeSet) : HorizontalScrollView(context, attrs), FloatingHeaderRow {
    private val row = LinearLayout(context)
    private var header: FloatingHeaderView? = null
    private var scrolledOut = false
    private val refresh: () -> Unit = { rebuild() }

    init {
        isHorizontalScrollBarEnabled = false
        addView(row)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Profiles.observers.add(refresh)
        rebuild()
    }

    override fun onDetachedFromWindow() {
        Profiles.observers.remove(refresh)
        super.onDetachedFromWindow()
    }

    private fun rebuild() {
        val visible = hasVisibleContent()
        row.removeAllViews()
        val tabs = Profiles.tabs(context)
        if (tabs.length() > 0) {
            for (name in listOf("") + tabs.keys().asSequence().toList()) {
                row.addView(TextView(context).apply {
                    text = name.ifBlank { context.words("All", "Все") }
                    gravity = Gravity.CENTER
                    val margin = context.dp(14)
                    setPadding(margin, 0, margin, 0)
                    isSelected = name == Profiles.filter
                    setTextColor(android.graphics.Color.WHITE)
                    setShadowLayer(3f, 0f, 1f, android.graphics.Color.BLACK)
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = context.dp(24).toFloat()
                        setColor(if (isSelected) 0xff23538a.toInt() else 0x660d243b)
                    }
                    alpha = if (isSelected) 1f else .88f
                    if (isSelected) paint.isFakeBoldText = true
                    setOnClickListener { Profiles.select(name) }
                    setOnLongClickListener { TabEditor.open(context); true }
                }, -2, context.dp(46))
            }
        }
        visibility = if (!hasVisibleContent()) GONE else if (scrolledOut) INVISIBLE else VISIBLE
        if (visible != hasVisibleContent()) header?.onHeightUpdated()
    }

    override fun setup(parent: FloatingHeaderView, allRows: Array<out FloatingHeaderRow>, tabsHidden: Boolean) {
        header = parent
        rebuild()
    }

    override fun getExpectedHeight() = if (hasVisibleContent()) context.dp(46) else 0
    override fun shouldDraw() = !scrolledOut && hasVisibleContent()
    override fun hasVisibleContent() = row.childCount > 0
    override fun setVerticalScroll(scroll: Int, isScrolledOut: Boolean) {
        scrolledOut = isScrolledOut
        translationY = scroll.toFloat()
        if (hasVisibleContent()) visibility = if (scrolledOut) INVISIBLE else VISIBLE
    }
    override fun getTypeClass() = TabStrip::class.java
}
