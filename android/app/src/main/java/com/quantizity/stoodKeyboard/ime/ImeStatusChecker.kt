package com.quantizity.stoodKeyboard.ime

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager

data class ImeStatus(
    val isEnabled: Boolean,
    val isSelected: Boolean,
)

object ImeStatusChecker {

    fun isServiceEnabled(
        targetComponentId: String,
        enabledInputMethodIds: Collection<String>,
    ): Boolean {
        val targetShort = normalizeId(targetComponentId)
        return enabledInputMethodIds.any { enabledId ->
            normalizeId(enabledId) == targetShort
        }
    }

    fun isServiceSelected(
        targetComponentId: String,
        defaultInputMethodId: String?,
    ): Boolean {
        if (defaultInputMethodId.isNullOrBlank()) return false
        return normalizeId(defaultInputMethodId) == normalizeId(targetComponentId)
    }

    internal fun normalizeId(componentId: String): String {
        val trimmed = componentId.trim()
        val slashIndex = trimmed.indexOf('/')
        if (slashIndex <= 0 || slashIndex == trimmed.lastIndex) return trimmed
        val pkg = trimmed.substring(0, slashIndex)
        val cls = trimmed.substring(slashIndex + 1)
        val shortClass = if (cls.startsWith("$pkg.")) {
            cls.removePrefix(pkg)
        } else {
            cls
        }
        return "$pkg/$shortClass"
    }

    fun getStatus(context: Context): ImeStatus {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            ?: return ImeStatus(isEnabled = false, isSelected = false)
        val targetId = ComponentName(context, StoodInputMethodService::class.java)
            .flattenToShortString()

        val enabledIds = imm.enabledInputMethodList.map { it.id }
        val defaultId = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD,
        )

        return ImeStatus(
            isEnabled = isServiceEnabled(targetId, enabledIds),
            isSelected = isServiceSelected(targetId, defaultId),
        )
    }

    fun openInputMethodSettings(context: Context) {
        val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun showInputMethodPicker(context: Context) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showInputMethodPicker()
    }
}
