package local.exiflens.nativebridge

/** 与 CONTRACT.md 严格对齐；方法名/签名不可改。 */
object ExifLensNative {
    val isAvailable: Boolean = runCatching { System.loadLibrary("exiflens_core") }.isSuccess

    external fun parseExifBytes(data: ByteArray): String

    external fun stripJpegMetadata(jpegBytes: ByteArray, keepIccProfile: Boolean): ByteArray

    external fun aggregateStats(recordsJson: String): String
}
