package local.exiflens.engine

import local.exiflens.nativebridge.ExifLensNative

/** 与 CONTRACT.md 三个 JNI 方法一一对应。 */
interface ExifBackend {
    val isNative: Boolean
    fun parseExifBytes(data: ByteArray): String
    fun stripJpegMetadata(jpegBytes: ByteArray, keepIccProfile: Boolean): ByteArray
    fun aggregateStats(recordsJson: String): String
}

object NativeBackend : ExifBackend {
    override val isNative = true
    override fun parseExifBytes(data: ByteArray) = ExifLensNative.parseExifBytes(data)
    override fun stripJpegMetadata(jpegBytes: ByteArray, keepIccProfile: Boolean) =
        ExifLensNative.stripJpegMetadata(jpegBytes, keepIccProfile)
    override fun aggregateStats(recordsJson: String) = ExifLensNative.aggregateStats(recordsJson)
}

object Backends {
    /** 库加载成功且能实际调通一次才算 Native，否则降级 Mock。 */
    fun create(): ExifBackend {
        val ok = ExifLensNative.isAvailable &&
            runCatching { NativeBackend.aggregateStats("[]") }.isSuccess
        return if (ok) NativeBackend else MockBackend
    }
}
