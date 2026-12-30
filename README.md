# ExifLens

[![CI](https://github.com/Robinrocker/exiflens-android/actions/workflows/ci.yml/badge.svg)](https://github.com/Robinrocker/exiflens-android/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/Robinrocker/exiflens-android)](https://github.com/Robinrocker/exiflens-android/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

> Offline photo EXIF focal-length/aperture heatmap & zero-reencode lossless JPEG GPS/metadata stripper
>
> 离线相册 EXIF 焦段热力图、尼康/RAW 元数据解析与零重编码无损去 GPS 脱敏仪（Rust + Jetpack Compose）

## Screenshot / 真机实拍

<p align="center">
  <img src="docs/screenshot.png" alt="ExifLens Screenshot" width="320" />
</p>
## Highlights / 核心特性

- **Focal-Length & Aperture Heatmap**: Fast batch MediaStore header scan (reads only initial EXIF header) + top cameras & lenses stats.
- **v0.2.0 Nikon NEF / DNG RAW Support**: Parses both JPEG APP1 and little/big-endian TIFF/NEF/DNG SubIFD EXIF headers.
- **Lossless Zero-Reencode GPS Stripper**: Strips APP1/IPTC/COM segments while keeping raw JPEG SOS entropy bytes 100% untouched (optional ICC keep).
- **Ultra-light R8 Release**: Only **2.42 MB** (rm64-v8a).

## Download / 下载安装

Download the signed, R8-minified `arm64-v8a` APK directly from **[Releases](https://github.com/Robinrocker/exiflens-android/releases/latest)** (Android 10+ / API 29+).

## Architecture / 架构说明

- `rust-core/` — Pure Rust computation/DSP/crypto engine compiled to `arm64-v8a` JNI library (`libexiflens_core.so`) with host unit tests (`cargo test`).
- `android-app/` — Native Android Jetpack Compose + Material 3 UI with automatic Demo Mode fallback when the native `.so` is absent.
- `CONTRACT.md` — Shared JNI method signatures and binary/JSON data layout.
- `scripts/` — Cross-compilation helper script for `aarch64-linux-android`.

## Build from Source / 从源码构建

`ash
# 1. Test Rust core
cd rust-core && cargo test

# 2. Cross-compile arm64-v8a .so (requires Android NDK & aarch64-linux-android target)
rustup target add aarch64-linux-android
cargo ndk -t arm64-v8a -o ../android-app/app/src/main/jniLibs build --release

# 3. Build Android APK
cd ../android-app
./gradlew :app:testDebugUnitTest :app:assembleRelease
`

## License

MIT License — see [LICENSE](LICENSE).