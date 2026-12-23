# Contributing · 参与开发

[English setup](README.md#build) · [中文构建说明](README.zh-CN.md#从源码构建) · [Private security reports · 私密安全报告](SECURITY.md)

You can work on replay, diagnostics and the documentation without a rooted device. Open [the viewer](docs/replay.html) from a local checkout, or use the [network](https://linw-dev.github.io/pixel-helper/replay.html#network) and [Wi-Fi Calling](https://linw-dev.github.io/pixel-helper/replay.html) examples. On Android, search for **采集示例** to open the same Wi-Fi Calling scenario.

## Where to start

The Android sources are in [src/cn/lin/wificalling](src/cn/lin/wificalling). After building, run the focused check for the behavior you changed. The test script uses the Android-compatible JSON library described in the [build instructions](README.md#focused-tests).

| Area | Source | Focused check |
| --- | --- | --- |
| Default networks and session replay | `NetworkObserver.kt`, `WatchService.kt`, `WatchLog.kt`, `WatchPage.kt` | `./test.sh WatchLog` |
| IMS registration and SIM comparisons | `WatchBridge.kt`, `WfcDiagnosis.kt`, `ConnectionPoint.kt` | `./test.sh WfcDiagnosis ConnectionPoint` |
| Redaction and diagnostic summaries | `CallLogParser.kt`, `DiagnosticSession.kt` | `./test.sh CallLogParser WfcDiagnosis` |
| Offline viewer | [docs/replay.html](docs/replay.html) | Open the affected example locally and inspect the relevant change. |

For a small replay case, see [the four synthetic readings](tests/WatchLogTest.java). With a 5-second interval, readings at 0, 5, 15 and 65 seconds account for 15 seconds of known state. The final 50 seconds are a gap. In the voice example, simultaneous LTE and NR rows represent one instant. Count its duration once.

When reporting a problem or opening a pull request, explain what you expected, what happened and what you checked. Distinguish simulated results from device observations. Use invented values in examples. Keep logs, identifiers, exported recordings, backups and signing keys private. There is no need to place a call or change modem settings to contribute.

## 中文

无需 Root 也能改进回放、诊断与文档。下载源码后可离线打开 [docs/replay.html](docs/replay.html)，也能在线体验[网络验证](https://linw-dev.github.io/pixel-helper/replay.html#network)和[通话注册](https://linw-dev.github.io/pixel-helper/replay.html)。应用内搜索「采集示例」可查看同一段通话记录。

上表依次列出网络与采集、IMS 与双卡对照、日志脱敏及网页回放的主要文件和定向检查。可从 [WatchLogTest.java](tests/WatchLogTest.java) 的四次模拟读数入手。间隔设为 5 秒时，第 0、5、15、65 秒的读数中，最后 50 秒属于空档，只有前 15 秒参与统计。CSV 里同一时刻的 LTE 和 NR 各占一行，时长只计一次。

反馈或提交改动时，请简述预期、实际结果和已做的检查，并区分模拟数据与真机观察。示例请使用虚构数据，勿提交日志、个人标识、实际采集文件、备份或签名密钥。无需为参与项目而拨打电话或修改基带。
