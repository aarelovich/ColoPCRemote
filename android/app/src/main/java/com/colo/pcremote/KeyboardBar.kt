package com.colo.pcremote

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.TextView

/**
 * The bar at the bottom of the screen. Tapping it shows/hides the phone keyboard;
 * everything typed is forwarded to the PC instead of being stored here.
 */
@SuppressLint("ViewConstructor")
class KeyboardBar(context: Context, private val conn: Connection) : TextView(context) {

    var keyboardVisible = false
        set(value) {
            field = value
            text = if (value) "Hide keyboard" else "⌨  Keyboard"
        }

    private val imm = context.getSystemService(InputMethodManager::class.java)

    init {
        gravity = Gravity.CENTER
        textSize = 18f
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.rgb(50, 50, 58))
        isFocusable = true
        isFocusableInTouchMode = true
        keyboardVisible = false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            if (keyboardVisible) {
                imm.hideSoftInputFromWindow(windowToken, 0)
            } else {
                requestFocus()
                imm.showSoftInput(this, 0)
            }
        }
        return true
    }

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // "Visible password" stops the keyboard from holding back words for autocorrect,
        // so each character is sent the moment it is typed.
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        return ForwardingConnection()
    }

    private inner class ForwardingConnection : BaseInputConnection(this, false) {

        override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
            sendText(text.toString())
            return true
        }

        override fun setComposingText(text: CharSequence, newCursorPosition: Int) = true

        override fun finishComposingText() = true

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            repeat(beforeLength) { conn.send("K BACKSPACE") }
            repeat(afterLength) { conn.send("K DELETE") }
            return true
        }

        override fun performEditorAction(actionCode: Int): Boolean {
            conn.send("K ENTER")
            return true
        }

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.action != KeyEvent.ACTION_DOWN) return true
            when (event.keyCode) {
                KeyEvent.KEYCODE_DEL -> conn.send("K BACKSPACE")
                KeyEvent.KEYCODE_FORWARD_DEL -> conn.send("K DELETE")
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> conn.send("K ENTER")
                KeyEvent.KEYCODE_TAB -> conn.send("K TAB")
                KeyEvent.KEYCODE_DPAD_LEFT -> conn.send("K LEFT")
                KeyEvent.KEYCODE_DPAD_RIGHT -> conn.send("K RIGHT")
                KeyEvent.KEYCODE_DPAD_UP -> conn.send("K UP")
                KeyEvent.KEYCODE_DPAD_DOWN -> conn.send("K DOWN")
                else -> {
                    val ch = event.unicodeChar
                    if (ch != 0) sendText(ch.toChar().toString())
                }
            }
            return true
        }

        private fun sendText(text: String) {
            text.split("\n").forEachIndexed { i, part ->
                if (i > 0) conn.send("K ENTER")
                if (part.isNotEmpty()) conn.send("T $part")
            }
        }
    }
}
