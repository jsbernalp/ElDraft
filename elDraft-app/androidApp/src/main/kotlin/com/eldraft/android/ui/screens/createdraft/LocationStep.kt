package com.eldraft.android.ui.screens.createdraft

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import com.eldraft.android.R
import com.eldraft.android.ui.components.LocationPickerMap
import com.eldraft.android.ui.components.PlaceAutocompleteField
import com.eldraft.android.ui.components.PlaceSelection
import com.eldraft.android.ui.theme.ElDraftTheme
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.CameraPositionState

/**
 * Paso 2 del wizard, inmersivo: el mapa llena el slide de borde a borde (detrás
 * del encabezado y de la barra), con el buscador flotando arriba y la referencia
 * abajo. [contentPadding] es lo que tapan encabezado y barra (con sus insets); el
 * mapa lo recibe ampliado con el alto de las tarjetas, para que el logo de Google,
 * el zoom y el centro de la cámara queden en la parte visible. Sin scroll, salvo
 * cuando el área es tan baja que las tarjetas no caben (horizontal con teclado):
 * entonces se apilan en una columna con scroll sobre el mapa.
 *
 * El [cameraPositionState] vive en la pantalla para que el mapa no pierda su
 * encuadre al ir y volver entre pasos.
 */
@Composable
internal fun LocationStep(
    selectedLocation: LatLng?,
    addressText: String,
    cameraPositionState: CameraPositionState,
    contentPadding: PaddingValues,
    onPlaceSelected: (PlaceSelection) -> Unit,
    onLocationSelected: (LatLng) -> Unit,
    onAddressChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    // Alto del campo de búsqueda (sin sugerencias: abrirlas no debe mover el mapa) y
    // de la tarjeta de referencia, para el padding del mapa.
    var searchFieldHeight by remember { mutableIntStateOf(0) }
    var referenceHeight by remember { mutableIntStateOf(0) }
    val margin = ElDraftTheme.spacing.md
    val panelPadding = ElDraftTheme.spacing.md

    val minMap = ElDraftTheme.size.minTouchTarget
    BoxWithConstraints(modifier) {
        // Alto entre encabezado y barra (la barra ya incluye el teclado).
        val area = maxHeight - contentPadding.calculateTopPadding() - contentPadding.calculateBottomPadding()
        // Si no caben buscador + referencia con un poco de mapa entre ambos (horizontal
        // con teclado), los paneles se apilan en una columna con scroll: el campo con
        // foco se mantiene a la vista y ninguno se aplasta a 0. Los altos medidos no
        // dependen del modo, así que no oscila.
        val needed = margin * 3 + panelPadding * 2 + minMap +
            with(density) { (searchFieldHeight + referenceHeight).toDp() }
        val stacked = area < needed

        LocationPickerMap(
            cameraPositionState = cameraPositionState,
            selectedLocation = selectedLocation,
            onLocationSelected = onLocationSelected,
            modifier = Modifier.fillMaxSize(),
            contentPadding = if (stacked) contentPadding else PaddingValues(
                start = contentPadding.calculateStartPadding(layoutDirection),
                end = contentPadding.calculateEndPadding(layoutDirection),
                top = contentPadding.calculateTopPadding() + margin + panelPadding * 2 +
                    with(density) { searchFieldHeight.toDp() },
                bottom = contentPadding.calculateBottomPadding() + margin +
                    with(density) { referenceHeight.toDp() },
            ),
        )

        val gapPx = with(density) { margin.roundToPx() }
        Layout(
            content = {
                // La referencia va primero: en el modo normal la búsqueda se dibuja
                // encima, así sus sugerencias tapan la referencia y no al revés.
                FloatingPanel(
                    Modifier
                        .fillMaxWidth()
                        .onSizeChanged { referenceHeight = it.height },
                ) {
                    // Sin cancha marcada, la tarjeta explica cómo marcarla (en vez de la
                    // línea de coordenadas, que no le decía nada al organizador).
                    if (selectedLocation == null) {
                        Text(
                            stringResource(R.string.create_location_placeholder),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
                        )
                    }
                    OutlinedTextField(
                        value = addressText,
                        onValueChange = onAddressChange,
                        label = { Text(stringResource(R.string.create_reference_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                FloatingPanel(Modifier.fillMaxWidth()) {
                    PlaceAutocompleteField(
                        onPlaceSelected = onPlaceSelected,
                        modifier = Modifier.fillMaxWidth(),
                        fieldModifier = Modifier.onSizeChanged { searchFieldHeight = it.height },
                    )
                }
            },
            // Mismo nodo en los dos modos (solo cambia el scroll): al pasar de uno a
            // otro con el teclado abierto, el campo no pierde el foco.
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .then(if (stacked) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(margin),
        ) { measurables, constraints ->
            val (reference, search) = measurables
            val loose = constraints.copy(minHeight = 0)
            val referencePlaceable = reference.measure(loose)
            if (!stacked && constraints.hasBoundedHeight) {
                // Búsqueda arriba (con todo el alto para sus sugerencias) y referencia abajo.
                val searchPlaceable = search.measure(loose)
                layout(constraints.maxWidth, constraints.maxHeight) {
                    referencePlaceable.place(0, constraints.maxHeight - referencePlaceable.height)
                    searchPlaceable.place(0, 0, zIndex = 1f)
                }
            } else {
                // Apilados: búsqueda y debajo la referencia, dentro del scroll.
                val searchPlaceable = search.measure(loose.copy(maxHeight = Constraints.Infinity))
                val height = searchPlaceable.height + gapPx + referencePlaceable.height
                layout(constraints.maxWidth, height) {
                    searchPlaceable.place(0, 0)
                    referencePlaceable.place(0, searchPlaceable.height + gapPx)
                }
            }
        }
    }
}
