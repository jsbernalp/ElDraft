package com.eldraft.android.ui.screens.createdraft

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.eldraft.android.ui.theme.ElDraftTheme

/**
 * Tarjeta que flota sobre el césped o el mapa en los pasos inmersivos: superficie
 * de "cristal" (la misma opacidad que la barra de pestañas flotante) para que el
 * texto se lea sobre cualquier fondo sin tapar del todo lo que hay detrás.
 */
@Composable
internal fun FloatingPanel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = ElDraftTheme.shape.md,
        color = MaterialTheme.colorScheme.surface.copy(alpha = ElDraftTheme.alpha.glass),
    ) {
        Column(
            modifier = Modifier.padding(ElDraftTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
            content = content,
        )
    }
}
