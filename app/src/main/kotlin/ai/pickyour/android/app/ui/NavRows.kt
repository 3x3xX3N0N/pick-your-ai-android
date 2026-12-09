package ai.pickyour.android.app.ui

import ai.pickyour.android.app.R
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout

/** Adds a labelled, full-width navigation row (a real Button, so TalkBack and keys work). */
fun ViewGroup.addNavRow(label: CharSequence, onClick: () -> Unit): Button =
    Button(context, null, 0, R.style.Widget_PickYourAI_NavRow).apply {
        text = label
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT)
    }.also(::addView)
