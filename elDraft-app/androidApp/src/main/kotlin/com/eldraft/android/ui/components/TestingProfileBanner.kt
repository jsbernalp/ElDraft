package com.eldraft.android.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.eldraft.android.R
import com.eldraft.android.ui.rules.LocalGameRules
import com.eldraft.android.ui.theme.ElDraftTheme

/**
 * Franja "Perfil de pruebas": avisa que el backend corre con plazos de minutos (y
 * que los textos con plazos fijos, "1 hora", "45 minutos"…, no aplican). Solo se
 * pinta si las reglas vigentes son las de pruebas; con producción no ocupa nada.
 * Lleva su propio inset de la barra de estado porque va en el `topBar` del Scaffold.
 */
@Composable
fun TestingProfileBanner(modifier: Modifier = Modifier) {
    if (!LocalGameRules.current.isTesting) return
    val content = MaterialTheme.colorScheme.onTertiaryContainer
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = ElDraftTheme.spacing.lg, vertical = ElDraftTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
        ) {
            Icon(
                Icons.Filled.Science,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(ElDraftTheme.size.iconSm),
            )
            Text(
                stringResource(R.string.testing_profile_banner),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = content,
            )
        }
    }
}
