package com.example.service.accessibility

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

sealed class InsertionResult {
    data object InsertedDirectly : InsertionResult()
    data class CopiedToClipboard(val reason: String) : InsertionResult()
    data class Failed(val reason: String) : InsertionResult()
}

class TextInsertionController(
    private val context: Context,
) {
    fun insert(text: String, allowClipboardFallback: Boolean): InsertionResult {
        if (text.isBlank()) {
            return InsertionResult.Failed("Nothing to insert.")
        }

        val service = VoxFlowAccessibilityService.instance
        if (service != null) {
            val inserted = runCatching { service.insertTextIntoFocusedField(text) }.getOrDefault(false)
            if (inserted) {
                return InsertionResult.InsertedDirectly
            }
        }

        if (!allowClipboardFallback) {
            return InsertionResult.Failed(
                if (service == null) {
                    "Accessibility insertion is disabled."
                } else {
                    "No compatible editable text field is focused."
                },
            )
        }

        return copyToClipboard(
            text = text,
            reason = if (service == null) {
                "Copied to clipboard. Enable Accessibility for automatic insertion."
            } else {
                "Field unsupported. Copied to clipboard — paste manually."
            },
        )
    }

    fun copyToClipboard(text: String, reason: String = "Copied to clipboard."): InsertionResult {
        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return InsertionResult.Failed("Clipboard service unavailable.")
            clipboard.setPrimaryClip(ClipData.newPlainText("VoxFlow transcription", text))
            InsertionResult.CopiedToClipboard(reason)
        } catch (t: Throwable) {
            InsertionResult.Failed(t.message ?: "Could not copy transcription to clipboard.")
        }
    }
}
