package com.mimi.app.studio.actions

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.mimi.app.studio.service.MimiAccessibilityService

/**
 * Sends one WhatsApp message. It opens the chat, waits for the accessibility service
 * to type the text, then clicks Send. Only WhatsAppFlow may call the send click,
 * and it is called only after the user confirms in the chat.
 */
object WhatsAppFlow {
    private const val TIMEOUT_MS = 25_000L
    private const val POLL_MS = 500L
    private const val FIRST_DELAY_MS = 1_500L

    fun send(context: Context, phone: String, message: String, onResult: (Boolean) -> Unit) {
        val appContext = context.applicationContext
        if (MimiAccessibilityService.instance == null) {
            onResult(false)
            return
        }
        if (!openChat(appContext, phone)) {
            onResult(false)
            return
        }
        val handler = Handler(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        var typed = false

        fun poll() {
            val service = MimiAccessibilityService.instance
            if (service == null) {
                onResult(false)
                return
            }
            if (!typed) {
                typed = service.typeInWhatsAppChat(message)
            }
            if (typed && service.clickSendInWhatsApp()) {
                onResult(true)
                return
            }
            if (System.currentTimeMillis() >= deadline) {
                onResult(false)
                return
            }
            handler.postDelayed({ poll() }, POLL_MS)
        }

        handler.postDelayed({ poll() }, FIRST_DELAY_MS)
    }

    private fun openChat(context: Context, phone: String): Boolean {
        val uri = Uri.parse("https://wa.me/$phone")
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val opened = runCatching { context.startActivity(intent) }.isSuccess
            if (opened) return true
        }
        return false
    }
}
