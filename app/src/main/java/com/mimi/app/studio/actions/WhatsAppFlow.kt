package com.mimi.app.studio.actions

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.mimi.app.studio.service.MimiAccessibilityService
import java.net.URLEncoder

/**
 * Opens the WhatsApp chat with the confirmed text already filled in
 * (https://wa.me/<number>?text=<message>, package com.whatsapp).
 * When Accessibility is on, it waits for the chat screen and clicks Send.
 * Only WhatsAppFlow calls the send click, and only after the user said YES.
 */
object WhatsAppFlow {
    private const val TIMEOUT_MS = 25_000L
    private const val POLL_MS = 500L
    private const val FIRST_DELAY_MS = 1_500L

    /**
     * @param clickSend true when the Accessibility service is connected and may click Send.
     * @param onResult true when the chat opened (and was sent when clickSend is true).
     */
    fun send(
        context: Context,
        phone: String,
        message: String,
        clickSend: Boolean,
        onResult: (Boolean) -> Unit,
    ) {
        val appContext = context.applicationContext
        if (!openChat(appContext, phone, message)) {
            onResult(false)
            return
        }
        if (!clickSend) {
            onResult(true)
            return
        }
        if (MimiAccessibilityService.instance == null) {
            onResult(false)
            return
        }
        val handler = Handler(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + TIMEOUT_MS

        fun poll() {
            val service = MimiAccessibilityService.instance
            if (service == null) {
                onResult(false)
                return
            }
            if (service.clickSendInWhatsApp()) {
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

    /** Opens the WhatsApp chat with this number, without text. Used by "open whatsapp chat <name>". */
    fun openChatOnly(context: Context, phone: String): Boolean = openChat(context, phone, null)

    private fun openChat(context: Context, phone: String, message: String?): Boolean {
        val uri = if (message == null) {
            Uri.parse("https://wa.me/$phone")
        } else {
            val encodedText = runCatching { URLEncoder.encode(message, "UTF-8") }.getOrNull() ?: message
            Uri.parse("https://wa.me/$phone?text=$encodedText")
        }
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
