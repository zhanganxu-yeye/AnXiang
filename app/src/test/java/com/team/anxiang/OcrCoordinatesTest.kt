package com.team.anxiang

import com.team.anxiang.data.model.ImageRegion
import com.team.anxiang.data.model.PixelSize
import com.team.anxiang.ocr.mapLine
import com.team.anxiang.ocr.ocrTiles
import org.junit.Assert.*
import org.junit.Test

class OcrCoordinatesTest {
    @Test fun scalesEachAxisAndOffsetsToTileOrigin() {
        val tile = ImageRegion(100, 200, 201, 403)
        assertEquals(ImageRegion(102, 202, 109, 209), tile.mapLine(1, 1, 4, 4, PixelSize(50, 100)))
        assertEquals(tile, tile.mapLine(-3, -4, 52, 104, PixelSize(50, 100)))
        assertNull(tile.mapLine(51, 10, 60, 20, PixelSize(50, 100)))
    }

    @Test fun longImageTilesOverlapAndCoverAllRows() {
        val tiles = ocrTiles(PixelSize(1080, 6100))
        assertTrue(tiles.size > 1)
        assertEquals(0, tiles.first().top)
        assertEquals(6100, tiles.last().bottom)
        assertTrue(tiles.zipWithNext().all { (a, b) -> a.top < b.top && b.top < a.bottom })
    }
}
