package com.genesis.fixture.whatsapp

import com.whatsapp.R

import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * One conversation, laid out like WhatsApp in Arabic: name in the green bar, outgoing bubbles on
 * the left, the message box at the bottom with the send button on its left. As in WhatsApp, the
 * send button only shows while there is text; with an empty box a microphone takes its place
 * (the swap that once made GENESIS doubt a message it had sent).
 *
 * Opened from the chat list (extra [NAME]) or by WhatsApp's link
 * https://api.whatsapp.com/send?phone=<digits>&text=<message> (the box is pre-filled).
 */
class ConversationActivity : Activity() {

    companion object { const val NAME = "name" }

    private lateinit var name: String
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link: Uri? = intent.data
        val fromLink = link?.let { u ->
            val phone = u.getQueryParameter("phone") ?: u.lastPathSegment.orEmpty()
            Store.byPhone(phone)
        }
        android.util.Log.i("FakeWA", "conversation opening: ${intent.getStringExtra(NAME)} link=$link")
        name = intent.getStringExtra(NAME) ?: fromLink?.name ?: run {
            // Unknown number: WhatsApp shows the number itself as the title.
            link?.getQueryParameter("phone") ?: "?"
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Look.CHAT_BG)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            fitsSystemWindows = true
        }
        val bar = Look.bar(this)
        bar.addView(Look.icon(this, android.R.drawable.ic_media_play, "رجوع", R.id.back).apply {
            rotation = 0f
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(Look.dp(this, 40), Look.dp(this, 40)))
        bar.addView(TextView(this).apply {
            id = R.id.conversation_contact_name
            text = name
            textSize = 19f
            setTextColor(Color.WHITE)
            setPadding(Look.dp(context, 8), 0, Look.dp(context, 8), 0)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        root.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Look.dp(context, 12), Look.dp(context, 12), Look.dp(context, 12), Look.dp(context, 12))
        }
        scroll = ScrollView(this).apply { addView(list) }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        val inputBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(Look.dp(context, 8), Look.dp(context, 8), Look.dp(context, 8), Look.dp(context, 8))
        }
        val entry = EditText(this).apply {
            id = R.id.entry
            hint = "مراسلة"
            textSize = 16f
            background = Look.rounded(Color.WHITE, Look.dp(context, 24).toFloat())
            setPadding(Look.dp(context, 16), Look.dp(context, 10), Look.dp(context, 16), Look.dp(context, 10))
            textDirection = View.TEXT_DIRECTION_ANY_RTL
        }
        val send = ImageButton(this).apply {
            id = R.id.send
            setImageResource(android.R.drawable.ic_menu_send)
            contentDescription = "إرسال"
            background = Look.rounded(Look.GREEN, Look.dp(context, 24).toFloat())
            setColorFilter(Color.WHITE)
            visibility = View.GONE
        }
        val mic = ImageButton(this).apply {
            id = R.id.voice_note_btn
            setImageResource(android.R.drawable.ic_btn_speak_now)
            contentDescription = "رسالة صوتية"
            background = Look.rounded(Look.GREEN, Look.dp(context, 24).toFloat())
            setColorFilter(Color.WHITE)
        }
        entry.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val has = !s.isNullOrBlank()
                send.visibility = if (has) View.VISIBLE else View.GONE
                mic.visibility = if (has) View.GONE else View.VISIBLE
            }
        })
        send.setOnClickListener {
            val text = entry.text.toString().trim()
            if (text.isEmpty()) return@setOnClickListener
            Store.add(this, name, Msg(text, outgoing = true), how = if (fromLink != null) "link" else "screen")
            entry.setText("")
            bubble(text, outgoing = true)
        }
        inputBar.addView(entry, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val size = Look.dp(this, 48)
        inputBar.addView(send, LinearLayout.LayoutParams(size, size).apply { marginStart = Look.dp(this@ConversationActivity, 8) })
        inputBar.addView(mic, LinearLayout.LayoutParams(size, size).apply { marginStart = Look.dp(this@ConversationActivity, 8) })
        root.addView(inputBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        setContentView(root)

        Store.messages(this, name).forEach { bubble(it.text, it.outgoing) }
        link?.getQueryParameter("text")?.takeIf { it.isNotBlank() }?.let { entry.setText(it); entry.setSelection(it.length) }
    }

    private fun bubble(text: String, outgoing: Boolean) {
        val tv = TextView(this).apply {
            id = R.id.message_text
            this.text = text
            textSize = 16f
            setTextColor(Color.BLACK)
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            setPadding(Look.dp(context, 12), Look.dp(context, 8), Look.dp(context, 12), Look.dp(context, 8))
            background = Look.rounded(if (outgoing) Look.BUBBLE_OUT else Look.BUBBLE_IN, Look.dp(context, 10).toFloat())
            maxWidth = (resources.displayMetrics.widthPixels * 0.7).toInt()
        }
        // Right-to-left: START is the right edge (incoming), END the left edge (outgoing).
        list.addView(tv, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            gravity = if (outgoing) Gravity.END else Gravity.START
            topMargin = Look.dp(this@ConversationActivity, 6)
        })
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }
}
