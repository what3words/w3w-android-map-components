package com.what3words.map.components.compose.extensions

import com.what3words.components.compose.maps.extensions.computeHorizontalLines
import com.what3words.components.compose.maps.extensions.computeVerticalLines
import com.what3words.components.compose.maps.extensions.toGridPaths
import com.what3words.components.compose.maps.extensions.toGridSegments
import com.what3words.core.types.geometry.W3WCoordinates
import com.what3words.core.types.geometry.W3WLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridLinesTest {

    private fun vertical(lng: Double, south: Double, north: Double) =
        W3WLine(W3WCoordinates(south, lng), W3WCoordinates(north, lng))

    private fun horizontal(lat: Double, west: Double, east: Double) =
        W3WLine(W3WCoordinates(lat, west), W3WCoordinates(lat, east))

    /** A grid where every line spans the whole box. */
    private val uniformGrid = listOf(
        vertical(lng = 1.0, south = 0.0, north = 3.0),
        vertical(lng = 2.0, south = 0.0, north = 3.0),
        vertical(lng = 3.0, south = 0.0, north = 3.0),
        horizontal(lat = 0.0, west = 1.0, east = 3.0),
        horizontal(lat = 1.0, west = 1.0, east = 3.0),
        horizontal(lat = 2.0, west = 1.0, east = 3.0),
    )

    /**
     * A grid crossing a what3words grid seam at lat 2.0: the columns above and below the seam
     * don't line up, so vertical lines are split into two bands with different longitudes.
     */
    private val gridWithSeam = listOf(
        // lower band
        vertical(lng = 1.0, south = 0.0, north = 2.0),
        vertical(lng = 2.0, south = 0.0, north = 2.0),
        vertical(lng = 3.0, south = 0.0, north = 2.0),
        // upper band, shifted columns
        vertical(lng = 1.5, south = 2.0, north = 4.0),
        vertical(lng = 2.5, south = 2.0, north = 4.0),
        vertical(lng = 3.5, south = 2.0, north = 4.0),
    )

    private fun List<W3WCoordinates>.hasNoDiagonal(): Boolean =
        zipWithNext().all { (a, b) -> a.lat == b.lat || a.lng == b.lng }

    @Test
    fun `segments contain every grid line exactly once`() {
        val segments = uniformGrid.computeVerticalLines().toGridSegments() +
                uniformGrid.computeHorizontalLines().toGridSegments()

        assertEquals(uniformGrid.size, segments.size)
        uniformGrid.forEach { line ->
            assertTrue(segments.any { it.toSet() == setOf(line.start, line.end) })
        }
    }

    @Test
    fun `segments are axis aligned across a grid seam`() {
        val segments = gridWithSeam.computeVerticalLines().toGridSegments()

        assertEquals(gridWithSeam.size, segments.size)
        assertTrue(segments.all { it.size == 2 && it.hasNoDiagonal() })
    }

    @Test
    fun `stitching all lines into one path draws a diagonal across a grid seam`() {
        assertTrue(!gridWithSeam.computeVerticalLines().hasNoDiagonal())
    }

    @Test
    fun `paths keep a uniform grid as one continuous line per direction`() {
        val vertical = uniformGrid.computeVerticalLines().toGridPaths()
        val horizontal = uniformGrid.computeHorizontalLines().toGridPaths()

        assertEquals(1, vertical.size)
        assertEquals(1, horizontal.size)
        assertTrue(vertical.single().hasNoDiagonal())
        assertTrue(horizontal.single().hasNoDiagonal())
    }

    @Test
    fun `paths are split at a grid seam and never contain a diagonal`() {
        val paths = gridWithSeam.computeVerticalLines().toGridPaths()

        assertEquals(2, paths.size)
        assertTrue(paths.all { it.hasNoDiagonal() })
        assertEquals(gridWithSeam.size * 2, paths.sumOf { it.size })
    }

    @Test
    fun `empty and unpaired input is handled`() {
        assertTrue(emptyList<W3WCoordinates>().toGridSegments().isEmpty())
        assertTrue(emptyList<W3WCoordinates>().toGridPaths().isEmpty())
        assertTrue(listOf(W3WCoordinates(0.0, 0.0)).toGridSegments().isEmpty())
    }
}
