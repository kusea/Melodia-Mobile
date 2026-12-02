package com.melodia.app.presentation.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.melodia.app.R
import com.melodia.app.data.local.preferences.AppLocaleManager
import com.melodia.app.presentation.theme.NeonViolet

/**
 * Compact pill button allowing instant EN <-> VI language switching from any screen header.
 */
@Composable
fun LanguageTogglePill(
    modifier: Modifier = Modifier,
    onDarkOverlay: Boolean = false
) {
    val context = LocalContext.current
    val currentLanguage by AppLocaleManager.languageFlow.collectAsState()
    val codeLabel = if (currentLanguage == AppLocaleManager.LANGUAGE_VI) {
        stringResource(R.string.language_code_vi)
    } else {
        stringResource(R.string.language_code_en)
    }
    val cdText = stringResource(R.string.switch_language_cd)

    OutlinedButton(
        onClick = { AppLocaleManager.toggleLanguage(context) },
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (onDarkOverlay) Color.White.copy(alpha = 0.45f) else NeonViolet.copy(alpha = 0.55f)
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (onDarkOverlay) {
                Color.Black.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
            },
            contentColor = if (onDarkOverlay) Color.White else MaterialTheme.colorScheme.onSurface
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 40.dp)
            .semantics { contentDescription = cdText }
    ) {
        Icon(
            imageVector = Icons.Default.Language,
            contentDescription = null,
            tint = if (onDarkOverlay) Color.White else NeonViolet,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = codeLabel,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
