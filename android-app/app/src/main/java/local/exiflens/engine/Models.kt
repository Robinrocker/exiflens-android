package local.exiflens.engine

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** parseExifBytes 返回值。缺失数值统一归一为 0，缺失字符串为 ""。 */
data class ExifInfo(
    val ok: Boolean = false,
    val hasExif: Boolean = false,
    val make: String = "",
    val model: String = "",
    val lens: String = "",
    val focalMm: Double = 0.0,
    val focal35Mm: Double = 0.0,
    val aperture: Double = 0.0,
    val shutterSec: Double = 0.0,
    val shutterLabel: String = "",
    val iso: Int = 0,
    val dateTime: String = "",
    val hasGps: Boolean = false,
    val gpsLat: Double? = null,
    val gpsLon: Double? = null,
    val orientation: Int = 1,
) {
    /** 统计优先用等效焦距，避免手机物理焦距全部落入超广角桶。 */
    val statsFocal: Double get() = if (focal35Mm > 0) focal35Mm else focalMm

    companion object {
        fun parse(json: String): ExifInfo {
            val o = runCatching { JSONObject(json) }.getOrNull() ?: return ExifInfo()
            return ExifInfo(
                ok = o.optBoolean("ok", false),
                hasExif = o.optBoolean("hasExif", false),
                make = o.text("make"),
                model = o.text("model"),
                lens = o.text("lens"),
                focalMm = o.number("focalMm") ?: 0.0,
                focal35Mm = o.number("focal35Mm") ?: 0.0,
                aperture = o.number("aperture") ?: 0.0,
                shutterSec = o.number("shutterSec") ?: 0.0,
                shutterLabel = o.text("shutterLabel"),
                iso = o.number("iso")?.toInt() ?: 0,
                dateTime = o.text("dateTime"),
                hasGps = o.optBoolean("hasGps", false),
                gpsLat = o.number("gpsLat"),
                gpsLon = o.number("gpsLon"),
                orientation = o.number("orientation")?.toInt() ?: 1,
            )
        }
    }
}

/** aggregateStats 的单条输入。 */
data class PhotoRecord(
    val focal: Double,
    val aperture: Double,
    val iso: Int,
    val camera: String,
    val lens: String,
    val hasGps: Boolean,
) {
    companion object {
        fun from(e: ExifInfo) =
            PhotoRecord(e.statsFocal, e.aperture, e.iso, e.model.ifBlank { e.make }, e.lens, e.hasGps)

        fun toJson(records: List<PhotoRecord>): String = JSONArray(
            records.map {
                JSONObject()
                    .put("focal", it.focal.finite())
                    .put("aperture", it.aperture.finite())
                    .put("iso", it.iso)
                    .put("camera", it.camera)
                    .put("lens", it.lens)
                    .put("hasGps", it.hasGps)
            }
        ).toString()

        private fun Double.finite() = if (isNaN() || isInfinite()) 0.0 else this
    }
}

data class Count(val label: String, val count: Int)

data class Stats(
    val total: Int = 0,
    val withExif: Int = 0,
    val withGps: Int = 0,
    val focal: List<Count> = emptyList(),
    val aperture: List<Count> = emptyList(),
    val cameras: List<Count> = emptyList(),
    val lenses: List<Count> = emptyList(),
) {
    companion object {
        fun parse(json: String): Stats {
            val o = runCatching { JSONObject(json) }.getOrNull() ?: return Stats()
            fun list(key: String, nameKey: String): List<Count> {
                val a = o.optJSONArray(key) ?: return emptyList()
                return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                    .map { Count(it.text(nameKey), it.optInt("count", 0)) }
            }
            return Stats(
                total = o.optInt("total", 0),
                withExif = o.optInt("withExif", 0),
                withGps = o.optInt("withGps", 0),
                focal = list("focalBuckets", "label"),
                aperture = list("apertureBuckets", "label"),
                cameras = list("topCameras", "name"),
                lenses = list("topLenses", "name"),
            )
        }
    }
}

/** org.json 的 optString 会把 JSON null 变成 "null"，这里归一为空串。 */
private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key, "")

private fun JSONObject.number(key: String): Double? =
    if (isNull(key)) null else optDouble(key).takeUnless { it.isNaN() || it.isInfinite() }

object Format {
    private fun trim(v: Double) =
        String.format(Locale.US, "%.1f", v).removeSuffix(".0")

    fun focal(mm: Double) = if (mm > 0) "${trim(mm)}mm" else "—"
    fun aperture(f: Double) = if (f > 0) "f/${trim(f)}" else "—"
    fun iso(iso: Int) = if (iso > 0) iso.toString() else "—"

    fun shutter(label: String, sec: Double) = when {
        label.isNotBlank() -> "${label}s".replace("\"s", "s").replace("ss", "s")
        sec <= 0 -> "—"
        sec < 1 -> "1/${Math.round(1 / sec)}s"
        else -> "${trim(sec)}s"
    }

    fun bytes(n: Long) = when {
        n >= 1024 * 1024 -> String.format(Locale.US, "%.2f MB", n / 1048576.0)
        n >= 1024 -> String.format(Locale.US, "%.1f KB", n / 1024.0)
        else -> "$n B"
    }

    fun gps(lat: Double?, lon: Double?) =
        if (lat == null || lon == null) "坐标未提供"
        else String.format(Locale.US, "%.5f, %.5f", lat, lon)
}
