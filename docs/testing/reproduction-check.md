# 独立检出构建复现（0.4.0）

2026-11-20 在同一 Windows 宿主的新目录，从本地 Git 仓库通过 `git clone --no-local --branch main` 检出固定提交 [47da255](https://github.com/zeroeclipse00/suixuan-randomix/commit/47da255eee2e76b1cc3ca058a4476b940b9424a7)。随后只补充验证说明，应用、测试、构建配置和记录脚本与该提交一致。

## 隔离条件

初始工作树干净，没有 `AGENTS.md`、私有记录目录、`local.properties`、工具目录、旧 APK、`app/build` 或 `.gradle`。没有复制原目录的构建输出，也没有运行需要私有配置的真实对话同步。

本次复用宿主 JDK 18、Android SDK 35 和 Gradle 的下载/依赖转换缓存，以环境变量指定位置；关闭 Gradle 任务输出缓存，新检出中重新编译、测试和生成 APK。Python 3.12 的压缩依赖按公开 requirements 单独安装到新检出的忽略目录，wheel 下载命中 pip 缓存。

这是**同一宿主上的独立干净检出验证**，不代表另一台机器、组员环境、完全无下载缓存或离线首次安装已经通过。Linux/JDK 17 的远端结果应另看对应提交的 [CI](https://github.com/zeroeclipse00/suixuan-randomix/actions/workflows/android.yml)。

## 命令与结果

在新检出目录配置好自己的 `JAVA_HOME`、`ANDROID_HOME` 和 `GRADLE_USER_HOME` 后执行：

```powershell
.\gradlew.bat --no-daemon --no-build-cache :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --console=plain
python -m pip install --target .local-tools/python-deps -r scripts/trace-requirements.txt
python scripts/test_sync_vibe_trace.py
```

| 项目 | 实际结果 |
|---|---|
| Gradle | 成功，53 个任务执行，无 `FROM-CACHE`，约 1 分 36 秒 |
| JVM | 7 份 JUnit XML，69 项，0 失败/错误/跳过 |
| lint | 0 错误、12 警告（11 条依赖升级、1 条 UseKtx）、12 条信息；原目录为 13 警告，依赖升级提示少 1 条，未修改代码或屏蔽检查 |
| APK | 新检出中生成 `app/build/outputs/apk/debug/app-debug.apk` |
| 记录工具 | 6 项合成测试通过，不访问真实会话 |
| 检出状态 | 构建后已跟踪文件仍干净，所有生成物受忽略规则覆盖 |

本轮未在新检出的 APK 上重复执行设备测试。原目录同一应用源码的 API 26/35 各 60 项设备测试、实际安装和升级结果分别见[分页验证](pagination-validation.md)。不同构建生成 APK 不要求字节哈希相同，不能据此声称新 APK 已重新完成设备验收。

完整日志、JUnit XML、lint 报告和校验信息仅留本地。组员仍应按[开发环境](../development-environment.md)使用自己的 JDK/SDK 复现，并记录实际提交、命令、报告和剩余差异；当前验收范围见[状态矩阵](acceptance-status.md)。
