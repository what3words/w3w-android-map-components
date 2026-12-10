package com.what3words.components.compose.maps.providers.mapbox

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.google.gson.JsonPrimitive
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.LineString
import com.mapbox.geojson.MultiLineString
import com.mapbox.geojson.Point
import com.mapbox.geojson.Polygon
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.extension.compose.MapboxMapComposable
import com.mapbox.maps.extension.compose.annotation.generated.PointAnnotation
import com.mapbox.maps.extension.compose.annotation.generated.PointAnnotationGroup
import com.mapbox.maps.extension.compose.annotation.rememberIconImage
import com.mapbox.maps.extension.compose.style.ColorValue
import com.mapbox.maps.extension.compose.style.DoubleValue
import com.mapbox.maps.extension.compose.style.layers.generated.LineCapValue
import com.mapbox.maps.extension.compose.style.layers.generated.LineJoinValue
import com.mapbox.maps.extension.compose.style.layers.generated.LineLayer
import com.mapbox.maps.extension.compose.style.layers.generated.LineLayerState
import com.mapbox.maps.extension.compose.style.layers.generated.FillLayer
import com.mapbox.maps.extension.compose.style.layers.generated.FillLayerState
import com.mapbox.maps.extension.compose.style.sources.GeoJSONData
import com.mapbox.maps.extension.compose.style.sources.generated.GeoJsonSourceState
import com.mapbox.maps.extension.style.expressions.generated.Expression
import com.mapbox.maps.extension.style.layers.properties.generated.IconAnchor
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationOptions
import com.what3words.components.compose.maps.W3WMapDefaults
import com.what3words.components.compose.maps.extensions.contains
import com.what3words.components.compose.maps.extensions.id
import com.what3words.components.compose.maps.extensions.toGridSegments
import com.what3words.components.compose.maps.models.W3WMarker
import com.what3words.components.compose.maps.models.W3WMarkerColor
import com.what3words.components.compose.maps.state.W3WMapState
import com.what3words.components.compose.maps.utils.getMarkerBitmap
import com.what3words.components.compose.maps.utils.getPinBitmap
import com.what3words.core.types.domain.W3WAddress
import com.what3words.core.types.geometry.W3WCoordinates
import com.what3words.core.types.geometry.W3WRectangle
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Main drawer component for rendering what3words elements on a Mapbox map.
 *
 * This composable handles the rendering of all what3words visual elements including grid lines,
 * markers, and selected addresses. It manages rendering optimization with progressive loading
 * of markers based on the current viewport.
 *
 * @param state The current state of the what3words map
 * @param mapConfig Configuration settings for the map
 * @param mapColor Color settings for map elements
 * @param onMarkerClicked Callback invoked when a marker is clicked
 * @param onGridDrawn Callback invoked when the grid overlay is rendered
 */
@Composable
@MapboxMapComposable
fun W3WMapBoxDrawer(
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
            W3WMapBoxDrawGridLines(
                verticalLines = state.gridLines.verticalLines,
                horizontalLines = state.gridLines.horizontalLines,
                gridLineColor = mapColor.gridLineColor,
                gridLineWidth = mapConfig.gridLineConfig.gridLineWidth,
                onGridDrawn = onGridDrawn,
            )
        }

        /**
         * Pins (zoomed out) accumulate as the camera brings markers into view. The pin group
         * deletes and recreates every pin whenever its list changes, so the list only grows as
         * new markers come into view and never resets while zooming.
         *
         * Filled squares (zoomed in) are a single layer over one data source, so they take every
         * marker and do not depend on the camera at all.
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

            W3WMapBoxDrawMarkers(
                defaultMarkerColor = mapColor.markerColors.defaultMarkerColor,
                zoomLevel = cameraState.getZoomLevel(),
                zoomSwitchLevel = mapConfig.gridLineConfig.zoomSwitchLevel,
                markers = if (drawZoomIn) state.markers else visibleMarkers,
                selectedAddress = state.selectedAddress,
                onMarkerClicked = onMarkerClicked
            )
        }

        if (state.selectedAddress != null) {
            val markersInSelectedSquare by remember(state.selectedAddress, state.markers) {
                mutableStateOf(state.markers.filter {
                    it.square == state.selectedAddress.square
                }
                    .toPersistentList())
            }

            //Draw the selected address
            W3WMapBoxDrawSelectedAddress(
                markerColors = mapColor.markerColors,
                zoomLevel = cameraState.getZoomLevel(),
                zoomSwitchLevel = mapConfig.gridLineConfig.zoomSwitchLevel,
                selectedAddress = state.selectedAddress,
                markersInSelectedSquare = markersInSelectedSquare,
                gridLineWidth = mapConfig.gridLineConfig.gridLineWidth
            )
        }
    }
}

/**
 * Renders grid lines on a Mapbox map.
 *
 * This composable draws the what3words grid overlay consisting of horizontal and vertical
 * lines that form the what3words square boundaries.
 *
 * @param verticalLines Vertical grid line endpoints, each consecutive pair being one line
 * @param horizontalLines Horizontal grid line endpoints, each consecutive pair being one line
 * @param gridLineColor Color to use when drawing the grid lines
 * @param gridLineWidth Width of the rendered grid lines
 * @param onGridDrawn Callback invoked after grid lines are rendered
 */
@Composable
@MapboxMapComposable
fun W3WMapBoxDrawGridLines(
    verticalLines: List<W3WCoordinates>,
    horizontalLines: List<W3WCoordinates>,
    gridLineColor: Color,
    gridLineWidth: Dp,
    onGridDrawn: (() -> Unit)? = null,
) {
    val currentOnGridDrawn by rememberUpdatedState(onGridDrawn)

    val verticalSourceState = remember(verticalLines) {
        GeoJsonSourceState(
            sourceId = "vertical-grid-source"
        ).apply {
            data = GeoJSONData(
                FeatureCollection.fromFeatures(
                    listOf(
                        Feature.fromGeometry(
                            MultiLineString.fromLngLats(
                                verticalLines.toGridSegments().map { segment ->
                                    segment.map { Point.fromLngLat(it.lng, it.lat) }
                                }
                            )
                        )
                    )
                ).toJson()
            )
        }
    }

    val horizontalSourceState = remember(horizontalLines) {
        GeoJsonSourceState(
            sourceId = "horizontal-grid-source"
        ).apply {
            data = GeoJSONData(
                FeatureCollection.fromFeatures(
                    listOf(
                        Feature.fromGeometry(
                            MultiLineString.fromLngLats(
                                horizontalLines.toGridSegments().map { segment ->
                                    segment.map { Point.fromLngLat(it.lng, it.lat) }
                                }
                            )
                        )
                    )
                ).toJson()
            )
        }
    }

    val lineLayerState = remember(gridLineColor, gridLineWidth) {
        LineLayerState().apply {
            lineOcclusionOpacity = DoubleValue(0.0)
            lineEmissiveStrength = DoubleValue(1.0)
            lineWidth = DoubleValue(gridLineWidth.value.toDouble())
            lineColor = ColorValue(gridLineColor)
        }
    }

    LaunchedEffect(Unit) {
        currentOnGridDrawn?.invoke()
    }

    // Add line layers for vertical lines
    LineLayer(
        sourceState = verticalSourceState,
        lineLayerState = lineLayerState,
    )

    // Add line layers for horizontal lines
    LineLayer(
        sourceState = horizontalSourceState,
        lineLayerState = lineLayerState,
    )
}


/**
 * Renders the selected what3words address on a Mapbox map.
 *
 * This composable handles the display of the selected address, switching between
 * zoom in and zoom out rendering modes based on the current zoom level.
 *
 * @param markerColors Configuration for marker colors
 * @param zoomLevel Current zoom level of the map
 * @param zoomSwitchLevel Zoom level at which to switch between detail modes
 * @param selectedAddress The currently selected what3words address
 * @param markersInSelectedSquare List of markers that exist in the selected square
 */
@Composable
@MapboxMapComposable
fun W3WMapBoxDrawSelectedAddress(
    markerColors: W3WMapDefaults.MarkerColors,
    zoomLevel: Float,
    zoomSwitchLevel: Float,
    selectedAddress: W3WAddress,
    markersInSelectedSquare: ImmutableList<W3WMarker>,
    gridLineWidth: Dp,
) {
    val drawZoomIn = remember(zoomLevel) {
        derivedStateOf {
            zoomLevel >= zoomSwitchLevel
        }
    }

    if (drawZoomIn.value) {
        val gridLineWidth = remember(zoomLevel) {
            derivedStateOf {
                getSelectedGridWidth(zoomLevel, gridLineWidth.value)
            }
        }

        DrawZoomInSelectedAddress(
            selectedMarkerColor = markerColors.selectedColor,
            gridLineWidth = gridLineWidth.value,
            selectedAddress = selectedAddress,
        )
    } else {
        DrawZoomOutSelectedAddress(
            markerColors,
            selectedAddress,
            markersInSelectedSquare
        )
    }
}

/**
 * Renders markers on a Mapbox map.
 *
 * This composable function handles drawing all markers, switching between zoom in and zoom out
 * rendering modes based on the current zoom level.
 *
 * @param defaultMarkerColor Default color for markers
 * @param zoomLevel Current zoom level of the map
 * @param zoomSwitchLevel Zoom level at which to switch between detail modes
 * @param markers List of all markers to display
 * @param selectedAddress Currently selected what3words address, if any
 * @param onMarkerClicked Callback invoked when a marker is clicked
 */
@Composable
@MapboxMapComposable
fun W3WMapBoxDrawMarkers(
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

    // Hoisted above the branch so crossing the grid level does not redraw every pin bitmap.
    val pinBitmapCache = remember { mutableMapOf<Long, Bitmap>() }

    if (drawZoomIn.value) {
        DrawZoomInMarkers(
            defaultMarkerColor,
            markers,
            onMarkerClicked,
        )
    } else {
        DrawZoomOutMarkers(
            defaultMarkerColor,
            zoomOutMarkers.value,
            pinBitmapCache,
            onMarkerClicked,
        )
    }
}

/**
 * Renders markers on a Mapbox map when zoomed out.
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
@MapboxMapComposable
private fun DrawZoomOutMarkers(
    defaultMarkerColor: W3WMarkerColor,
    markers: ImmutableList<W3WMarker>,
    bitmapCache: MutableMap<Long, Bitmap>,
    onMarkerClicked: (W3WMarker) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val currentOnMarkerClicked by rememberUpdatedState(onMarkerClicked)

    val markersBySquareId by remember(markers) {
        mutableStateOf(markers.groupBy { it.square.id })
    }

    val annotations = remember(markers) {
        markersBySquareId.keys.map { squareId ->
            val color = if (markersBySquareId[squareId]!!.size == 1) markersBySquareId[squareId]!!
                .first().color else defaultMarkerColor

            val marker = markersBySquareId[squareId]!!.first() // Get the information from the first marker in the list
            val bitmap = bitmapCache.getOrPut(color.id) {
                getPinBitmap(
                    context,
                    density * marker.zoomOutScale,
                    color
                )
            }

            PointAnnotationOptions()
                .withPoint(Point.fromLngLat(marker.center.lng, marker.center.lat))
                .withIconImage(bitmap)
                .withData(JsonPrimitive(squareId))
        }
    }

    PointAnnotationGroup(
        annotations = annotations,
    ) {
        interactionsState.onClicked { it ->
            val squareId = it.getData()?.asLong
            val marker = markers.find { it.square.id == squareId }
            marker?.let(currentOnMarkerClicked)
            true
        }
        iconEmissiveStrength = 1.0
        iconAllowOverlap = true
    }
}

/**
 * Renders markers on a Mapbox map when zoomed in.
 *
 * Every square is drawn by one fill layer (its colour) and one line layer (its slashes), each
 * over a single data source. A layer per square made the map add hundreds of sources at once
 * when crossing the grid level, which froze it and kept it from ever going idle.
 * When multiple markers share the same square, it uses a default color.
 *
 * @param defaultMarkerColor The default color to use for squares with multiple markers
 * @param markers The list of markers to display on the map
 */
@OptIn(MapboxExperimental::class)
@Composable
@MapboxMapComposable
private fun DrawZoomInMarkers(
    defaultMarkerColor: W3WMarkerColor,
    markers: ImmutableList<W3WMarker>,
    onMarkerClicked: (W3WMarker) -> Unit
) {
    val currentOnMarkerClicked by rememberUpdatedState(onMarkerClicked)
    val currentMarkers by rememberUpdatedState(markers)

    val squaresSource = remember { GeoJsonSourceState(sourceId = ZOOM_IN_SQUARES_SOURCE_ID) }
    val slashesSource = remember { GeoJsonSourceState(sourceId = ZOOM_IN_SLASHES_SOURCE_ID) }

    LaunchedEffect(markers, defaultMarkerColor) {
        val squares = ArrayList<Feature>()
        val slashes = ArrayList<Feature>()
        markers.groupBy { it.square.id }.forEach { (squareId, squareMarkers) ->
            val color = if (squareMarkers.size == 1) squareMarkers.first().color else defaultMarkerColor
            val square = squareMarkers.first().square
            squares += square.toSquareFeature(squareId, color)
            slashes += square.toSlashFeatures(color)
        }
        squaresSource.data = GeoJSONData(squares)
        slashesSource.data = GeoJSONData(slashes)
    }

    FillLayer(
        sourceState = squaresSource,
        layerId = ZOOM_IN_SQUARES_LAYER_ID,
        fillLayerState = remember {
            FillLayerState().apply {
                fillColor = ColorValue(Expression.toColor(Expression.get(PROPERTY_BACKGROUND)))
                fillEmissiveStrength = DoubleValue(1.0)
                interactionsState.onClicked { feature, _ ->
                    val squareId = feature.originalFeature.getStringProperty(PROPERTY_SQUARE_ID)
                    val marker = currentMarkers.firstOrNull { it.square.id.toString() == squareId }
                    marker?.let(currentOnMarkerClicked)
                    marker != null
                }
            }
        }
    )

    LineLayer(
        sourceState = slashesSource,
        layerId = ZOOM_IN_SLASHES_LAYER_ID,
        lineLayerState = remember {
            LineLayerState().apply {
                lineColor = ColorValue(Expression.toColor(Expression.get(PROPERTY_SLASH)))
                lineCap = LineCapValue.ROUND
                lineEmissiveStrength = DoubleValue(1.0)
                lineOcclusionOpacity = DoubleValue(0.0)
                // A square's on-screen size doubles with every zoom level, so the slash width
                // (stored at zoom 0) does too.
                lineWidth = DoubleValue(
                    Expression.interpolate {
                        exponential { literal(2.0) }
                        zoom()
                        stop {
                            literal(0.0)
                            get(PROPERTY_SLASH_WIDTH)
                        }
                        stop {
                            literal(MAX_ZOOM)
                            product {
                                get(PROPERTY_SLASH_WIDTH)
                                literal(2.0.pow(MAX_ZOOM))
                            }
                        }
                    }
                )
            }
        }
    )
}

private fun W3WRectangle.toSquareFeature(squareId: Long, color: W3WMarkerColor): Feature {
    val ring = listOf(
        Point.fromLngLat(southwest.lng, northeast.lat),
        Point.fromLngLat(northeast.lng, northeast.lat),
        Point.fromLngLat(northeast.lng, southwest.lat),
        Point.fromLngLat(southwest.lng, southwest.lat),
        Point.fromLngLat(southwest.lng, northeast.lat),
    )
    return Feature.fromGeometry(Polygon.fromLngLats(listOf(ring))).apply {
        // As a string: a Long id does not survive the double that GeoJSON numbers become.
        addStringProperty(PROPERTY_SQUARE_ID, squareId.toString())
        addStringProperty(PROPERTY_BACKGROUND, color.background.toCssRgba())
    }
}

/**
 * The three slashes of the filled-square marker, as lines in the square's own coordinates.
 * The geometry follows `path_fill_grid_marker_slashes` (a 32-unit box): each slash is a capsule,
 * drawn here as its centre line with a round cap.
 */
private fun W3WRectangle.toSlashFeatures(color: W3WMarkerColor): List<Feature> {
    val width = northeast.lng - southwest.lng
    val height = northeast.lat - southwest.lat
    fun point(x: Double, y: Double) = Point.fromLngLat(
        southwest.lng + width * x / SLASH_BOX,
        northeast.lat - height * y / SLASH_BOX,
    )
    // Logical pixels at zoom 0: the map is 512 px wide at zoom 0 and spans 360 degrees.
    val slashWidth = width / 360.0 * MAPBOX_TILE_SIZE * SLASH_WIDTH / SLASH_BOX
    val slash = color.slash.toCssRgba()
    return SLASH_CENTRE_LINES.map { (top, bottom) ->
        Feature.fromGeometry(
            LineString.fromLngLats(listOf(point(top.first, top.second), point(bottom.first, bottom.second)))
        ).apply {
            addStringProperty(PROPERTY_SLASH, slash)
            addNumberProperty(PROPERTY_SLASH_WIDTH, slashWidth)
        }
    }
}

private fun Color.toCssRgba(): String =
    "rgba(${(red * 255).roundToInt()}, ${(green * 255).roundToInt()}, ${(blue * 255).roundToInt()}, $alpha)"

private const val ZOOM_IN_SQUARES_SOURCE_ID = "w3w-zoom-in-squares-source"
private const val ZOOM_IN_SLASHES_SOURCE_ID = "w3w-zoom-in-slashes-source"
private const val ZOOM_IN_SQUARES_LAYER_ID = "w3w-zoom-in-squares-layer"
private const val ZOOM_IN_SLASHES_LAYER_ID = "w3w-zoom-in-slashes-layer"
private const val PROPERTY_SQUARE_ID = "squareId"
private const val PROPERTY_BACKGROUND = "background"
private const val PROPERTY_SLASH = "slash"
private const val PROPERTY_SLASH_WIDTH = "slashWidth"
private const val MAPBOX_TILE_SIZE = 512.0
private const val MAX_ZOOM = 24.0
private const val SLASH_BOX = 32.0
private const val SLASH_WIDTH = 2.07

// Top and bottom centre points of each slash, in the 32-unit box of the marker path.
private val SLASH_CENTRE_LINES = listOf(
    (12.83 to 10.78) to (9.03 to 21.21),
    (17.89 to 10.79) to (14.09 to 21.22),
    (22.97 to 10.79) to (19.17 to 21.21),
)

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
@MapboxMapComposable
private fun DrawZoomOutSelectedAddress(
    markerColors: W3WMapDefaults.MarkerColors,
    selectedAddress: W3WAddress,
    markersInSelectedSquare: ImmutableList<W3WMarker>,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density

    val color = when (markersInSelectedSquare.size) {
        0 -> markerColors.selectedZoomOutColor
        1 -> markersInSelectedSquare.first().color
        else -> markerColors.defaultMarkerColor
    }

    val marker = rememberIconImage(
        key = color.id,
        painter = BitmapPainter(
            getMarkerBitmap(
                context,
                density,
                color
            ).asImageBitmap()
        )
    )

    PointAnnotation(
        point = Point.fromLngLat(
            selectedAddress.center!!.lng,
            selectedAddress.center!!.lat
        )
    ) {
        iconImage = marker
        iconEmissiveStrength = 1.0
        iconAnchor =
            IconAnchor.BOTTOM // This makes the arrow part of the icon to be at the center of the selected square
    }
}

/**
 * Renders a selected what3words address when zoomed in.
 *
 * This composable draws an outline around the selected what3words square using a polyline.
 *
 * @param selectedMarkerColor Color for the selected square's outline
 * @param gridLineWidth Width of the outline around the selected square
 * @param selectedAddress The currently selected what3words address
 */
@Composable
@MapboxMapComposable
private fun DrawZoomInSelectedAddress(
    selectedMarkerColor: Color,
    selectedAddress: W3WAddress,
    gridLineWidth: Double
) {
    selectedAddress.square?.let { square ->
        val lineSourceState = remember(square) {
            GeoJsonSourceState(
                sourceId = "selected-square-source"
            ).apply {
                data = GeoJSONData(
                    FeatureCollection.fromFeatures(
                        listOf(
                            Feature.fromGeometry(
                                LineString.fromLngLats(
                                    listOf(
                                        Point.fromLngLat(
                                            square.southwest.lng,
                                            square.northeast.lat
                                        ),
                                        Point.fromLngLat(
                                            square.northeast.lng,
                                            square.northeast.lat
                                        ),
                                        Point.fromLngLat(
                                            square.northeast.lng,
                                            square.southwest.lat
                                        ),
                                        Point.fromLngLat(
                                            square.southwest.lng,
                                            square.southwest.lat
                                        ),
                                        Point.fromLngLat(square.southwest.lng, square.northeast.lat)
                                    )
                                )
                            )
                        )
                    ).toJson()
                )
            }
        }

        val lineLayerState = remember(selectedMarkerColor) {
            LineLayerState().apply {
                lineOcclusionOpacity = DoubleValue(0.0)
                lineEmissiveStrength = DoubleValue(1.0)
                lineWidth = DoubleValue(gridLineWidth)
                lineColor = ColorValue(selectedMarkerColor)
                lineCap = LineCapValue.ROUND
                lineJoin = LineJoinValue.ROUND
                lineRoundLimit = DoubleValue(1.0)
            }
        }

        LineLayer(
            sourceState = lineSourceState,
            lineLayerState = lineLayerState,
        )
    }
}

/**
 * Calculates the appropriate width for the selected grid based on the zoom level.
 *
 * This function adjusts the grid line width according to the current zoom level
 * to ensure proper visibility at different scales.
 *
 * @param zoomLevel The current map zoom level
 * @return The calculated width for the selected grid lines
 */
private fun getSelectedGridWidth(zoomLevel: Float, gridLineWidth: Float): Double {
    return gridLineWidth * if (zoomLevel < 20) {
        1.5
    } else {
        2.0
    }
}
