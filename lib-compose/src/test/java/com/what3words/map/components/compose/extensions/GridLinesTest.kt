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

    /** The same seam with two lines per band, which the serpentine order joins across the seam. */
    private val gridWithSeamEvenBands = listOf(
        vertical(lng = 1.0, south = 0.0, north = 2.0),
        vertical(lng = 2.0, south = 0.0, north = 2.0),
        vertical(lng = 1.5, south = 2.0, north = 4.0),
        vertical(lng = 2.5, south = 2.0, north = 4.0),
    )

    private fun List<W3WCoordinates>.hasNoDiagonal(): Boolean =
        zipWithNext().all { (a, b) -> a.lat == b.lat || a.lng == b.lng }

    /** Every join between two grid lines in [paths] lies on the outer edge of [grid]. */
    private fun joinsAreOnOuterEdge(paths: List<List<W3WCoordinates>>, grid: List<W3WLine>): Boolean {
        val ends = grid.flatMap { listOf(it.start, it.end) }
        val edgeLats = setOf(ends.minOf { it.lat }, ends.maxOf { it.lat })
        return paths.all { path ->
            path.drop(1).chunked(2).filter { it.size == 2 }.all { (a, b) ->
                a.lat == b.lat && a.lat in edgeLats
            }
        }
    }

    private fun List<List<W3WCoordinates>>.lineCount() = sumOf { it.size } / 2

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
    fun `paths join lines only on the outer edge across a grid seam`() {
        listOf(gridWithSeam, gridWithSeamEvenBands).forEach { grid ->
            val paths = grid.computeVerticalLines().toGridPaths()

            assertTrue(joinsAreOnOuterEdge(paths, grid))
            assertEquals(grid.size, paths.lineCount())
        }
    }

    @Test
    fun `empty and unpaired input is handled`() {
        assertTrue(emptyList<W3WCoordinates>().toGridSegments().isEmpty())
        assertTrue(emptyList<W3WCoordinates>().toGridPaths().isEmpty())
        assertTrue(listOf(W3WCoordinates(0.0, 0.0)).toGridSegments().isEmpty())
    }
}
