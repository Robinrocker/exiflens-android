package local.exiflens

import local.exiflens.engine.DemoSamples
import local.exiflens.engine.ExifInfo
import local.exiflens.engine.Format
import local.exiflens.engine.MockBackend
import local.exiflens.engine.PhotoRecord
import local.exiflens.engine.Stats
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreLogicTest {
    @Test
    fun exifJsonNullsAndGarbage() {
        val e = ExifInfo.parse("""{"ok":true,"hasExif":true,"make":null,"focal35Mm":null,"focalMm":6.5,"gpsLat":null}""")
        assertTrue(e.hasExif)
        assertEquals("", e.make)
        assertNull(e.gpsLat)
        assertEquals(6.5, e.statsFocal, 0.001)
        assertFalse(ExifInfo.parse("not json").ok)
        assertEquals(0, Stats.parse("[").total)
    }

    @Test
    fun formatting() {
        assertEquals("35mm", Format.focal(35.0))
        assertEquals("f/2.8", Format.aperture(2.8))
        assertEquals("—", Format.iso(0))
        assertEquals("1/250s", Format.shutter("1/250", 0.004))
        assertEquals("2s", Format.shutter("2s", 2.0))
        assertEquals("1/250s", Format.shutter("", 0.004))
        assertEquals("1.50 MB", Format.bytes(1_572_864))
    }

    @Test
    fun demoAggregationRoundTrip() {
        val s = Stats.parse(MockBackend.aggregateStats(PhotoRecord.toJson(DemoSamples.records)))
        assertEquals(DemoSamples.records.size, s.total)
        assertEquals(s.total, s.focal.sumOf { it.count })
        assertEquals(s.total, s.aperture.sumOf { it.count })
        assertEquals(6, s.focal.size)
        assertTrue(s.withGps > 0)
    }

    @Test
    fun mockStripRemovesExifKeepsScan() {
        fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
        // APP1: "Exif\0\0" + 小端 TIFF，IFD0 仅含 Orientation=6。
        val app1 = bytes(
            0xFF, 0xE1, 0x00, 0x22, 0x45, 0x78, 0x69, 0x66, 0, 0,
            0x49, 0x49, 0x2A, 0, 8, 0, 0, 0,
            1, 0, 0x12, 0x01, 3, 0, 1, 0, 0, 0, 6, 0, 0, 0, 0, 0, 0, 0,
        )
        val soi = bytes(0xFF, 0xD8)
        val scan = bytes(0xFF, 0xDA, 0x00, 0x02, 0x11, 0x22, 0xFF, 0xD9)
        val jpeg = soi + app1 + scan

        val before = ExifInfo.parse(MockBackend.parseExifBytes(jpeg))
        assertTrue(before.hasExif)
        assertEquals(6, before.orientation)

        val cleaned = MockBackend.stripJpegMetadata(jpeg, true)
        assertArrayEquals(soi + scan, cleaned)
        assertFalse(ExifInfo.parse(MockBackend.parseExifBytes(cleaned)).hasExif)
        assertEquals(0, MockBackend.stripJpegMetadata(bytes(1, 2, 3, 4), true).size)
    }
}
