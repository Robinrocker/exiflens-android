package local.exiflens.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.exiflens.MainViewModel
import local.exiflens.engine.Count

private fun Context.granted(permission: String) =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

private val scanPermissions: Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.READ_MEDIA_IMAGES)
    else add(Manifest.permission.READ_EXTERNAL_STORAGE)
    add(Manifest.permission.ACCESS_MEDIA_LOCATION)
}.toTypedArray()

@Composable
fun StatsScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val full = context.granted(
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
            else Manifest.permission.READ_EXTERNAL_STORAGE
        )
        if (full) {
            vm.scanLibrary(context.granted(Manifest.permission.ACCESS_MEDIA_LOCATION))
        } else {
            vm.onPermissionDenied()
        }
    }
    val s = vm.stats

    Panel(accent = if (s.withGps > 0) Alert else Hairline) {
        Caption(if (vm.demo) "样片数据 · 非本机照片" else "本机相册")
        Row(Modifier.fillMaxWidth()) {
            Readout(s.total.toString(), "照片总数", modifier = Modifier.weight(1f))
            Readout(s.withExif.toString(), "含 EXIF", Cyan, Modifier.weight(1f))
            Readout(s.withGps.toString(), "GPS 暴露", if (s.withGps > 0) Alert else Safe, Modifier.weight(1f))
        }
        if (s.withGps > 0) Text("⚠ ${s.withGps} 张照片携带拍摄位置，分享前建议脱敏。", color = Alert, fontSize = 12.sp)
    }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = { launcher.launch(scanPermissions) },
            enabled = vm.scanProgress == null,
            modifier = Modifier.weight(1f),
        ) { Text("扫描本机相册") }
        OutlinedButton(onClick = vm::showDemo, enabled = !vm.demo || vm.scanProgress != null) { Text("样片模式") }
    }
    vm.scanProgress?.let {
        Caption(it, Cyan)
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = Cyan)
    }
    vm.statsNote?.let { Text(it, color = Amber, fontSize = 12.sp) }

    Panel {
        Caption("焦段分布 · 35mm 等效优先", Amber)
        FocalChart(s.focal)
    }

    Panel {
        Caption("光圈分布", Cyan)
        val max = s.aperture.maxOfOrNull { it.count } ?: 0
        s.aperture.forEach { Meter(it, max) }
    }

    Ranking("TOP 机身", s.cameras)
    Ranking("TOP 镜头", s.lenses)
}

@Composable
private fun FocalChart(buckets: List<Count>) {
    val description = buckets.joinToString("，") { "${it.label} ${it.count} 张" }
    Canvas(Modifier.fillMaxWidth().height(220.dp).semantics { contentDescription = description }) {
        if (buckets.isEmpty()) return@Canvas
        val max = buckets.maxOf { it.count }.coerceAtLeast(1)
        val top = 22.dp.toPx()
        val base = size.height - 22.dp.toPx()
        val slot = size.width / buckets.size
        val barWidth = slot * 0.62f
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true
            textAlign = android.graphics.Paint.Align.CENTER
            textSize = 11.sp.toPx()
            typeface = android.graphics.Typeface.MONOSPACE
        }
        for (i in 0..4) {
            val y = top + (base - top) * i / 4
            drawLine(Hairline, Offset(0f, y), Offset(size.width, y), 1f)
        }
        buckets.forEachIndexed { i, b ->
            val ratio = b.count.toFloat() / max
            val h = (base - top) * ratio
            val x = slot * i + (slot - barWidth) / 2
            if (b.count > 0) {
                // 热力：数量越多越亮。
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(Amber, AmberDeep), startY = base - h, endY = base),
                    topLeft = Offset(x, base - h),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                    alpha = 0.45f + 0.55f * ratio,
                )
            }
            paint.color = Ink.toArgb()
            drawContext.canvas.nativeCanvas.drawText(b.count.toString(), x + barWidth / 2, base - h - 6.dp.toPx(), paint)
            paint.color = Muted.toArgb()
            drawContext.canvas.nativeCanvas.drawText(b.label, x + barWidth / 2, size.height - 6.dp.toPx(), paint)
        }
    }
}

@Composable
private fun Meter(item: Count, max: Int, color: androidx.compose.ui.graphics.Color = Cyan) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(item.label, Modifier.width(78.dp), color = Ink, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        Box(Modifier.weight(1f).height(8.dp).background(Hairline)) {
            val ratio = if (max > 0) item.count.toFloat() / max else 0f
            Box(Modifier.fillMaxWidth(ratio.coerceIn(0f, 1f)).fillMaxHeight().background(color))
        }
        Text(item.count.toString(), Modifier.width(40.dp), color = Muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun Ranking(title: String, items: List<Count>) {
    Panel {
        Caption(title, Amber)
        if (items.isEmpty()) Text("暂无数据", color = Muted, fontSize = 13.sp)
        items.take(5).forEachIndexed { i, item ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${i + 1}", color = Amber, fontFamily = FontFamily.Monospace)
                Text(item.label, Modifier.weight(1f), color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${item.count}", color = Muted, fontFamily = FontFamily.Monospace)
            }
        }
    }
}
