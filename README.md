# Minis Retry · Android

[下载 Android 版](https://github.com/chenqirui51200/OpenMinis-Retry/releases) · [反馈 Retry 问题](https://github.com/chenqirui51200/OpenMinis-Retry/issues) · [构建与改动说明](RETRY.md) · [上游项目](https://github.com/OpenMinis/OpenMinis)

Minis Retry 是基于 [OpenMinis 1.16](https://github.com/OpenMinis/OpenMinis/tree/1.16) 的非官方 Android 分支，由社区独立维护。你可以为不同模型组设置重试次数、等待时间和历史窗口。例如，让临时断流的请求在原模型上重试，次数用完后停止，或切换到另一个模型。

## 安装

- Android 8.0 或更高版本，ARM64（`arm64-v8a`）。在 Releases 中选择 `Minis-Retry-…-build…-arm64-v8a.apk`，安装前可用 `SHA256SUMS` 校验。
- 包名 `com.openminis.retry`，与原版 Minis 共存，数据彼此独立。跨应用迁移或改签名前请先备份，确认备份可恢复。
- 本分支只检查本仓库的稳定发布。相同构建号不会再次提示更新。覆盖安装要求签名兼容。

## 主要功能

| 入口 | 用法 |
| --- | --- |
| 设置 → 模型请求重试策略 | 设定全局默认值，或为指定模型组单独调整。可选择是否遵循服务端等待时间。 |
| 错误重试规则 | 按分类查找规则、筛选已修改的项目，分别设置次数与间隔。可以粘贴 `upstream_http2_stream_error` 等错误码定位规则。 |
| 保留轮数 / 窗口外处理 | 指定保留多少轮结构化历史，较早内容按设置转为引用或动态摘要。一条模型回复按一轮计算。 |
| 服务商 | 配置模型列表自动刷新及间隔，关闭后仍可手动刷新。 |

重试可能产生额外的模型调用费用。选择回退时，会话可能发送给另一服务商。历史窗口调整发往模型的内容，不会解除供应商的上下文限制。

## 维护与许可

遇到问题请写明版本、设备、模型协议、复现步骤与脱敏报错。请勿提交 API 密钥、Cookie、完整会话或未经检查的诊断文件。只有在原版也能复现的问题才建议提交给[上游](https://github.com/OpenMinis/OpenMinis/issues)。

本分支沿用 [GPLv3](LICENSE)。感谢 OpenMinis 作者及贡献者。参见[原版说明](README.upstream.md)、[第三方许可](THIRD_PARTY_LICENSES.md)与[构建文档](BUILDING.md)。上游文档中的发行渠道、反馈地址及 iOS 说明仅对应原版。
