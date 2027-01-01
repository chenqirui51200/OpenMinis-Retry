# 发行记录 · 1.16-retry.7 (54)

[发布页](https://github.com/chenqirui51200/OpenMinis-Retry/releases/tag/v1.16-retry.7) ｜ [标准构建方法](RETRY.md) ｜ [第三方软件与许可](THIRD_PARTY_LICENSES.md)

## 文件和来源

下载 `OpenMinis-Retry-1.16-retry.7-android-source.tar.gz` 获得 Android 工程、固定版本的 PRoot 子模块、下列沙箱源包及本次构建差异。GitHub 自动生成的 Source code 不展开子模块，也不包含额外源码。校验 `SHA256SUMS` 后解压；`distribution/` 在随附源码归档内，标准构建不会直接使用它。Gradle、Go 等仍会下载其余依赖。

- Android 源码基线：[OpenMinis 1.16](https://github.com/OpenMinis/OpenMinis/tree/91901db77349579890c2449d607a19e93caf5274)，本仓库保留上游历史。预编译输入：[上游 1.16 build 49](https://github.com/OpenMinis/OpenMinis/releases/download/1.16/MinisApp-1.16-build49-arm64-v8a.apk)，输入摘要见 [RETRY.md](RETRY.md)。本次未自行重编上游的原生库。
- 上游 APK 内的 `libpty_bridge`、`libminis_crash_handler`、`libminis_fsops`、`libjieba_jni` 对应 [C/C++ 工程](src/android/app/src/main/cpp/)。这四个库仅按 4 KB 对齐；未验证 16 KB 环境。`libc++_shared` 来自 NDK。
- `libproot` 及 `proot-aarch64` 见 [PRoot](https://github.com/OpenMinis/proot/tree/67c0c4bc861fe1286b4d7f300bae7dc5f5da690d) 和 [构建脚本](deps/build_proot.sh)。两份加载器来自 Termux proot 5.1.107-70；`distribution/termux-loaders/` 附 [Termux 打包脚本](https://github.com/termux/termux-packages/tree/0ff4d49dad73ed7a62375504cf96326bb835e132/packages/proot)及按其 SHA-256 核对的源码 ZIP。
- `libgojni` 见 [rclone-mobile](deps/rclone-mobile/) 和 [Android 构建脚本](deps/build_rclone_android.sh)。`distribution/go-sources/` 附第三方清单列出的 LGPL / MPL 相关 Go 模块源码，版本和内容摘要按 `go.sum` 核对。另见 [VAD 1.0.5](https://github.com/helloooideeeeea/RealTimeCutVADLibraryForAndroid/tree/v1.0.5) 和 [Android 依赖版本](src/android/app/build.gradle.kts)。
- `distribution/device/` 提供隔离构建的 Gradle 差异、测试源路径、生成的 Java 桥源码和准备脚本。它描述本版手机上的构建方式，不替换标准工程。不含签名密钥，不保证重新构建逐字节相同。

## Alpine Linux 3.21.3 · aarch64

表格来自实际安装包内的 `lib/apk/db/installed`。`distribution/alpine/` 按来源包分别附上 [aports](https://github.com/alpinelinux/aports) 的 APKBUILD、安装脚本、补丁及源码输入；124 份带 SHA-512 的输入已按原配方核验。各组件按自己的许可分发。使用 [Alpine abuild](https://wiki.alpinelinux.org/wiki/Building_packages) 在适配的环境构建对应软件包；[应用脚本](scripts/prepare_android_sandbox.sh)使用 [Alpine 3.21.3 minirootfs](https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/aarch64/alpine-minirootfs-3.21.3-aarch64.tar.gz)。

| Package | Version | License | Source / recipe |
|---|---|---|---|
| alpine-baselayout | 3.6.8-r1 | GPL-2.0-only | [alpine-baselayout](https://github.com/alpinelinux/aports/tree/5f0cd7890349e7fe11128478ac506c709805224d/main/alpine-baselayout) |
| alpine-baselayout-data | 3.6.8-r1 | GPL-2.0-only | [alpine-baselayout](https://github.com/alpinelinux/aports/tree/5f0cd7890349e7fe11128478ac506c709805224d/main/alpine-baselayout) |
| alpine-keys | 2.5-r0 | MIT | [alpine-keys](https://github.com/alpinelinux/aports/tree/6d473fb38effb2389f567b29fb7eb27039b3a279/main/alpine-keys) |
| alpine-release | 3.21.3-r0 | MIT | [alpine-base](https://github.com/alpinelinux/aports/tree/899c70c801638ce9aea29a822aaa07a1488efa15/main/alpine-base) |
| apk-tools | 2.14.6-r3 | GPL-2.0-only | [apk-tools](https://github.com/alpinelinux/aports/tree/41847d6ccff08940b5bf1ba0d6005e95897039f9/main/apk-tools) |
| busybox | 1.37.0-r12 | GPL-2.0-only | [busybox](https://github.com/alpinelinux/aports/tree/9c49608930ef6a9936750e9e39edec56b3db9cd5/main/busybox) |
| busybox-binsh | 1.37.0-r12 | GPL-2.0-only | [busybox](https://github.com/alpinelinux/aports/tree/9c49608930ef6a9936750e9e39edec56b3db9cd5/main/busybox) |
| ca-certificates-bundle | 20241121-r1 | MPL-2.0 AND MIT | [ca-certificates](https://github.com/alpinelinux/aports/tree/707ff77afebd8ef5bd60f3a5dd1b08f8c480f531/main/ca-certificates) |
| libcrypto3 | 3.3.3-r0 | Apache-2.0 | [openssl](https://github.com/alpinelinux/aports/tree/ddbf4a43b534e1e2da4ccb72bdc4ffcd9b85ce03/main/openssl) |
| libssl3 | 3.3.3-r0 | Apache-2.0 | [openssl](https://github.com/alpinelinux/aports/tree/ddbf4a43b534e1e2da4ccb72bdc4ffcd9b85ce03/main/openssl) |
| musl | 1.2.5-r9 | MIT | [musl](https://github.com/alpinelinux/aports/tree/efd4d5df7be0ea48d98512671f676fc5ceb14899/main/musl) |
| musl-utils | 1.2.5-r9 | MIT AND BSD-2-Clause AND GPL-2.0-or-later | [musl](https://github.com/alpinelinux/aports/tree/efd4d5df7be0ea48d98512671f676fc5ceb14899/main/musl) |
| scanelf | 1.3.8-r1 | GPL-2.0-only | [pax-utils](https://github.com/alpinelinux/aports/tree/398a5aee3025ec8a4d0d761e448dc86ac777fa09/main/pax-utils) |
| ssl_client | 1.37.0-r12 | GPL-2.0-only | [busybox](https://github.com/alpinelinux/aports/tree/9c49608930ef6a9936750e9e39edec56b3db9cd5/main/busybox) |
| zlib | 1.3.1-r2 | Zlib | [zlib](https://github.com/alpinelinux/aports/tree/4c2722e7ecc1c5e3ba882429044a101497121223/main/zlib) |
