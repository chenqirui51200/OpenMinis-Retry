# 1.16-retry.7 · Android 修改说明

**非官方修改版，2027-01-01。** 基线：[OpenMinis 1.16](https://github.com/OpenMinis/OpenMinis/tree/91901db77349579890c2449d607a19e93caf5274)。包名 `com.openminis.retry`，`versionName=1.16-retry.7`，`versionCode=54`。Android 分支在 [GPLv3](LICENSE) 下分发；保留原作者版权及第三方许可。未改动 iOS 功能。原版的支持、构建与发布政策不代表本分支。

## 修改范围

- 模型请求重试：全局和按模型组覆盖、分类策略、时间间隔、回退、界面预览、错误标记、设置存储与备份恢复。规则页支持搜索和筛选，次数与间隔分别编辑。
- 对 HTTP/2、HTTP/3、SSE 协议断流以及首次响应超时补充识别。未附数值状态的明确上游服务暂不可用消息可复用 503 规则；不把所有 `upstream_error` 当作 503。
- 会话历史窗口、窗口外处理、用量展示与发送链路；服务商模型列表刷新开关及间隔。
- Android 应用身份、关于、更新与反馈入口。只读取本仓库稳定版，拒绝无架构包、其他应用命名和预发布；同架构优先构建号最高的包。一般问题和崩溃反馈仍可能指向原开发者，发送前请确认收件人与内容。

## 从源码构建

参考 [BUILDING.md 的 Android 部分](BUILDING.md#android)。使用 JDK 17、SDK 36、NDK r28+、CMake 3.22.1、Go 1.25+ 和 gomobile。仓库版请拉取固定的 PRoot 子模块；如使用本次提供的 Android 源码归档，已含该子模块，直接从原生依赖构建开始。GitHub 自动打包的 Source code 不会展开子模块。

```sh
git clone --branch v1.16-retry.7 https://github.com/chenqirui51200/OpenMinis-Retry.git
cd OpenMinis-Retry
git submodule update --init --recursive deps/proot
```

```sh
./deps/build_proot.sh
./scripts/prepare_android_sandbox.sh
./deps/build_rclone_android.sh
mkdir -p src/android/app/libs
cp deps/build/rclone/rclone.aar src/android/app/libs/
cd src/android
./gradlew :app:testGithubReleaseUnitTest :app:assembleGithubRelease
```

产物目录：`src/android/app/build/outputs/apk/github/release/`。标准构建未提供签名配置时会回退到 debug 签名；不可将该默认产物直接作为长期分发包。使用自己的签名并妥善备份。切勿提交密钥、口令或机器配置。

## 首次公开发行包与标准构建的差异

本次沿用此前 Retry 测试版本的本地签名证书，并非 OpenMinis 官方签名。证书 SHA-256：`ea10dbd4f190a5c77ebc1bd2ce71b8783a5feae41307dfe685ee83736263d202`。见[组件来源、构建差异和核验说明](DISTRIBUTION.md)。

本次 ARM64 设备构建使用 GitHub Release 变体，保留 Kotlin、Java、Manifest 与资源源码。为适配手机环境，隔离目录未运行 R8 或 NDK 编译：从本地上游 1.16（build 49）APK 复用沙箱及预编译的 ARM64 原生组件，通过项目的 `deps/rclone-mobile/gomobile` API 和 `gobind` 生成 Java 桥，使用本地 VAD AAR；只运行定向 JVM 测试。标准工程保留原版 CMake、rclone、VAD 和测试依赖，不会自动使用这些替换。分发者应核实所用二进制与源代码的对应关系。版本一致不代表二进制逐字相同。

- 上游 Android APK 输入 SHA-256：`5b3dc695e6fd20fa97032e889f8c424b52c1a2ffcae7a063edcd12f77979145f`
- RealTimeCutVADLibraryForAndroid 1.0.5 AAR SHA-256：`51190b2ff526a48591f9fe3ead5c526f0a5a52b0eb672436f90300951de7a3b5`
- [PRoot 子模块](https://github.com/OpenMinis/proot/tree/67c0c4bc861fe1286b4d7f300bae7dc5f5da690d) 与 [Android 原生组件源码](src/android/app/src/main/cpp/)。其他依赖版本、源码位置和许可见 [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md)、[go.mod](deps/rclone-mobile/go.mod) 和 [go.sum](deps/rclone-mobile/go.sum)。

发布标签应指向实际源码提交。每个架构只上传一份签名 APK，以 `Minis-Retry-<版本>-build<构建号>-<架构>.apk` 命名；安装包与源码应在同一发布页提供。下一次应用内更新需使用更高的构建号。
