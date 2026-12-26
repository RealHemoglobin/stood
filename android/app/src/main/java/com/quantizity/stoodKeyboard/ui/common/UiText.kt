package com.quantizity.stoodKeyboard.ui.common

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage

/**
 * Texto localizable desacoplado de [Context] para mantener ViewModels, controladores IME
 * y [com.quantizity.stoodKeyboard.domain.error.StoodErrorMapper] testeables en JVM pura.
 */
sealed interface UiText {
    data class DynamicString(val value: String) : UiText

    data class StringResource(
        @StringRes val resId: Int,
        val args: List<Any> = emptyList(),
    ) : UiText {
        constructor(@StringRes resId: Int, vararg args: Any) : this(resId, args.toList())
    }

    data class Joined(
        val items: List<UiText>,
        val separator: String = ", ",
    ) : UiText

    companion object {
        fun of(@StringRes resId: Int, vararg args: Any): UiText =
            StringResource(resId = resId, args = args.toList())
    }
}

fun UiText.asString(context: Context): String = when (this) {
    is UiText.DynamicString -> value
    is UiText.StringResource -> {
        if (args.isEmpty()) {
            context.getString(resId)
        } else {
            val resolvedArgs = args.map { arg ->
                if (arg is UiText) arg.asString(context) else arg
            }.toTypedArray()
            context.getString(resId, *resolvedArgs)
        }
    }
    is UiText.Joined -> items.joinToString(separator) { it.asString(context) }
}

@Composable
fun UiText.asString(): String = asString(LocalContext.current)

@StringRes
fun SupportedLanguage.displayNameRes(): Int = when (this) {
    SupportedLanguage.EN -> R.string.lang_name_en
    SupportedLanguage.ES -> R.string.lang_name_es
    SupportedLanguage.FR -> R.string.lang_name_fr
    SupportedLanguage.DE -> R.string.lang_name_de
    SupportedLanguage.PT -> R.string.lang_name_pt
    SupportedLanguage.IT -> R.string.lang_name_it
    SupportedLanguage.ZH -> R.string.lang_name_zh
    SupportedLanguage.JA -> R.string.lang_name_ja
    SupportedLanguage.KO -> R.string.lang_name_ko
}

fun SupportedLanguage.displayNameUiText(): UiText = UiText.StringResource(displayNameRes())
