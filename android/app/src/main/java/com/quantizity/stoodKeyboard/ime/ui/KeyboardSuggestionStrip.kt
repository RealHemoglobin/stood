package com.quantizity.stoodKeyboard.ime.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.ime.swipe.WordSuggestion

internal val SUGGESTION_STRIP_HEIGHT = 36.dp

@Composable
fun KeyboardSuggestionStrip(
    suggestions: List<WordSuggestion>,
    onSuggestionSelected: (WordSuggestion) -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val stripCd = stringResource(R.string.ime_suggestions_strip_cd)
    val visibleSuggestions = suggestions.take(4)

    val stripModifier = modifier
        .fillMaxWidth()
        .height(SUGGESTION_STRIP_HEIGHT)
        .let { base ->
            if (visibleSuggestions.isNotEmpty()) {
                base.semantics { contentDescription = stripCd }
            } else {
                base
            }
        }

    Surface(
        modifier = stripModifier,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        if (visibleSuggestions.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                visibleSuggestions.forEachIndexed { index, suggestion ->
                    if (index > 0) {
                        VerticalDivider(
                            modifier = Modifier
                                .fillMaxHeight(0.55f),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        )
                    }
                    val isPrimary = index == 0
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                onSuggestionSelected(suggestion)
                            }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = suggestion.word,
                            color = if (isPrimary) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            fontSize = 14.sp,
                            fontWeight = if (isPrimary) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
