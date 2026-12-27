# Contributing · 参与开发

[English setup](README.md#build) · [中文构建说明](README.zh-CN.md#从源码构建) · [Private security reports · 私密安全报告](SECURITY.md)

You can work on replay, diagnostics and the documentation without a rooted device. Open [the viewer](docs/replay.html) from a local checkout or use the [network](https://linw-dev.github.io/pixel-helper/replay.html#network) and [Wi-Fi Calling](https://linw-dev.github.io/pixel-helper/replay.html) examples. On Android, open **Network recorder → Try a replay** to see both scenarios.

## Android editions

The [standalone recorder](recorder/AndroidManifest.xml) and [full app](AndroidManifest.xml) use separate launchers and app identities. Both compile the same sampling loop, archive, timeline, statistics and export code. [compile.sh](compile.sh) lists the recorder sources. The recorder includes the Kotlin runtime and icon resources. It excludes the root bridge, Shizuku, location reader and external probes. Simulated IMS readings are available in the examples.

`./build.sh recorder` builds `io.github.linw_dev.pixelhelper.recorder.local` for development. `./build.sh recorder-unsigned` produces `build/recorder-unsigned/aligned.apk` for separate signing under `io.github.linw_dev.pixelhelper.recorder`. It reads no keystore. The full app keeps `cn.lin.wificalling.kotlin`. Run `./compile.sh` before the shared JVM checks if you built only Recorder.

## Where to start

The Android sources are in [src/cn/lin/wificalling](src/cn/lin/wificalling). After building, run the focused check for the behavior you changed. The test script uses the Android-compatible JSON library described in the [build instructions](README.md#focused-tests).

| Area | Source | Focused check |
| --- | --- | --- |
| Default networks, history and replay | `NetworkObserver.kt`, `WatchService.kt`, `WatchArchive.kt`, `WatchChanges.kt`, `WatchLog.kt`, `WatchPage.kt`, `WatchExample.kt` | `./test.sh WatchLog` |
| Short LTE and NR signal exports | `SignalComparison.kt`, `SignalResults.kt` | `./test.sh SignalComparison` for Android changes. For the viewer, [select LTE 1300](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#channels). |
| IMS registration and diagnostics | `WatchBridge.kt`, `WfcDiagnosis.kt`, `ConnectionPoint.kt` | `./test.sh WfcDiagnosis ConnectionPoint` |
| Read-only comparison of two SIMs | `Dashboard.kt`, `CallingPage.kt` | `./test.sh SimCallComparison` |
| Redaction and diagnostic summaries | `CallLogParser.kt`, `DiagnosticSession.kt` | `./test.sh CallLogParser WfcDiagnosis` |
| Offline viewer | [docs/replay.html](docs/replay.html) | Open the affected example locally and inspect the relevant change. |

For a small replay case, see [the four synthetic readings](tests/WatchLogTest.java). With a 5-second interval, readings at 0, 5, 15 and 65 seconds account for 15 seconds of known state. The final 50 seconds are a gap. In the voice example, simultaneous LTE and NR rows represent one instant. Count its duration once.

For a selected range, check each original interval for gaps before clipping it. In the example above, seconds 12–17 include three known seconds and two seconds of the 50-second gap. A range entirely between regular readings should identify the preceding reading used for the estimate.

[Changes between readings](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#between) record when the app received a network callback. In the archive, only scheduled rows use `ms`. Entries with `observed_ms` stay out of rates, gap detection and the three-column CSV. Keep the first and last scheduled readings unchanged even when the user stops after an update.

In the [six-update example](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#review), only 08:01–08:02 and 08:03–08:04 qualify for review. Count a pair of validated readings once if it contains a strictly intervening `OFFLINE`, `WAITING`, `PORTAL` or `LOCAL` update. Exclude sampling gaps. The two example JSON files have identical scheduled readings and flag one and two intervals respectively. A CSV has no change log. [Watch the interval selection](https://linw-dev.github.io/pixel-helper/media/review-en.mp4) in the 24-second simulation.

User marks use `marked_ms` and stay in the local archive. For network sessions with updates, `WatchLog.networkReplay()` writes a separate `pixel-helper-network-v1` JSON object with `interval_s`, `readings` (`ms`) and `updates` (`observed_ms`). Both arrays contain only elapsed times, network types and validation states. Exclude start times, marks and SIM data. Check [the one-minute example](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#between) by selecting a purple tick.

The [missing-minute example](https://linw-dev.github.io/pixel-helper/replay.html#compare) gives a quick check for changes to comparison math. Nine validated minutes out of nine known minutes can mean 90% to 100% over ten minutes. Android and the viewer should agree. When translating the recorder, change the two `watch.xml` resource files and display labels in `WatchText.kt` or `WatchLog.kt`. Keep stored values and CSV fields stable so older recordings still open.

Short signal exports use a different calculation. The [four synthetic rows](tests/SignalComparisonTest.java) in `channelFilterAndCsv` put baseline and current measurements in one CSV. Count each nonblank value once per metric, grouped by technology. Across LTE the mean RSRP changes by −0.5 dB. On channel 1300 it changes by +4 dB. Neither RSRQ nor SINR has both values on that channel.

When reporting a problem or opening a pull request, explain what you expected, what happened and what you checked. Distinguish simulated results from device observations. Use invented values in examples. Keep logs, identifiers, exported recordings, backups and signing keys private. There is no need to place a call or change modem settings to contribute.

## 中文

[独立采集版](recorder/AndroidManifest.xml)与[完整版](AndroidManifest.xml)共用采样循环、历史、回放、统计与导出。[compile.sh](compile.sh) 列出采集版源码，不编入 Root 桥接、Shizuku、定位读取和外部探测，保留模拟通话示例。`./build.sh recorder` 生成包名带 `.local` 的自测版，`./build.sh recorder-unsigned` 生成待独立签名的 `build/recorder-unsigned/aligned.apk`，不读取密钥。仅构建采集版后，需先运行 `./compile.sh` 再执行共用 JVM 定向检查。

无需 Root 也能改进回放、诊断与文档。下载源码后可离线打开 [docs/replay.html](docs/replay.html)，也能在线体验[网络验证](https://linw-dev.github.io/pixel-helper/replay.html#network)和[通话注册](https://linw-dev.github.io/pixel-helper/replay.html)。在应用首页点「网络采集 → 体验采集回放」可查看这两段示例。

上表列出网络与采集、主服务信号、IMS 与双卡对照、日志脱敏及网页回放的主要文件和定向检查。可从 [WatchLogTest.java](tests/WatchLogTest.java) 的四次模拟读数入手。间隔设为 5 秒时，第 0、5、15、65 秒的读数中，最后 50 秒属于空档，只有前 15 秒参与统计。CSV 里同一时刻的 LTE 和 NR 各占一行，时长只计一次。

局部回放先按原始读数间隔判断空档，再计算与所选时段重叠的部分。上例第 12 到 17 秒中，前 3 秒已知，后 2 秒属于原来的 50 秒空档。如果整段都在两次正常读数之间，应说明估算所用的前一次读数。

[网络变化补记](https://linw-dev.github.io/pixel-helper/replay.html?lang=zh#between)保存收到系统回调的相对时刻。历史文件用 `ms` 标记定时读数，用 `observed_ms` 标记补记。补记不参与占比、空档和三列 CSV，即使最后一次补记发生在末次定时读数之后也一样。

[六条补记示例](https://linw-dev.github.io/pixel-helper/replay.html?lang=zh#review)中，只有 08:01–08:02 和 08:03–08:04 可复查。两端读数都已验证，严格介于两者之间的补记出现 `OFFLINE`、`WAITING`、`PORTAL` 或 `LOCAL` 即算一段。同一区间只计一次，排除采集空档。对比这两个示例 JSON，定时读数相同，可复查时段分别为 1 段和 2 段。CSV 不包含补记。 [看 24 秒模拟演示](https://linw-dev.github.io/pixel-helper/media/review-zh.mp4)。

手动标记使用 `marked_ms`，仅留在本机历史内。含补记的网络记录可用 `WatchLog.networkReplay()` 导出 `pixel-helper-network-v1` 格式的 JSON。`interval_s` 是采样间隔，`readings` 和 `updates` 数组分别使用 `ms` 与 `observed_ms`，只保留相对时间、网络类型和验证状态。请勿加入开始时间、标记或 SIM 信息。可点[一分钟示例](https://linw-dev.github.io/pixel-helper/replay.html?lang=zh#between)里的紫色短线检查回放。

短时[主服务信号对比](https://linw-dev.github.io/pixel-helper/replay.html?lang=zh#channels)的 CSV 在同一份文件中保存基准和本次观测，各指标按制式分开，按有效值计数求均值。示例来自 [SignalComparisonTest.java](tests/SignalComparisonTest.java) 的 `channelFilterAndCsv`。切到 LTE 1300 后，RSRP 变化从 −0.5 dB 变为 +4 dB，RSRQ 和 SINR 各有一侧缺失，均不计算差值。

改动对比算法时，可对照[缺测一分钟示例](https://linw-dev.github.io/pixel-helper/replay.html#compare)。已知 9 分钟全部通过验证，10 分钟的全程占比可能在 90% 到 100% 之间。安卓端和网页应给出相同结果。翻译采集功能时，修改两份 `watch.xml` 及 `WatchText.kt`、`WatchLog.kt` 中的显示文案。保持存储值和 CSV 字段不变，以便读取旧记录。

反馈或提交改动时，请简述预期、实际结果和已做的检查，并区分模拟数据与真机观察。示例请使用虚构数据，勿提交日志、个人标识、实际采集文件、备份或签名密钥。无需为参与项目而拨打电话或修改基带。
