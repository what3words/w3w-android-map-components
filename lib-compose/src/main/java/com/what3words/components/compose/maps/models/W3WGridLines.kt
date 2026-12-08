package com.what3words.components.compose.maps.models

import androidx.compose.runtime.Immutable
import com.what3words.core.types.geometry.W3WCoordinates
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * Data class representing the grid lines displayed on a What3Words (W3W) map.
 *
 * This class holds the coordinates for the vertical and horizontal lines that
 * form the grid overlay on the map, visually representing the W3W squares.
 *
 * Both lists hold line endpoints, each consecutive pair being one grid line. Never draw a list as
 * one continuous line: at a what3words grid seam that draws a diagonal across the map.
 *
 * @property verticalLines A list of [W3WCoordinates] where each consecutive pair is one vertical grid line. Defaults to an empty list.
 * @property horizontalLines A list of [W3WCoordinates] where each consecutive pair is one horizontal grid line. Defaults to an empty list.
 */
@Immutable
data class W3WGridLines(
    val verticalLines: ImmutableList<W3WCoordinates> = persistentListOf(),
    val horizontalLines: ImmutableList<W3WCoordinates> = persistentListOf()
)