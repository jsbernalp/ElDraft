package com.eldraft.android.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.domain.mascot.MascotMoment

/** Indicador de carga centrado, para estados de carga a pantalla completa. */
@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
    }
}

/**
 * Estado vacío consistente: la mascota con el gesto de [moment] (parpadeando en
 * reposo), un título y un mensaje secundario, todo centrado. Usado cuando una lista
 * no tiene elementos. [mascotSize] baja a `mascotSm` dentro de hojas y filas.
 * Con [compact] no ocupa la pantalla: se ajusta a su contenido y al ancho disponible,
 * para vivir dentro de una tarjeta.
 */
@Composable
fun EmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    moment: MascotMoment = MascotMoment.IDLE,
    compact: Boolean = false,
    mascotSize: Dp = if (compact) ElDraftTheme.size.mascotSm else ElDraftTheme.size.mascotMd,
) {
    val box = if (compact) {
        modifier.fillMaxWidth().padding(vertical = ElDraftTheme.spacing.md)
    } else {
        modifier.fillMaxSize().padding(ElDraftTheme.spacing.xxl)
    }
    Box(box, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
        ) {
            MascotView(moment = moment, size = mascotSize)
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.textTertiary),
                textAlign = TextAlign.Center,
            )
        }
    }
}
