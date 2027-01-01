package com.mimi.app.studio.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Accessibility service. Used by WhatsAppFlow: type the confirmed message and click Send.
 * No other code calls the action helpers below.
 */
class MimiAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        isConnected = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen content is read only on demand by WhatsAppFlow.
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        isConnected = false
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        isConnected = false
        instance = null
        super.onDestroy()
    }

    /** Types the text into the WhatsApp message field. Internal: only WhatsAppFlow uses it. */
    internal fun typeInWhatsAppChat(message: String): Boolean {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return false
        val field = findEditText(root, depth = 0) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, message)
        }
        return runCatching {
            field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }.getOrDefault(false)
    }

    /** Clicks the WhatsApp Send button. Internal: only WhatsAppFlow uses it, after confirmation. */
    internal fun clickSendInWhatsApp(): Boolean {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return false
        val button = findSendButton(root, depth = 0) ?: return false
        return runCatching { button.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
    }

    private fun findEditText(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > MAX_DEPTH) return null
        val className = node.className?.toString().orEmpty()
        if (className == "android.widget.EditText" && node.isEditable && node.isVisibleToUser) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            val found = findEditText(child, depth + 1)
            if (found != null) return found
        }
        return null
    }

    private fun findSendButton(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > MAX_DEPTH) return null
        val id = node.viewIdResourceName.orEmpty()
        val description = node.contentDescription?.toString().orEmpty()
        val looksLikeSend = id.endsWith(":id/send") ||
            description.equals("Send", ignoreCase = true) ||
            description.equals("அனுப்பு", ignoreCase = true) ||
            description.equals("Send message", ignoreCase = true)
        if (looksLikeSend && node.isVisibleToUser) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            val found = findSendButton(child, depth + 1)
            if (found != null) return found
        }
        return null
    }

    companion object {
        private const val MAX_DEPTH = 20

        @Volatile
        var isConnected: Boolean = false
            private set

        @Volatile
        var instance: MimiAccessibilityService? = null
            private set
    }
}
