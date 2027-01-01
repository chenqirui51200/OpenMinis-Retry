# 参与 Minis Retry

欢迎提交问题、文档和小范围的 Android 改动。这里由社区独立维护，原版镜像的[贡献规则](https://github.com/OpenMinis/OpenMinis/blob/1.16/CONTRIBUTING.md)不适用于本仓库。

## 提建议或报告问题

先搜索 [Issues](https://github.com/chenqirui51200/OpenMinis-Retry/issues)。提交时说明版本与构建号、设备、复现步骤、预期和实际结果。涉及重试时，说明模型协议、使用全局还是按组规则、错误码和实际重试次数。请使用虚构请求和脱敏日志。安全问题见 [SECURITY.md](SECURITY.md)。

## 提交代码（Pull Request）

1. 涉及新功能、数据迁移或默认行为的变更，先开 Issue 讨论。请勿直接提交大范围格式化、安装包、密钥或本机配置。
2. 基于本仓库的 `main` 创建分支，只改与问题有关的文件。请保留原作者署名及第三方许可。
3. 参考 [RETRY.md](RETRY.md) 准备 Android 工程。逻辑改动请配回归测试，UI 改动请提供脱敏截图。说明运行了哪些检查、有哪些未测项。
4. 向本仓库的 `main` 发起 PR，描述变更和影响范围，关联相关 Issue。PR 需要维护者审阅，不会自动发布。

提交前请确认有权按本项目的 [GPLv3](LICENSE) 许可提供相应贡献。
