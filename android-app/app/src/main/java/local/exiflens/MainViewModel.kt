package local.exiflens

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.exiflens.data.PhotoRepository
import local.exiflens.engine.Backends
import local.exiflens.engine.DemoSamples
import local.exiflens.engine.ExifInfo
import local.exiflens.engine.PhotoRecord
import local.exiflens.engine.Stats
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Tab(val title: String) { STATS("焦段热力图"), INSPECT("单图透视"), SANITIZE("隐私脱敏") }

data class Photo(
    val uri: Uri,
    val name: String,
    val info: ExifInfo,
    val thumbnail: Bitmap?,
    val isJpeg: Boolean,
)

data class CleanResult(
    val bytes: ByteArray,
    val originalSize: Long,
    val after: ExifInfo,
    val savedName: String? = null,
) {
    val verified: Boolean get() = after.ok && !after.hasExif && !after.hasGps
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val backend = Backends.create()
    private val repo = PhotoRepository(app)
    val isNative = backend.isNative

    var tab by mutableStateOf(Tab.STATS)
    var stats by mutableStateOf(Stats())
        private set
    var demo by mutableStateOf(true)
        private set
    var scanProgress by mutableStateOf<String?>(null)
        private set
    var statsNote by mutableStateOf<String?>(null)
        private set
    var photo by mutableStateOf<Photo?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var keepIcc by mutableStateOf(true)
        private set
    var clean by mutableStateOf<CleanResult?>(null)
        private set
    var working by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    private var scanJob: Job? = null
    private var demoStats = Stats()

    init {
        viewModelScope.launch {
            demoStats = withContext(Dispatchers.Default) { aggregate(DemoSamples.records) }
            if (demo && scanProgress == null) stats = demoStats
        }
    }

    private fun aggregate(records: List<PhotoRecord>) =
        Stats.parse(backend.aggregateStats(PhotoRecord.toJson(records)))

    fun showDemo() {
        scanJob?.cancel()
        scanProgress = null
        statsNote = null
        demo = true
        stats = demoStats
    }

    fun onPermissionDenied() {
        statsNote = "未获得相册读取权限，仍显示当前数据。可在系统设置中授权，或在「单图透视」免权限选图。"
    }

    fun scanLibrary(locationGranted: Boolean) {
        if (scanProgress != null) return
        statsNote = null
        scanProgress = "正在读取相册…"
        scanJob = viewModelScope.launch {
            try {
                var failed = 0
                var found = 0
                val result = withContext(Dispatchers.IO) {
                    val uris = repo.recentImages(SCAN_LIMIT)
                    found = uris.size
                    val records = ArrayList<PhotoRecord>(uris.size)
                    uris.forEachIndexed { i, uri ->
                        ensureActive()
                        val head = repo.readScanHead(uri)
                        if (head == null) failed++
                        else records += PhotoRecord.from(ExifInfo.parse(backend.parseExifBytes(head)))
                        if (i % 25 == 0) withContext(Dispatchers.Main) {
                            scanProgress = "扫描中 ${i + 1} / ${uris.size}"
                        }
                    }
                    aggregate(records)
                }
                stats = result
                demo = false
                statsNote = buildList {
                    if (found == 0) add("相册中没有可读取的图片。")
                    if (found == SCAN_LIMIT) add("仅统计最近 $SCAN_LIMIT 张。")
                    if (failed > 0) add("$failed 张读取失败，未计入。")
                    if (!locationGranted) add("未授予照片位置权限，GPS 数量会偏低，不能据此判断无隐私暴露。")
                }.joinToString(" ").ifEmpty { null }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                statsNote = "扫描失败：${e.message ?: e.javaClass.simpleName}"
            }
            scanProgress = null
        }
    }

    fun select(uri: Uri) {
        if (working) return
        loading = true
        message = null
        clean = null
        photo = null
        viewModelScope.launch {
            try {
                photo = withContext(Dispatchers.IO) {
                    val head = repo.readHead(uri)
                    Photo(
                        uri = uri,
                        name = repo.displayName(uri),
                        info = ExifInfo.parse(backend.parseExifBytes(head)),
                        thumbnail = repo.thumbnail(uri),
                        isJpeg = head.size > 2 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte(),
                    )
                }
            } catch (e: Exception) {
                message = "读取失败：${e.message ?: e.javaClass.simpleName}"
            }
            loading = false
        }
    }

    fun updateKeepIcc(value: Boolean) {
        keepIcc = value
        clean = null
        message = null
    }

    fun sanitize() {
        val source = photo ?: return
        if (working || !source.isJpeg) return
        val icc = keepIcc
        working = true
        message = null
        clean = null
        viewModelScope.launch {
            try {
                clean = withContext(Dispatchers.IO) {
                    val original = repo.readAll(source.uri)
                    val stripped = backend.stripJpegMetadata(original, icc)
                    check(stripped.isNotEmpty()) { "引擎判定不是有效 JPEG" }
                    // 用完整字节二次核验。
                    CleanResult(stripped, original.size.toLong(), ExifInfo.parse(backend.parseExifBytes(stripped)))
                }
            } catch (e: Exception) {
                message = "脱敏失败：${e.message ?: e.javaClass.simpleName}"
            } catch (e: OutOfMemoryError) {
                message = "脱敏失败：照片过大，内存不足"
            }
            working = false
        }
    }

    fun save() {
        val result = clean ?: return
        if (working || !result.verified || result.savedName != null) return
        working = true
        message = null
        viewModelScope.launch {
            // 文件名不沿用原名，避免带出原始信息。
            val name = "ExifLens_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".jpg"
            try {
                withContext(Dispatchers.IO) { repo.saveClean(result.bytes, name) }
                clean = result.copy(savedName = name)
            } catch (e: Exception) {
                message = "保存失败：${e.message ?: e.javaClass.simpleName}"
            }
            working = false
        }
    }

    private companion object {
        const val SCAN_LIMIT = 3000
    }
}
