package local.exiflens.engine

/** 内置样片记录（虚构组合，不含任何真实照片数据）；统计仍由引擎实算。 */
object DemoSamples {
    private const val Z8 = "NIKON Z 8"
    private const val ZF = "NIKON Z f"
    private const val Q3 = "LEICA Q3"
    private const val PHONE = "Demo Phone"

    private fun group(
        n: Int, camera: String, lens: String, focals: List<Double>, apertures: List<Double>, gpsEvery: Int,
    ) = List(n) { i ->
        PhotoRecord(
            focal = focals[i % focals.size],
            aperture = apertures[i % apertures.size],
            iso = listOf(64, 100, 200, 400, 800, 1600)[i % 6],
            camera = camera,
            lens = lens,
            hasGps = gpsEvery > 0 && i % gpsEvery == 0,
        )
    }

    val records: List<PhotoRecord> =
        group(38, Z8, "NIKKOR Z 24-70mm f/2.8 S", listOf(24.0, 35.0, 35.0, 50.0, 70.0), listOf(2.8, 2.8, 4.0, 5.6), 6) +
            group(14, Z8, "NIKKOR Z 70-200mm f/2.8 VR S", listOf(85.0, 135.0, 200.0), listOf(2.8, 4.0), 0) +
            group(5, Z8, "NIKKOR Z 180-600mm f/5.6-6.3 VR", listOf(400.0, 600.0), listOf(6.3, 8.0), 0) +
            group(17, ZF, "NIKKOR Z 40mm f/2", listOf(40.0), listOf(2.0, 2.0, 2.8), 5) +
            group(12, Q3, "SUMMILUX 28mm f/1.7 ASPH.", listOf(28.0), listOf(1.7, 1.7, 5.6), 4) +
            group(34, PHONE, "手机主摄", listOf(23.0, 23.0, 46.0), listOf(1.6, 1.9), 2) +
            group(10, PHONE, "手机超广角", listOf(13.0, 16.0), listOf(2.2), 2)
}
