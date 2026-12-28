package com.genesis.fixture.whatsapp

import com.whatsapp.R

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

internal object Look {
    val GREEN = Color.parseColor("#008069")
    val BUBBLE_OUT = Color.parseColor("#D9FDD3")
    val BUBBLE_IN = Color.WHITE
    val CHAT_BG = Color.parseColor("#EFEAE2")

    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun rounded(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radius }

    /** The green top bar of WhatsApp. */
    fun bar(c: Context) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(GREEN)
        setPadding(dp(c, 12), dp(c, 12), dp(c, 12), dp(c, 12))
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    fun icon(c: Context, res: Int, desc: String, viewId: Int) = ImageButton(c).apply {
        id = viewId
        setImageResource(res)
        contentDescription = desc
        setBackgroundColor(Color.TRANSPARENT)
        setColorFilter(Color.WHITE)
    }
}

/**
 * The chat list with WhatsApp's search (magnifier at the top, then a search box that filters the
 * rows). Laid out right-to-left like WhatsApp in Arabic.
 */
class HomeActivity : Activity() {

    private lateinit var rows: LinearLayout
    private lateinit var title: TextView
    private lateinit var search: EditText
    private lateinit var searchButton: ImageButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            fitsSystemWindows = true
        }
        val bar = Look.bar(this)
        title = TextView(this).apply { text = "واتساب"; textSize = 22f; setTextColor(Color.WHITE) }
        search = EditText(this).apply {
            id = R.id.search_input
            hint = "بحث…"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#CCFFFFFF"))
            isSingleLine = true
            visibility = View.GONE
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) = fill(s?.toString().orEmpty())
            })
        }
        searchButton = Look.icon(this, android.R.drawable.ic_menu_search, "بحث", R.id.menuitem_search).apply {
            setOnClickListener { openSearch() }
        }
        bar.addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        bar.addView(search, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        bar.addView(searchButton, LinearLayout.LayoutParams(Look.dp(this, 48), Look.dp(this, 48)))
        root.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(rows) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        fill(if (search.visibility == View.VISIBLE) search.text.toString() else "")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Opened fresh from the launcher: back to the plain chat list, like WhatsApp.
        closeSearch()
    }

    @Deprecated("Back closes the search first, like WhatsApp")
    override fun onBackPressed() {
        if (search.visibility == View.VISIBLE) closeSearch() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun openSearch() {
        android.util.Log.i("FakeWA", "search opened")
        title.visibility = View.GONE
        search.visibility = View.VISIBLE
        search.requestFocus()
        getSystemService(InputMethodManager::class.java)?.showSoftInput(search, 0)
    }

    private fun closeSearch() {
        search.setText("")
        search.visibility = View.GONE
        title.visibility = View.VISIBLE
        fill("")
    }

    private fun fill(query: String) {
        android.util.Log.i("FakeWA", "list filled for «$query»")
        rows.removeAllViews()
        val q = query.trim()
        Store.contacts.filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) }.forEach { contact ->
            val last = Store.messages(this, contact.name).lastOrNull()
            val row = LinearLayout(this).apply {
                id = R.id.contact_row_container
                orientation = LinearLayout.VERTICAL
                setPadding(Look.dp(context, 20), Look.dp(context, 14), Look.dp(context, 20), Look.dp(context, 14))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    android.util.Log.i("FakeWA", "row clicked: ${contact.name}")
                    startActivity(Intent(this@HomeActivity, ConversationActivity::class.java).putExtra(ConversationActivity.NAME, contact.name))
                }
            }
            row.addView(TextView(this).apply {
                id = R.id.conversations_row_contact_name
                text = contact.name
                textSize = 17f
                setTextColor(Color.BLACK)
            })
            row.addView(TextView(this).apply {
                id = R.id.single_msg_tv
                text = last?.let { (if (it.outgoing) "أنت: " else "") + it.text }.orEmpty()
                textSize = 14f
                setTextColor(Color.GRAY)
                isSingleLine = true
            })
            rows.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }
}
