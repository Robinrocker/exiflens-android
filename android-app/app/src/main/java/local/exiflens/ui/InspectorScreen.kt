package local.exiflens.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.exiflens.MainViewModel
import local.exiflens.Photo
import local.exiflens.Tab
import local.exiflens.engine.Format

/** 系统选择器选单张图，无需任何权限。 */
@Composable
fun PickButton(vm: MainViewModel) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.select(uri)
    }
    Button(
        onClick = { launcher.launch("image/*") },
        enabled = !vm.loading && !vm.working,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("选择照片") }
    if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Cyan)
}

@Composable
fun PhotoPreview(photo: Photo) {
    val bitmap = photo.thumbnail
    if (bitmap != null) {
        val image = remember(bitmap) { bitmap.asImageBitmap() }
        Image(
            image,
            contentDescription = photo.name,
            modifier = Modifier.fillMaxWidth().height(240.dp).background(Color.Black),
            contentScale = ContentScale.Fit,
        )
    } else {
        Text("无法生成预览", color = Muted)
    }
}

@Composable
fun InspectorScreen(vm: MainViewModel) {
    PickButton(vm)
    vm.message?.let { Text(it, color = Alert, fontSize = 13.sp) }
    val photo = vm.photo ?: run {
        if (!vm.loading) Panel { Text("选一张照片，查看它悄悄记录了什么。", color = Muted) }
        return
    }
    val e = photo.info
    PhotoPreview(photo)
    Caption(photo.name)

    Panel(accent = Amber) {
        Caption("光学参数", Amber)
        Row {
            Readout(Format.focal(e.focalMm), "焦距", modifier = Modifier.weight(1f))
            Readout(Format.aperture(e.aperture), "光圈", Amber, Modifier.weight(1f))
        }
        Row {
            Readout(Format.shutter(e.shutterLabel, e.shutterSec), "快门", Cyan, Modifier.weight(1f))
            Readout(Format.iso(e.iso), "ISO", modifier = Modifier.weight(1f))
        }
        if (e.focal35Mm > 0) Caption("35mm 等效 ${Format.focal(e.focal35Mm)}")
    }

    Panel {
        Field("厂商", e.make)
        Field("机身", e.model)
        Field("镜头", e.lens)
        Field("拍摄时间", e.dateTime)
        if (!e.hasExif) Text("文件头 128KB 内未读到 EXIF。", color = Muted, fontSize = 12.sp)
    }

    Panel(accent = if (e.hasGps) Alert else Hairline) {
        Caption("GPS 隐私")
        if (e.hasGps) {
            Badge("含 GPS 定位", Alert)
            Text(Format.gps(e.gpsLat, e.gpsLon), color = Ink)
        } else {
            Badge("无 GPS 定位", Safe)
            Text("结果仅针对应用读到的内容：系统选择器可能已提前抹除位置，原图未必没有。", color = Muted, fontSize = 12.sp)
        }
    }

    Button(onClick = { vm.tab = Tab.SANITIZE }, modifier = Modifier.fillMaxWidth()) { Text("去隐私脱敏") }
}

@Composable
private fun Field(label: String, value: String) {
    Caption(label)
    Text(value.ifBlank { "—" }, color = Ink)
}
