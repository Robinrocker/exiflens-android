package local.exiflens.engine

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * 缺少 .so 时的纯 Kotlin 降级实现。
 * 脱敏与解析是真实处理（仅支持 JPEG/TIFF 头部），避免 Demo Mode 下给出虚假的“已清除”结论。
 */
object MockBackend : ExifBackend {
    override val isNative = false

    override fun parseExifBytes(data: ByteArray): String {
        val out = JSONObject()
            .put("ok", true).put("hasExif", false).put("make", "").put("model", "").put("lens", "")
            .put("focalMm", 0.0).put("focal35Mm", 0.0).put("aperture", 0.0).put("shutterSec", 0.0)
            .put("shutterLabel", "").put("iso", 0).put("dateTime", "").put("hasGps", false)
            .put("gpsLat", JSONObject.NULL).put("gpsLon", JSONObject.NULL).put("orientation", 1)
        val tiff = findTiff(data) ?: return out.toString()
        runCatching { readTiff(tiff, out) }
        return out.toString()
    }

    private fun u8(d: ByteArray, i: Int) = d[i].toInt() and 0xFF

    private fun isJpeg(d: ByteArray) = d.size > 3 && u8(d, 0) == 0xFF && u8(d, 1) == 0xD8

    private fun startsWith(d: ByteArray, at: Int, s: String) =
        at + s.length <= d.size && s.indices.all { d[at + it] == s[it].code.toByte() }

    private fun findTiff(d: ByteArray): ByteArray? {
        if (d.size < 8) return null
        if (startsWith(d, 0, "II") || startsWith(d, 0, "MM")) return d
        if (!isJpeg(d)) return null
        var i = 2
        while (i + 4 <= d.size && u8(d, i) == 0xFF) {
            val marker = u8(d, i + 1)
            if (marker == 0xDA || marker == 0xD9) break
            val len = (u8(d, i + 2) shl 8) or u8(d, i + 3)
            if (len < 2) break
            val end = minOf(d.size, i + 2 + len)
            if (marker == 0xE1 && startsWith(d, i + 4, "Exif\u0000\u0000") && i + 10 < end) {
                return d.copyOfRange(i + 10, end)
            }
            i += 2 + len
        }
        return null
    }

    private fun readTiff(t: ByteArray, out: JSONObject) {
        val b = ByteBuffer.wrap(t).order(
            if (t[0] == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        )

        class Entry(val type: Int, val count: Int, val at: Int) {
            fun text() = String(t, at, count.coerceIn(0, t.size - at)).substringBefore('\u0000').trim()
            fun int() = if (type == 3) b.getShort(at).toInt() and 0xFFFF else b.getInt(at)
            fun rational(i: Int = 0): Double {
                val n = b.getInt(at + i * 8).toLong() and 0xFFFFFFFFL
                val d = b.getInt(at + i * 8 + 4).toLong() and 0xFFFFFFFFL
                return if (d == 0L) 0.0 else n.toDouble() / d
            }
        }

        fun ifd(offset: Int): Map<Int, Entry> {
            val map = HashMap<Int, Entry>()
            if (offset <= 0 || offset + 2 > t.size) return map
            val n = b.getShort(offset).toInt() and 0xFFFF
            for (k in 0 until n) {
                val e = offset + 2 + k * 12
                if (e + 12 > t.size) break
                val type = b.getShort(e + 2).toInt() and 0xFFFF
                val count = b.getInt(e + 4)
                val unit = when (type) { 3, 8 -> 2; 4, 9 -> 4; 5, 10 -> 8; else -> 1 }
                if (count <= 0 || count > t.size) continue
                val at = if (count * unit <= 4) e + 8 else b.getInt(e + 8)
                if (at < 0 || at.toLong() + count.toLong() * unit > t.size) continue
                map[b.getShort(e).toInt() and 0xFFFF] = Entry(type, count, at)
            }
            return map
        }

        val root = ifd(b.getInt(4))
        val exif = root[0x8769]?.let { ifd(it.int()) } ?: emptyMap()
        val gps = root[0x8825]?.let { ifd(it.int()) } ?: emptyMap()
        out.put("hasExif", root.isNotEmpty())
        root[0x010F]?.let { out.put("make", it.text()) }
        root[0x0110]?.let { out.put("model", it.text()) }
        root[0x0112]?.let { out.put("orientation", it.int()) }
        root[0x0132]?.let { out.put("dateTime", it.text()) }
        exif[0x9003]?.let { out.put("dateTime", it.text()) }
        exif[0xA434]?.let { out.put("lens", it.text()) }
        exif[0x920A]?.let { out.put("focalMm", it.rational()) }
        exif[0xA405]?.let { out.put("focal35Mm", it.int().toDouble()) }
        exif[0x829D]?.let { out.put("aperture", it.rational()) }
        exif[0x8827]?.let { out.put("iso", it.int()) }
        exif[0x829A]?.let {
            val s = it.rational()
            out.put("shutterSec", s)
            if (s > 0) {
                out.put(
                    "shutterLabel",
                    if (s < 1) "1/${Math.round(1 / s)}" else String.format(Locale.US, "%.1f\"", s),
                )
            }
        }
        val lat = gps[2]
        val lon = gps[4]
        if (lat != null && lon != null && lat.count >= 3 && lon.count >= 3) {
            fun deg(e: Entry, ref: Entry?, negative: String): Double {
                val v = e.rational(0) + e.rational(1) / 60 + e.rational(2) / 3600
                return if (ref?.text() == negative) -v else v
            }
            out.put("hasGps", true)
            out.put("gpsLat", deg(lat, gps[1], "S"))
            out.put("gpsLon", deg(lon, gps[3], "W"))
        }
    }

    override fun stripJpegMetadata(jpegBytes: ByteArray, keepIccProfile: Boolean): ByteArray {
        val d = jpegBytes
        if (!isJpeg(d)) return ByteArray(0)
        val out = ByteArrayOutputStream(d.size)
        out.write(d, 0, 2)
        var i = 2
        while (i + 1 < d.size) {
            if (u8(d, i) != 0xFF) return ByteArray(0)
            val marker = u8(d, i + 1)
            if (marker == 0xFF) { i++; continue }
            if (marker == 0xDA) { // SOS 起原样拷贝
                out.write(d, i, d.size - i)
                return out.toByteArray()
            }
            if (marker == 0x01 || marker in 0xD0..0xD9) {
                out.write(d, i, 2)
                i += 2
                continue
            }
            if (i + 4 > d.size) return ByteArray(0)
            val len = (u8(d, i + 2) shl 8) or u8(d, i + 3)
            if (len < 2 || i + 2 + len > d.size) return ByteArray(0)
            val drop = marker == 0xE1 || marker == 0xED || marker == 0xFE ||
                (marker == 0xE2 && !(keepIccProfile && startsWith(d, i + 4, "ICC_PROFILE")))
            if (!drop) out.write(d, i, 2 + len)
            i += 2 + len
        }
        return ByteArray(0)
    }

    override fun aggregateStats(recordsJson: String): String {
        val arr = runCatching { JSONArray(recordsJson) }.getOrElse { JSONArray() }
        val records = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        val focals = records.map { it.optDouble("focal", 0.0) }.filter { it > 0 }
        val apertures = records.map { it.optDouble("aperture", 0.0) }.filter { it > 0 }

        fun buckets(labels: List<String>, values: List<Double>, index: (Double) -> Int): JSONArray {
            val counts = IntArray(labels.size)
            values.forEach { counts[index(it)]++ }
            return JSONArray(labels.mapIndexed { i, l -> JSONObject().put("label", l).put("count", counts[i]) })
        }

        fun top(key: String): JSONArray = JSONArray(
            records.map { it.optString(key, "") }.filter { it.isNotBlank() }
                .groupingBy { it }.eachCount().entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(5)
                .map { JSONObject().put("name", it.key).put("count", it.value) }
        )

        val withExif = records.count {
            it.optDouble("focal", 0.0) > 0 || it.optDouble("aperture", 0.0) > 0 ||
                it.optInt("iso", 0) > 0 || it.optString("camera", "").isNotBlank()
        }
        return JSONObject()
            .put("total", records.size)
            .put("withExif", withExif)
            .put("withGps", records.count { it.optBoolean("hasGps", false) })
            .put(
                "focalBuckets",
                buckets(listOf("<24mm", "24-35", "35-50", "50-85", "85-200", ">200"), focals) {
                    when { it < 24 -> 0; it <= 35 -> 1; it <= 50 -> 2; it <= 85 -> 3; it <= 200 -> 4; else -> 5 }
                },
            )
            .put(
                "apertureBuckets",
                buckets(listOf("<=f/1.8", "f/2-2.8", "f/3.2-5.6", ">=f/6.3"), apertures) {
                    when { it <= 1.85 -> 0; it <= 3.0 -> 1; it < 6.0 -> 2; else -> 3 }
                },
            )
            .put("topCameras", top("camera"))
            .put("topLenses", top("lens"))
            .toString()
    }
}
