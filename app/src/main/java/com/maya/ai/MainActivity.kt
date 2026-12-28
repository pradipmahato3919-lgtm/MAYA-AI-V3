
package com.maya.ai

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*

class MainActivity : Activity() {

    private lateinit var chatBox: LinearLayout
    private lateinit var messageInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 25, 18, 18)
            setBackgroundColor(Color.rgb(12, 10, 35))
        }

        val title = TextView(this).apply {
            text = "💜 MAYA AI 3"
            textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(190, 140, 255))
        }

        val subtitle = TextView(this).apply {
            text = "Your Personal AI Companion"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
        }

        chatBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 15, 8, 15)
        }

        val scroll = ScrollView(this)
        scroll.addView(chatBox)

        messageInput = EditText(this).apply {
            hint = "Message Maya..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            setSingleLine(true)
        }

        val sendButton = Button(this).apply {
            text = "SEND ➤"
            setOnClickListener {
                val message = messageInput.text.toString().trim()

                if (message.isNotEmpty()) {
                    addMessage("You: $message")
                    addMessage(
                        "Maya: I received your message, Pradip! ❤️ AI connection is coming next."
                    )
                    messageInput.text.clear()
                    scroll.post {
                        scroll.fullScroll(ScrollView.FOCUS_DOWN)
                    }
                }
            }
        }

        root.addView(title)
        root.addView(subtitle)

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        root.addView(messageInput)
        root.addView(sendButton)

        addMessage("Maya: Hello Pradip! ❤️ Welcome back!")

        setContentView(root)
    }

    private fun addMessage(message: String) {
        val text = TextView(this).apply {
            this.text = message
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(12, 12, 12, 12)
        }

        chatBox.addView(text)
    }
}
