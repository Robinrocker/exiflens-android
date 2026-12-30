package local.exiflens.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.exiflens.CleanResult
import local.exiflens.MainViewModel
import local.exiflens.engine.ExifInfo
import local.exiflens.engine.Format

@Composable
fun SanitizeScreen(vm: MainViewModel) {
    PickButton(vm)
    val photo = vm.photo
    if (photo == null) {
        vm.message?.let { Text(it, color = Alert, fontSize = 13.sp) }
        if (!vm.loading) Panel { Text("选一张 JPEG 照片，无损剥离 EXIF / GPS。原图不会被修改。", color = Muted) }
        return
    }
    PhotoPreview(photo)
    Caption(photo.name)

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("保留 ICC 色彩配置", Modifier.weight(1f), color = Ink)
            Switch(checked = vm.keepIcc, onCheckedChange = vm::updateKeepIcc, enabled = !vm.working)
        }
        if (photo.info.orientation > 1) {
            Text("此照片靠 EXIF 标记旋转方向，剥离后可能显示为横置或倒置。", color = Amber, fontSize = 12.sp)
        }
        if (!photo.isJpeg) Text("仅支持 JPEG，当前文件无法脱敏。", color = Alert, fontSize = 13.sp)
    }

    Button(
        onClick = vm::sanitize,
        enabled = photo.isJpeg && !vm.working,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("无损剥离 EXIF/GPS") }
    if (vm.working) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Cyan)
    vm.message?.let { Text(it, color = Alert, fontSize = 13.sp) }

    vm.clean?.let { Comparison(vm, photo.info, it) }
}

@Composable
private fun Comparison(vm: MainViewModel, before: ExifInfo, result: CleanResult) {
    Panel {
        Caption("脱敏前")
        Readout(Format.bytes(result.originalSize), "原体积")
        Flags(before)
    }
    Panel(accent = if (result.verified) Safe else Alert) {
        Caption("脱敏后 · 二次核验", if (result.verified) Safe else Alert)
        Readout(Format.bytes(result.bytes.size.toLong()), "新体积", Cyan)
        Flags(result.after)
        if (!result.verified) Text("核验未通过，已禁止保存。", color = Alert, fontSize = 13.sp)
    }
    Button(
        onClick = vm::save,
        enabled = result.verified && result.savedName == null && !vm.working,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(if (result.savedName == null) "保存到相册" else "已保存") }
    result.savedName?.let { Text("Pictures/ExifLens_Clean/$it", color = Safe, fontSize = 12.sp) }
}

@Composable
private fun Flags(info: ExifInfo) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Badge("hasExif: " + if (info.hasExif) "是" else "否", if (info.hasExif) Alert else Safe)
        Badge("hasGps: " + if (info.hasGps) "是" else "否", if (info.hasGps) Alert else Safe)
    }
}
