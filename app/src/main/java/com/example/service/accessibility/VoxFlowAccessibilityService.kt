package com.example.service.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Minimal AccessibilityService dedicated strictly to on-demand text insertion.
 * It does NOT scrape screens, record keystrokes, or monitor apps continuously.
 */
class VoxFlowAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally no continuous event monitoring or background screen scraping.
    }

    override fun onInterrupt() {
        // No continuous work to interrupt.
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    /**
     * Attempts to insert [textToInsert] into the currently focused editable non-password field.
     * Preserves existing text and cursor/selection position whenever possible, and verifies
     * that the node actually reflects the inserted text before returning true.
     */
    fun insertTextIntoFocusedField(textToInsert: String): Boolean {
        if (textToInsert.isEmpty()) return false
        val root = rootInActiveWindow ?: return false
        val target = findFocusedEditableNode(root) ?: return false

        return try {
            if (!target.isEditable || target.isPassword) {
                return false
            }

            // First try ACTION_SET_TEXT with cursor/selection preservation.
            val currentText = target.text?.toString() ?: ""
            val isHintShowing = target.isShowingHintText
            val baseText = if (isHintShowing) "" else currentText

            val selStart = target.textSelectionStart
            val selEnd = target.textSelectionEnd

            val newText: String
            val newCursor: Int
            if (selStart >= 0 && selEnd >= selStart && selEnd <= baseText.length) {
                val prefix = baseText.substring(0, selStart)
                val suffix = baseText.substring(selEnd)
                val spacer = if (prefix.isNotEmpty() && !prefix.last().isWhitespace() && !textToInsert.first().isWhitespace()) " " else ""
                val inserted = spacer + textToInsert
                newText = prefix + inserted + suffix
                newCursor = (prefix.length + inserted.length).coerceAtMost(newText.length)
            } else {
                // Cursor position unavailable: refuse to overwrite non-empty text blindly.
                if (baseText.isNotEmpty()) {
                    return tryPasteFallback(target, textToInsert)
                }
                newText = textToInsert
                newCursor = newText.length
            }

            val setArgs = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
            }
            val setOk = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, setArgs)
            if (setOk) {
                target.refresh()
                val updatedText = target.text?.toString() ?: ""
                if (updatedText.contains(textToInsert)) {
                    // Best-effort restore caret position right after the inserted phrase.
                    val selArgs = Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, newCursor)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, newCursor)
                    }
                    target.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
                    return true
                }
            }

            tryPasteFallback(target, textToInsert)
        } catch (_: Throwable) {
            false
        } finally {
            @Suppress("DEPRECATION")
            runCatching { target.recycle() }
        }
    }

    private fun tryPasteFallback(target: AccessibilityNodeInfo, textToInsert: String): Boolean {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        val previousClip = runCatching { clipboard.primaryClip }.getOrNull()
        val tempClip = ClipData.newPlainText("VoxFlow", textToInsert)
        clipboard.setPrimaryClip(tempClip)

        val pasted = runCatching {
            target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }.getOrDefault(false)

        if (pasted) {
            target.refresh()
            val afterPaste = target.text?.toString() ?: ""
            // Restore original clipboard contents only if paste clearly succeeded.
            if (previousClip != null && afterPaste.contains(textToInsert)) {
                runCatching { clipboard.setPrimaryClip(previousClip) }
            }
            return afterPaste.contains(textToInsert)
        }

        // Restore previous clipboard if paste failed.
        if (previousClip != null) {
            runCatching { clipboard.setPrimaryClip(previousClip) }
        }
        return false
    }

    private fun findFocusedEditableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && focused.isEditable && !focused.isPassword) {
            return focused
        }
        return searchEditableRecursive(root)
    }

    private fun searchEditableRecursive(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isFocused && node.isEditable && !node.isPassword) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = searchEditableRecursive(child)
            if (found != null) return found
        }
        return null
    }

    companion object {
        @Volatile
        var instance: VoxFlowAccessibilityService? = null
            private set

        val isConnected: Boolean
            get() = instance != null
    }
}
