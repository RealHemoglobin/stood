package com.quantizity.stoodKeyboard.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackStatus
import com.quantizity.stoodKeyboard.ui.common.displayNameRes

@Composable
fun LanguageSelectorButton(
    selectedLanguage: SupportedLanguage?,
    onLanguageSelected: (SupportedLanguage?) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    sheetTitle: String? = null,
    includeAutoDetect: Boolean = false,
    enabled: Boolean = true,
    packStatuses: Map<SupportedLanguage, LanguagePackStatus> = emptyMap(),
) {
    var showSheet by remember { mutableStateOf(false) }

    val isoCode = selectedLanguage?.code ?: "AUTO"
    val displayText = selectedLanguage?.let { stringResource(it.displayNameRes()) }
        ?: stringResource(R.string.home_auto_detect)

    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button) { showSheet = true },
        shape = MaterialTheme.shapes.medium,
        color = if (MaterialTheme.colorScheme.background.luminance() > 0.5f) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentColor = if (enabled) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (label != null) {
                    Text(
                        text = label.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IsoCodeBadge(code = isoCode, compact = true)
                    Text(
                        text = displayText,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }

    if (showSheet) {
        LanguagePickerSheet(
            title = sheetTitle ?: stringResource(R.string.lang_picker_language_title),
            selectedLanguage = selectedLanguage,
            includeAutoDetect = includeAutoDetect,
            packStatuses = packStatuses,
            onLanguageSelected = onLanguageSelected,
            onDismiss = { showSheet = false },
        )
    }
}

@Composable
fun LanguagePairBar(
    sourceLanguage: SupportedLanguage?,
    targetLanguage: SupportedLanguage,
    canSwap: Boolean,
    onSourceLanguageSelected: (SupportedLanguage?) -> Unit,
    onTargetLanguageSelected: (SupportedLanguage) -> Unit,
    onSwapLanguages: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    wrapInCard: Boolean = true,
    packStatuses: Map<SupportedLanguage, LanguagePackStatus> = emptyMap(),
) {
    val barContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (wrapInCard) 6.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LanguageSelectorButton(
                label = stringResource(R.string.home_origin_short),
                sheetTitle = stringResource(R.string.lang_picker_source_title),
                selectedLanguage = sourceLanguage,
                includeAutoDetect = true,
                enabled = enabled,
                packStatuses = packStatuses,
                onLanguageSelected = onSourceLanguageSelected,
                modifier = Modifier.weight(1f),
            )

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(
                        enabled = canSwap && enabled,
                        role = Role.Button,
                        onClick = onSwapLanguages,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (canSwap && enabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    },
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_swap_horiz),
                        contentDescription = stringResource(R.string.home_swap_languages_cd),
                        modifier = Modifier.padding(9.dp),
                    )
                }
            }

            LanguageSelectorButton(
                label = stringResource(R.string.home_target_short),
                sheetTitle = stringResource(R.string.lang_picker_target_title),
                selectedLanguage = targetLanguage,
                includeAutoDetect = false,
                enabled = enabled,
                packStatuses = packStatuses,
                onLanguageSelected = { selected ->
                    if (selected != null) onTargetLanguageSelected(selected)
                },
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (wrapInCard) {
        StoodCard(modifier = modifier.fillMaxWidth()) {
            barContent()
        }
    } else {
        androidx.compose.foundation.layout.Box(modifier = modifier.fillMaxWidth()) {
            barContent()
        }
    }
}
