package cn.edu.haust.campusassistant.feature.resources

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ReaderLimitsTest {
    @Test fun clampsZoomAndPanningToFittedPage() {
        val center = Offset(150f, 200f)
        val size = IntSize(300, 400)
        val wide = ReaderTransform().move(center, Offset(10000f, 10000f), 2f, size, 2f)
        assertEquals(Offset(150f, 0f), wide.offset)
        assertEquals(ReaderTransform(), wide.move(center, Offset.Zero, 0.1f, size, 2f))
        val tall = ReaderTransform().move(center, Offset(1000f, -10000f), 10f, size, 0.1f)
        assertEquals(4f, tall.scale)
        assertEquals(Offset(0f, -600f), tall.offset)
    }

    @Test fun downsampleOnlyPreviewsAndKeepBytesExact() {
        assertEquals(1, previewSampleSize(1024, 2048))
        assertEquals(4, previewSampleSize(8192, 8192))
        assertTrue(previewSampleSize(180, 64_000) >= 16)
        val bytes = ByteArray(2048) { it.toByte() }
        assertArrayEquals(bytes, bytes.toResponseBody().use { it.readGalleryBytes() })
        assertThrows(IOException::class.java) {
            ByteArray(0).toResponseBody().use { it.readGalleryBytes() }
        }
        assertThrows(IOException::class.java) {
            ByteArray(15 * 1024 * 1024 + 1).toResponseBody().use { it.readGalleryBytes() }
        }
    }
}
