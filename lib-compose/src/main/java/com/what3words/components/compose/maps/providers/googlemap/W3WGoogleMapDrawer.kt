package com.what3words.components.compose.maps.providers.googlemap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.GoogleMapComposable
import com.google.maps.android.compose.GroundOverlay
import com.google.maps.android.compose.GroundOverlayPosition
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.what3words.components.compose.maps.W3WMapDefaults
import com.what3words.components.compose.maps.extensions.contains
import com.what3words.components.compose.maps.extensions.id
import com.what3words.components.compose.maps.mapper.toGoogleLatLng
import com.what3words.components.compose.maps.models.W3WMarker
import com.what3words.components.compose.maps.models.W3WMarkerColor
import com.what3words.components.compose.maps.state.W3WMapState
import com.what3words.components.compose.maps.utils.getFillGridMarkerBitmap
import com.what3words.components.compose.maps.utils.getMarkerBitmap
import com.what3words.components.compose.maps.utils.getPinBitmap
import com.what3words.core.types.domain.W3WAddress
import com.what3words.core.types.geometry.W3WCoordinates
import com.what3words.design.library.ui.extensions.toFloatPx
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toPersistentList

/**
 * A composable function that draws What3Words component support:
 * the grid lines, markers, and selected address on a Google Map.
 *
 * @param state The [W3WMapState] object that holds the state of the map, including grid lines configuration.
 * @param mapConfig The [W3WMapDefaults.MapConfig] object that holds the configuration for the map, including styling options.
 * @param mapColor The [W3WMapDefaults.MapColor] styling used for markers and grid lines.
 * @param onMarkerClicked Callback invoked when a marker is tapped.
 * @param onGridDrawn Callback invoked when the grid overlay is rendered.
 *
 */
@Composable
@GoogleMapComposable
fun W3WGoogleMapDrawer(
    state: W3WMapState,
    mapConfig: W3WMapDefaults.MapConfig,
    mapColor: W3WMapDefaults.MapColor,
    onMarkerClicked: (W3WMarker) -> Unit,
    onGridDrawn: (() -> Unit)? = null,
) {
    state.cameraState?.let { cameraState ->
        val shouldDrawGrid = remember(mapConfig, cameraState.getZoomLevel()) {
            derivedStateOf {
                mapConfig.gridLineConfig.isGridEnabled && cameraState.getZoomLevel() >= mapConfig.gridLineConfig.zoomSwitchLevel
            }
        }

        if (shouldDrawGrid.value) {
            // Draw grid lines
            W3WGoogleMapDrawGridLines(
                verticalLines = state.gridLines.verticalLines,
                horizontalLines = state.gridLines.horizontalLines,
                gridLineColor = mapColor.gridLineColor,
                gridLineWidth = mapConfig.gridLineConfig.gridLineWidth,
                onGridDrawn = onGridDrawn,
            )
        }


        /**
         * Pins (zoomed out) accumulate as the camera brings markers into view, so moving the
         * camera only ever adds pins. Filled squares (zoomed in) are the markers inside the
         * current grid bound only, which keeps the number of ground overlays small.
         *
         * Each pin and square is keyed by its square id, so a marker entering or leaving the list
         * never hands its native object, position or colour to a neighbour.
         */
        if (state.markers.isNotEmpty()) {
            val drawZoomIn = cameraState.getZoomLevel() >= mapConfig.gridLineConfig.zoomSwitchLevel
            var visibleMarkers by remember {
                mutableStateOf<ImmutableList<W3WMarker>>(
                    persistentListOf()
                )
            }

            LaunchedEffect(cameraState.gridBound, state.markers) {
                val current = state.markers.toHashSet()
                val kept = visibleMarkers.filter { it in current }
                val keptSet = kept.toHashSet()
                val added = cameraState.gridBound?.let { bound ->
                    state.markers.filter { bound.contains(it.center) && it !in keptSet }
                }.orEmpty()
                visibleMarkers = (kept + added).toImmutableList()
            }

            val markersInBound = remember(state.markers, cameraState.gridBound, drawZoomIn) {
                val bound = cameraState.gridBound
                if (drawZoomIn && bound != null) {
                    state.markers.filter { bound.contains(it.center) }.toImmutableList()
                } else {
                    persistentListOf()
                }
            }

            //Draw the markers
            W3WGoogleMapDrawMarkers(
                defaultMarkerColor = mapColor.markerColors.defaultMarkerColor,
                zoomLevel = cameraState.getZoomLevel(),
                zoomSwitchLevel = mapConfig.gridLineConfig.zoomSwitchLevel,
                markers = if (drawZoomIn) markersInBound else visibleMarkers,
                selectedAddress = state.selectedAddress,
                onMarkerClicked = onMarkerClicked
            )
        }

        if (state.selectedAddress != null) {
            val markersInSelectedAddress by remember(state.selectedAddress, state.markers) {
                mutableStateOf(state.markers.filter {
                    it.square == state.selectedAddress.square
                }.toPersistentList())
            }

            //Draw the selected address
            W3WGoogleMapDrawSelectedAddress(
                markerColors = mapColor.markerColors,
                zoomLevel = cameraState.getZoomLevel(),
                zoomSwitchLevel = mapConfig.gridLineConfig.zoomSwitchLevel,
                selectedAddress = state.selectedAddress,
                markersInSelectedAddress = markersInSelectedAddress,
                gridLineWidth = mapConfig.gridLineConfig.gridLineWidth
            )
        }
    }
}

/**
 * Renders grid lines on a Google Map.
 *
 * This composable function draws the what3words grid overlay on the map, consisting of both
 * horizontal and vertical lines that form the what3words square boundaries. The grid lines
 * provide visual reference for the what3words addressing system's geographic divisions.
 *
 * @param verticalLines List of coordinates representing vertical grid lines
 * @param horizontalLines List of coordinates representing horizontal grid lines
 * @param gridLineColor Color to use when drawing the grid lines
 * @param gridLineWidth Width of the rendered grid lines
 * @param onGridDrawn Callback invoked after grid lines are rendered
 */
@Composable
@GoogleMapComposable
fun W3WGoogleMapDrawGridLines(
    verticalLines: List<W3WCoordinates>,
    horizontalLines: List<W3WCoordinates>,
    gridLineColor: Color,
    gridLineWidth: Dp,
    onGridDrawn: (() -> Unit)? = null,
) {
    val currentOnGridDrawn by rememberUpdatedState(onGridDrawn)

    val horizontalPolylines = remember(horizontalLines) {
        horizontalLines.map { LatLng(it.lat, it.lng) }
    }

    val verticalPolylines = remember(verticalLines) {
        verticalLines.map { LatLng(it.lat, it.lng) }
    }

    LaunchedEffect(Unit) {
        currentOnGridDrawn?.invoke()
    }

    Polyline(
        points = horizontalPolylines,
        color = gridLineColor,
        width = gridLineWidth.toFloatPx(),
        clickable = false,
        zIndex = 1f
    )

    Polyline(
        points = verticalPolylines,
        color = gridLineColor,
        width = gridLineWidth.toFloatPx(),
        clickable = false,
        zIndex = 1f
    )
}


/**
 * Renders the selected what3words address on a Google Map.
 *
 * This composable handles the display of the selected address, switching between
 * zoom in and zoom out rendering modes based on the current zoom level.
 *
 * @param markerColors Configuration for marker colors
 * @param zoomLevel Current zoom level of the map
 * @param zoomSwitchLevel Zoom level at which to switch between detail modes
 * @param selectedAddress The currently selected what3words address
 * @param markersInSelectedAddress List of markers that exist in the selected address's square
 * @param gridLineWidth The base width for grid lines. Used to calculate the outline width when zoomed in.
 */
@Composable
@GoogleMapComposable
fun W3WGoogleMapDrawSelectedAddress(
    markerColors: W3WMapDefaults.MarkerColors,
    zoomLevel: Float,
    zoomSwitchLevel: Float,
    selectedAddress: W3WAddress,
    markersInSelectedAddress: ImmutableList<W3WMarker>,
    gridLineWidth: Dp,
) {
    val drawZoomIn = remember(zoomLevel) {
        derivedStateOf {
            zoomLevel >= zoomSwitchLevel
        }
    }

    if (drawZoomIn.value) {
        val gridLineWidthInPixels = gridLineWidth.toFloatPx()

        val gridLineWidth = remember(zoomLevel) {
            derivedStateOf {
                getSelectedGridWidth(zoomLevel, gridLineWidthInPixels)
            }
        }

        DrawZoomInSelectedAddress(
            selectedMarkerColor = markerColors.selectedColor,
            gridLineWidth = gridLineWidth.value,
            selectedAddress = selectedAddress,
        )
    } else {
        DrawZoomOutSelectedAddress(markerColors, selectedAddress, markersInSelectedAddress)
    }
}


/**
 * Renders a selected what3words address when zoomed out.
 *
 * This composable displays a marker at the center of the selected address. It uses
 * different colors based on whether there are markers within the selected square.
 *
 * @param markerColors Configuration for marker colors
 * @param selectedAddress The currently selected what3words address
 * @param markersInSelectedSquare List of markers that exist in the selected square
 */
@Composable
@GoogleMapComposable
private fun DrawZoomOutSelectedAddress(
    markerColors: W3WMapDefaults.MarkerColors,
    selectedAddress: W3WAddress,
    markersInSelectedSquare: ImmutableList<W3WMarker>
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density

    val color = when (markersInSelectedSquare.size) {
        0 -> markerColors.selectedZoomOutColor
        1 -> markersInSelectedSquare.first().color
        else -> markerColors.defaultMarkerColor
    }

    val markerState = rememberUpdatedMarkerState(selectedAddress.center!!.toGoogleLatLng())

    LaunchedEffect(selectedAddress.center) {
        markerState.position = selectedAddress.center!!.toGoogleLatLng()
    }

    val icon =
        BitmapDescriptorFactory.fromBitmap(
            getMarkerBitmap(
                context,
                density,
                color
            )
        )

    Marker(
        state = markerState,
        icon = icon,
        zIndex = 1f,
        anchor = Offset(0.5f, 0.8f)
    )
}


/**
 * Renders a selected what3words address when zoomed in.
 *
 * This composable draws an outline around the selected what3words square using a polyline.
 *
 * @param selectedMarkerColor Color for the selected square's outline
 * @param selectedAddress The currently selected what3words address
 * @param gridLineWidth Width of the outline around the selected square
 */
@Composable
@GoogleMapComposable
private fun DrawZoomInSelectedAddress(
    selectedMarkerColor: Color,
    selectedAddress: W3WAddress,
    gridLineWidth: Float
) {
    selectedAddress.square?.let { square ->
        Polyline(
            points = listOf(
                LatLng(
                    square.northeast.lat,
                    square.southwest.lng
                ),
                LatLng(
                    square.northeast.lat,
                    square.northeast.lng
                ),
                LatLng(
                    square.southwest.lat,
                    square.northeast.lng
                ),
                LatLng(
                    square.southwest.lat,
                    square.southwest.lng
                ),
                LatLng(
                    square.northeast.lat,
                    square.southwest.lng
                )
            ),
            color = selectedMarkerColor,
            width = gridLineWidth,
            clickable = false,
            zIndex = 1f
        )
    }
}


/**
 * Renders markers and the selected address on a Google Map.
 *
 * This composable function handles drawing all markers and the selected address,
 * switching between zoom in and zoom out rendering modes based on the current zoom level.
 *
 * @param defaultMarkerColor Default color for markers
 * @param zoomLevel Current zoom level of the map
 * @param zoomSwitchLevel Zoom level at which to switch between detail modes
 * @param markers List of all markers to display
 * @param selectedAddress Currently selected what3words address, if any
 * @param onMarkerClicked Callback invoked when a marker is clicked
 */
@Composable
@GoogleMapComposable
fun W3WGoogleMapDrawMarkers(
    defaultMarkerColor: W3WMarkerColor,
    zoomLevel: Float,
    zoomSwitchLevel: Float,
    markers: ImmutableList<W3WMarker>,
    selectedAddress: W3WAddress?,
    onMarkerClicked: (W3WMarker) -> Unit
) {
    val drawZoomIn = remember(zoomLevel) {
        derivedStateOf {
            zoomLevel >= zoomSwitchLevel
        }
    }

    val zoomOutMarkers = remember(markers, selectedAddress) {
        derivedStateOf {
            selectedAddress?.let {
                markers.filter { it.square != selectedAddress.square }.toImmutableList()
            } ?: run {
                markers
            }
        }
    }

    // Hoisted above the branch so crossing the grid level does not redraw every bitmap.
    val squareBitmapCache = remember { mutableMapOf<Long, BitmapDescriptor>() }
    val pinBitmapCache = remember { mutableMapOf<Long, BitmapDescriptor>() }

    if (drawZoomIn.value) {
        DrawZoomInMarkers(
            defaultMarkerColor = defaultMarkerColor,
            markers = markers,
            bitmapCache = squareBitmapCache,
            onMarkerClicked = onMarkerClicked
        )
    } else {
        DrawZoomOutMarkers(
            defaultMarkerColor = defaultMarkerColor,
            markers = zoomOutMarkers.value,
            bitmapCache = pinBitmapCache,
            onMarkerClicked = onMarkerClicked
        )
    }
}


/**
 * Renders markers on a Google Map when zoomed in.
 *
 * This composable draws filled markers at a higher zoom level, using ground overlays to
 * highlight entire what3words squares. When multiple markers share the same square,
 * it uses a default color to indicate multiple points of interest.
 *
 * @param defaultMarkerColor The default color to use for squares with multiple markers
 * @param markers The list of markers to display on the map
 */
@Composable
private fun DrawZoomInMarkers(
    defaultMarkerColor: W3WMarkerColor,
    markers: ImmutableList<W3WMarker>,
    bitmapCache: MutableMap<Long, BitmapDescriptor>,
    onMarkerClicked: (W3WMarker) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density

    val markersBySquareId by remember(markers) {
        mutableStateOf(markers.groupBy { it.square.id })
    }

    markersBySquareId.forEach { (squareId, markers) ->
        val color =
            if (markers.size == 1) markers.first().color else defaultMarkerColor

        val icon = bitmapCache.getOrPut(color.id) {
            BitmapDescriptorFactory.fromBitmap(
                getFillGridMarkerBitmap(
                    context,
                    density,
                    color
                )
            )
        }

        val marker = markers.first() // Get the information from the first marker in the list
        key(squareId) {
            GroundOverlay(
                position = GroundOverlayPosition.create(
                    LatLngBounds(
                        LatLng(
                            marker.square.southwest.lat,
                            marker.square.southwest.lng
                        ),
                        LatLng(marker.square.northeast.lat, marker.square.northeast.lng)
                    )
                ),
                image = icon,
                onClick = {
                    onMarkerClicked(marker)
                },
                clickable = true
            )
        }
    }
}


/**
 * Renders markers on a Google Map when zoomed out.
 *
 * This composable draws markers at a lower zoom level, using pin icons to represent
 * what3words addresses. When multiple markers share the same square, it uses a default
 * color to indicate multiple points of interest.
 *
 * @param defaultMarkerColor The default color to use for markers with multiple items
 * @param markers The list of markers to display on the map
 * @param onMarkerClicked Callback invoked when a marker is clicked
 */
@Composable
private fun DrawZoomOutMarkers(
    defaultMarkerColor: W3WMarkerColor,
    markers: ImmutableList<W3WMarker>,
    bitmapCache: MutableMap<Long, BitmapDescriptor>,
    onMarkerClicked: (W3WMarker) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val currentOnMarkerClicked by rememberUpdatedState(onMarkerClicked)

    val markersBySquareId by remember(markers) {
        mutableStateOf(markers.groupBy { it.square.id })
    }

    markersBySquareId.forEach { (squareId, markers) ->
        val color =
            if (markers.size == 1) markers.first().color else defaultMarkerColor

        val marker = markers.first() // Get the information from the first marker in the list
        val icon = bitmapCache.getOrPut(color.id) {
            BitmapDescriptorFactory.fromBitmap(
                getPinBitmap(
                    context,
                    density * marker.zoomOutScale,
                    color
                )
            )
        }

        key(squareId) {
            val position = LatLng(marker.center.lat, marker.center.lng)
            val state = rememberUpdatedMarkerState(position)

            Marker(
                state = state,
                icon = icon,
                onClick = {
                    currentOnMarkerClicked(marker)
                    true
                },
                anchor = Offset(0.5f, 0.5f)
            )
        }
    }
}

/**
 * Remembers and updates a MarkerState with the given position.
 *
 * This is a workaround solution for issues with the standard rememberMarkerState() function.
 * It creates a MarkerState instance and updates its position to ensure proper rendering.
 *
 * @param newPosition The LatLng position for the marker
 * @return A MarkerState object with the updated position
 */
@Composable
fun rememberUpdatedMarkerState(newPosition: LatLng) =
    remember { MarkerState(position = newPosition) }
        .apply { position = newPosition }


/**
 * Calculates the appropriate width for the selected grid outline based on the zoom level.
 *
 * This function adjusts the grid line width according to the current zoom level
 * to ensure the selected square outline is clearly visible at different scales.
 * The outline becomes thicker at higher zoom levels.
 *
 * @param zoomLevel The current map zoom level.
 * @param gridLineWidth The base width of the grid line in pixels.
 * @return The calculated width for the selected grid outline in pixels.
 */
private fun getSelectedGridWidth(zoomLevel: Float, gridLineWidth: Float): Float {
    return gridLineWidth * if (zoomLevel < 19) {
        1f
    } else {
        1.5f
    }
}