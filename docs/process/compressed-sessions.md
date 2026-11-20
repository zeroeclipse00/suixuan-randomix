# 压缩会话日志与记录覆盖

Codex 可能将旧会话压缩为 `.jsonl.zst`。记录同步工具同时读取普通 `.jsonl`、压缩副本，以及默认会话目录旁的归档目录；只读取元数据来确认项目归属，再按正式记录边界和实际回合筛选。原始会话保持只读，不为统计解压覆盖原文件。

普通 JSONL 只需要 Python 标准库。压缩日志优先使用 Python 3.14 起提供的可选标准库模块 `compression.zstd`；该模块不可用时，使用固定版本的 `zstandard`。旧 Python 可以将依赖安装在项目忽略目录：

```powershell
python -m pip install --target .local-tools/python-deps -r scripts/trace-requirements.txt
python scripts/sync_vibe_trace.py
python scripts/test_sync_vibe_trace.py
```

脚本也能使用当前 Python 环境中已安装的相同压缩库。本次备用库实际使用 `zstandard==0.25.0`，来源为 [PyPI 项目](https://pypi.org/project/zstandard/0.25.0/)。Python 内置模块说明见 [compression.zstd](https://docs.python.org/3/library/compression.zstd.html)。这些依赖用于开发记录工具，不属于 Android 应用运行依赖。

读取原始和压缩双副本时，按线程及响应标识去重，累计快照不相加；来源数量按独立线程计算。压缩来源保留其实际文件名与原始行定位，只存在于私有明细中。

若压缩依赖缺失、正式边界无法找到，或本次读取少于已有账本中的响应，脚本会明确失败，并在失败前保留已有导出。未知来源不能用零消耗覆盖。遇到覆盖缺口，应先恢复原日志的可访问性；无法恢复时另行保留历史已知统计并说明明细缺口，不能根据总差额制造响应记录。

公开仓库只保留工具、统计口径与聚合结果；真实对话、内部提示词、响应标识和原始会话不上传。
