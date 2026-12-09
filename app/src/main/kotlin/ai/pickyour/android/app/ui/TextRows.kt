package ai.pickyour.android.app.ui

import android.content.Context
import android.os.Build
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Adds a full-width text row with a type-scale [appearance] (`TextAppearance.PickYourAI.*`).
 * [topMargin] is a dimension resource (for example `R.dimen.pya_space_m`) or 0. Headings are
 * announced as headings on API 28+, like `android:accessibilityHeading` in layouts.
 */
fun ViewGroup.addTextRow(
    text: CharSequence,
    appearance: Int,
    topMargin: Int = 0,
    heading: Boolean = false,
): TextView = TextView(context).apply {
    this.text = text
    setTextAppearance(appearance)
    if (heading && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isAccessibilityHeading = true
}.also {
    addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { if (topMargin != 0) this.topMargin = resources.getDimensionPixelSize(topMargin) })
}

/** Resolves a theme color attribute such as `R.attr.pyaFailText` for code-built views. */
fun Context.themeColor(attr: Int): Int =
    TypedValue().also { theme.resolveAttribute(attr, it, true) }.data
