# Minis Retry

[![Latest release](https://img.shields.io/github/v/release/chenqirui51200/OpenMinis-Retry?label=Android&color=157A6E)](https://github.com/chenqirui51200/OpenMinis-Retry/releases/latest) ![Platform](https://img.shields.io/badge/Android-8.0%2B%20%C2%B7%20ARM64-2563EB) [![License](https://img.shields.io/badge/License-GPLv3-586069)](LICENSE)

**让不同的模型组用不同的重试策略和历史窗口。** Minis Retry 基于 [OpenMinis 1.16](https://github.com/OpenMinis/OpenMinis/tree/1.16)，是独立维护的非官方 Android 版本。

[**下载最新版 APK**](https://github.com/chenqirui51200/OpenMinis-Retry/releases/latest) · [版本记录](https://github.com/chenqirui51200/OpenMinis-Retry/releases) · [反馈问题](https://github.com/chenqirui51200/OpenMinis-Retry/issues/new/choose) · [从源码构建](RETRY.md)

## 什么时候用 Retry？

| 遇到的情况 | 你可以这样设置 |
| --- | --- |
| 某个网关经常在回答中途断流 | 只给对应的模型组增加断流重试次数，不改其他组。 |
| 限流后立刻重试，结果又被限流 | 为限流单独设置间隔，或遵循服务端给出的等待时间。 |
| 希望昂贵的模型请求失败后立即停下 | 将对应规则的重试次数设为 `0`，并选择「停止并提示」。 |
| 对话越来越长，又想保留早期信息 | 指定结构化保留轮数，把更早的内容作为原文引用，或交给模型动态摘要。 |

## 安装

- 在 [Releases](https://github.com/chenqirui51200/OpenMinis-Retry/releases/latest) 的 **Assets** 中选择 `Minis-Retry-…-arm64-v8a.apk`，不是 `Source code`。首次公开版要求 Android 8.0+ 和 ARM64；部分原生库仅 4 KB 对齐，16 KB 页设备兼容性未确认。
- 包名 `com.openminis.retry`，可以与原版共存，数据彼此独立。迁移前请备份并确认能恢复。不要为了处理签名冲突而直接卸载。
- 应用只检查本仓库的稳定版。已安装同为 `1.16-retry.7 (54)` 的旧测试包时，请手动同签覆盖。校验值和签名指纹见[发布说明](https://github.com/chenqirui51200/OpenMinis-Retry/releases/tag/v1.16-retry.7)。

## 第一次设置：单独调整断流规则

1. 打开 **设置 → 模型请求重试策略**，启用自动重试。选「按模型组」并选中要调整的组，其他组继续跟随全局。
2. 进入「错误重试规则」。可在 6 类、28 条规则里搜索 `upstream_http2_stream_error`，找到对应的断流规则。
3. 比如把重试次数设为 `2`，再单独设置间隔。这表示首次请求之外，遇到这类错误最多再试两次。如需严格限制其他错误，请分别检查其规则。
4. 选择耗尽后「停止并提示」或「切换模型」。下一轮请求生效。用「只看已调整」复查改动。

**历史窗口** 可独立按模型组设置。一条模型回复算一轮。原文引用仍消耗 Token，动态摘要可能遗漏细节；保留轮数不代表能绕过服务商的上下文上限。

**服务商 → 自动刷新模型列表** 可以设置刷新间隔，关闭后仍可手动刷新。

> 重试和生成摘要可能增加调用费用。启用跨服务商回退前，请确认会话可以发送给候选服务商。主动停止、拒答和上下文超限不会按普通断流原样重发。

## 反馈与贡献

- 使用问题或功能建议：先查阅 [Issues](https://github.com/chenqirui51200/OpenMinis-Retry/issues)，再补充版本、设备、模型协议、复现步骤和脱敏报错。也可以通过应用内「Retry 功能问题」发邮件。仅在原版也能复现时，才建议向[上游](https://github.com/OpenMinis/OpenMinis/issues)报告。
- 涉及安全或隐私的问题，请按[安全报告指引](SECURITY.md)私下联系，不要在公开 Issue 中提交密钥、Cookie、完整会话或未检查的诊断文件。
- 想提交修改？请先看[贡献指南](CONTRIBUTING.md)、[构建与改动说明](RETRY.md)和[本版依赖来源](DISTRIBUTION.md)。

## 许可与致谢

本分支沿用 [GPLv3](LICENSE)。感谢 OpenMinis 作者及贡献者。参见[原版说明](README.upstream.md)、[第三方许可](THIRD_PARTY_LICENSES.md)与[构建文档](BUILDING.md)。上游文档中的发行渠道、反馈地址及 iOS 说明仅对应原版。
