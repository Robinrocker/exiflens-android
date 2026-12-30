# 05_ExifLens 接口契约（Rust EXIF 解析 & 无损脱敏引擎 ↔ Kotlin/Compose 暗房前端）

本项目是「手机软件 Rust 重写实验」第 5 站：**相册 EXIF 焦段热力图 & 隐私脱敏仪（ExifLens）**，用于毫秒级解析照片 EXIF、统计焦段/光圈/机身分布，并无损剥离 JPEG 的 GPS 与设备隐私元数据。

## 目录分工
- 后端（Codex / Rust）：`rust-core/`（纯 Rust EXIF 二进制解析 + 焦段/光圈聚合统计 + JPEG 无损剥离隐私段 + JNI 导出 `libexiflens_core.so`）
- 前端（Claude / Android Compose）：`android-app/`（Jetpack Compose 暗房光学风格 UI + MediaStore 批量扫描 + 焦段热力图 Canvas + 单图透视 + 无损脱敏导出）

## 包名与 JNI 桥接类
- Android 包名：`local.exiflens`
- Native 桥接单例：`local.exiflens.nativebridge.ExifLensNative`
- 加载库名：`System.loadLibrary("exiflens_core")`

## JNI 方法签名（双方严格对齐）

```kotlin
package local.exiflens.nativebridge

object ExifLensNative {
    /**
     * 解析单张图片字节头（支持 JPEG/TIFF/DNG/WebP/HEIF 中嵌入的 EXIF；传入前 128KB 头部或完整字节均可）。
     * @return JSON 字符串（永不返回 null 或抛异常）：
     * {
     *   "ok": true,
     *   "hasExif": true,
     *   "make": "NIKON CORPORATION",
     *   "model": "NIKON Z 8",
     *   "lens": "NIKKOR Z 24-70mm f/2.8 S",
     *   "focalMm": 35.0,
     *   "focal35Mm": 35.0,
     *   "aperture": 2.8,
     *   "shutterSec": 0.004,
     *   "shutterLabel": "1/250",
     *   "iso": 100,
     *   "dateTime": "2026:12:30 16:00:00",
     *   "hasGps": true,
     *   "gpsLat": 39.9042,
     *   "gpsLon": 116.4074,
     *   "orientation": 1
     * }
     * 注：缺失的数值字段输出 null（或 0/空字符串），字符串字段缺失输出 ""，布尔值默认 false。
     */
    external fun parseExifBytes(data: ByteArray): String

    /**
     * 无损剥离 JPEG 字节流中的隐私元数据段（APP1 EXIF/XMP、APP2 ICC 之外的敏感段可保留 ICC 色彩配置，
     * 清除所有 APP1 EXIF/GPS/XMP、APP13 IPTC 与 COM 注释段），完全保留原始 SOS 压缩图像数据，零重编码无画质损失。
     * @param jpegBytes 完整 JPEG 文件字节
     * @param keepIccProfile 是否保留色彩配置文件（APP2 ICC_PROFILE），默认 true
     * @return 清理后的完整 JPEG 字节数组；若输入不是有效 JPEG（非 FFD8 开头），返回空字节数组 ByteArray(0)
     */
    external fun stripJpegMetadata(jpegBytes: ByteArray, keepIccProfile: Boolean): ByteArray

    /**
     * 对批量扫描得到的精简记录做统计分桶（前端将每张解析后的结果数组拼成 JSON 传入，或直接传统计输入）。
     * 输入 JSON 格式：
     * [
     *   {"focal": 35.0, "aperture": 2.8, "iso": 100, "camera": "NIKON Z 8", "lens": "24-70mm", "hasGps": true},
     *   ...
     * ]
     * @return 聚合统计 JSON 字符串：
     * {
     *   "total": 120,
     *   "withExif": 112,
     *   "withGps": 45,
     *   "focalBuckets": [
     *     {"label": "<24mm", "count": 18},
     *     {"label": "24-35", "count": 42},
     *     {"label": "35-50", "count": 25},
     *     {"label": "50-85", "count": 15},
     *     {"label": "85-200", "count": 9},
     *     {"label": ">200", "count": 3}
     *   ],
     *   "apertureBuckets": [
     *     {"label": "<=f/1.8", "count": 30},
     *     {"label": "f/2-2.8", "count": 45},
     *     {"label": "f/3.2-5.6", "count": 25},
     *     {"label": ">=f/6.3", "count": 12}
     *   ],
     *   "topCameras": [{"name": "NIKON Z 8", "count": 64}, ...],
     *   "topLenses": [{"name": "NIKKOR Z 24-70mm f/2.8 S", "count": 50}, ...]
     * }
     */
    external fun aggregateStats(recordsJson: String): String
}
```

## 约束与验收标准
1. 纯离线运行，零网络请求；所有非 JPEG/损坏字节/空数组/畸形 JSON 必须安全返回默认值不 panic。
2. `rust-core` 通过 `cargo test`（自构造含 EXIF+GPS 的真实 JPEG 测试样本，验证 `parseExifBytes` 准确提取焦距/光圈/ISO/GPS，再经 `stripJpegMetadata` 剥离后二次解析确认 `hasExif=false`、`hasGps=false` 且 SOS 图像数据字节完全无损保留，以及 `aggregateStats` 分桶正确），并使用本机 NDK `$ANDROID_NDK_HOME` 编出 `rust-core/dist/arm64-v8a/libexiflens_core.so`。
3. `android-app` 从 `../rust-core/dist/arm64-v8a/` 直接加载 `.so`，缺库时优雅降级为 Mock 模式显示 `Demo Mode`，有库时显示 `Native EXIF`；默认启动即可展示一组丰富逼真的内置摄影样片统计（含尼康 Z / 手机镜头分布）让界面开屏即满血，同时点击「扫描本机相册」可一键真实扫描手机 MediaStore 照片并脱敏保存！
4. 宿主机编译目标：`minSdk = 29`，`targetSdk = 35`，`arm64-v8a`，安装至Android arm64 真机实测。
