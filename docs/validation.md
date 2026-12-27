# Pixel 助手 4.8.0 · 验证率 100% 时，核对两次读数之间的变化

[English results](#recorder-480) · [安装指南](https://linw-dev.github.io/pixel-helper/recorder.html?lang=zh#review) · [24 秒模拟回放](https://linw-dev.github.io/pixel-helper/media/review-zh.mp4)

以下为 2026 年 12 月 27 日 UTC 的 Android 16 AOSP ARM64 模拟器实测。截图采用模拟器本地时间（太平洋时间）。模拟器允许通知，关闭了模拟移动数据，开始前 Wi-Fi 已通过 Android 验证。本文只描述独立采集版。

## 两次短暂变化都发生在定时读数之间

用正式签名的 4.7.0 从 12-26 21:19:59 开始，选择 5 分钟、每 60 秒一次，并开启补记。在第 70 秒和第 190 秒关闭模拟器 Wi-Fi，各约 15 秒后重新打开，两次都在期间点「标记此刻」。到时自动结束，**6 次定时读数、100.0% 系统验证率、2 个标记、6 条补记**。

| 从开始算起 | 前一次已验证读数 | 未见默认网络 | Wi-Fi 尚未验证 | Wi-Fi 已验证 | 后一次已验证读数 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 第一段 | 01:00.010 | 01:10.513 | 01:30.165 | 01:36.145 | 02:00.049 |
| 第二段 | 03:00.039 | 03:10.559 | 03:29.963 | 03:35.690 | 04:00.018 |

中间三列是应用收到 Android 通知的时刻。Wi-Fi 开关、网络重新连接、Android 验证和通知送达可能发生在不同时间。不能用两条补记的时间差推算实际断网时长。

## 从 4.7.0 覆盖升级

在同一台模拟器上用同一签名的 4.8.0（40800）覆盖安装。三条记录及四次标记都保留了。打开 21:19:59 的记录，点「[网络变化补记 → 可复查 2 段](screens/recorder-review-zh-4.8.png)」，翻到第二页，点「[回看这段](screens/recorder-jump-zh-4.8.png)」。时间轴放大到 21:22:59–21:23:59，定位在 21:23:10 收到的「未见默认网络」。这段有 1 个标记和 3 条补记，定时验证率仍为 100.0%。

## 用同一条旧记录做基准

点「[保留为基准](screens/recorder-baseline-zh-4.8.png)」，重启采集版。这条最早的记录排在历史、[网络记录一览](screens/recorder-overview-zh-4.8.png)和同类对比列表第一位。打开 21:27:53 的记录，选择这条基准。[两次采集对比](screens/recorder-compare-zh-4.8.png)显示了两类信息。

| 采集开始 | 定时读数 | 系统验证率 | 定时读数估算的未验证时段 | 系统补记 |
| --- | ---: | ---: | --- | --- |
| 21:19:59 | 6 / 6 | 100.0% | 0 段 | 6 条，可复查 2 段 |
| 21:27:53 | 61 / 61 | 86.7% | 1 段，最长和合计均为 40 秒 | 未开启 |

两次已知时长都是 5 分钟，采样空档均为 0。第二次每 5 秒采一次，在第 63 秒关闭模拟器 Wi-Fi，第 90 秒打开。定时读数估算出 35 秒未见默认网络、40 秒未通过系统验证。两次切网时机和采样间隔都不同，13.3 个百分点的差值无法说明网络变差。

## 历史已满，取消后会怎样？

升级前还留了一条 21:27:02 的短记录，带 1 个标记。升级后又录了 5 条短记录。此时名额已满，从基准打开「[按原计划复测](screens/recorder-repeat-zh-4.8.png)」选中 60 秒和 5 分钟，补记默认关闭。中英文都预告下一次会移除 21:27:02 那条，而最早的基准会留下。取消后仍有 8 条，服务没有启动。

另在独立的 `.local` 自测版中检查了改选基准、取消更换、解除保留和删除已保留记录。更换前列出新旧两条记录的时间。手动删除已保留的基准需要确认，提示中包含开始日期和时间。

## 第九次采集，手动结束

用 4.8.0 在 12-26 21:45:24 再次开始采集。设为每 15 秒一次，计划上限 8 小时，打开补记。收到首条已验证的 Wi-Fi 读数后返回桌面、熄屏，期间未主动切换网络。唤醒前服务仍在运行。我们手动结束采集，[历史记录](screens/recorder-history-zh-4.8.png)仍有 8 条。最早的基准与两次标记仍在，清理的是预告的 21:27:02 那条。

[采样详情](screens/recorder-timing-zh-4.8.png)显示 **531 次定时读数、2 小时 12 分 30 秒、0 次空档**。首末读数在第 0.014 秒和 7,950.014 秒，最长间隔 15.156 秒。系统验证率 100.0%，补记 0 条。界面标出末次读数早于上限。1,921 次是 8 小时的计划值。这次只验证了提前结束和保留记录，未验证 4.8.0 的 8 小时自动停止。模拟器无法代表实体手机的深度休眠或耗电。

## 把三份记录带到离线回放页

用 4.8.0 将最早的旧记录导出为回放 JSON，另外两次分别导出 CSV。在离线 Chrome 中打开本版的独立 HTML，用 JSON 作基准，第二段定位在 +00:03:10.559。打开 61 次读数的 CSV，系统验证率是 86.7%。点「沿用基准，换一份」，选择 531 次读数的 CSV。基准仍有 6 次定时读数和 2 段可复查，本次显示「CSV 未含补记」，最长间隔为 15.156 秒。三次导入期间未观察到外部 HTTP 请求。没有公开导出文件。

## 与网页示例的区别

[网页示例](https://linw-dev.github.io/pixel-helper/replay.html?lang=zh#review)是独立编写的模拟数据，同样有 6 条补记。中间的 08:02:50 只是切换到已验证的移动网络，另两个区间各算一段。浏览器只在本页读取导入的文件。示例不包含本次模拟器的采集文件。

在离线 Chrome 中，先打开该示例 JSON 作基准，再与[两条补记的示例](https://linw-dev.github.io/pixel-helper/replay.html?lang=zh#between)对比，可复查段数为 2 → 1。误选通话 CSV 或取消间隔选择，原对比保持不变。点「沿用基准，换一份」，选一份 5 秒间隔的模拟网络 CSV，仍以第一份为基准，本次显示「CSV 未含补记」。结束对比后可用这份 CSV 作新基准。

## Recorder 4.8.0

[Installation guide](https://linw-dev.github.io/pixel-helper/recorder.html?lang=en#review) · [24-second simulation](https://linw-dev.github.io/pixel-helper/media/review-en.mp4)

**Upgrade.** On December 27, 2026 UTC, we installed the release-signed Recorder 4.8.0 (40800) over 4.7.0 on the same Android 16 AOSP ARM64 emulator. Notifications were allowed and mobile data was off. The screenshots use Pacific time. All three recordings and four marks survived the upgrade.

**Six readings, six updates.** In the 21:19:59 run on 4.7.0, we sampled once a minute with change logging enabled. We turned the emulator’s Wi-Fi off 70 and 190 seconds into the run, marked both moments and turned Wi-Fi back on after about 15 seconds each time. All six scheduled readings showed validated Wi-Fi. The table above gives the receipt times of all six Android updates. Delivery can lag, so differences between these times cannot establish outage duration.

In 4.8.0, [Intervals to review](screens/recorder-review-en-4.8.png) showed two intervals. On the second page, [Replay this interval](screens/recorder-jump-en-4.8.png) zoomed to 21:22:59–21:23:59 and selected the first update at 21:23:10, when the app could see no default network. The timeline showed one mark and three updates. Scheduled validation stayed at 100.0%.

**Comparing sessions.** After [Keep as baseline](screens/recorder-baseline-en-4.8.png) and an app restart, the oldest recording appeared first in History, [Network overview](screens/recorder-overview-en-4.8.png) and the baseline picker. We [compared it with the 21:27:53 recording](screens/recorder-compare-en-4.8.png). Each had five minutes of known time and no sampling gaps.

| Start | Readings | Android validated | Unvalidated periods from scheduled readings | Change log |
| --- | ---: | ---: | --- | --- |
| 21:19:59 | 6 / 6 | 100.0% | None | 6 updates, 2 intervals to review |
| 21:27:53 | 61 / 61 | 86.7% | 1, longest and total both 40 s | Off |

For the second recording we sampled every five seconds, turned Wi-Fi off at 63 seconds and back on at 90. Scheduled readings suggested 35 seconds without a visible default network and 40 seconds without validation. Both the sampling interval and the timing of the network changes differed. The 13.3 percentage point difference does not establish a decline in network quality.

**A full history.** We added five short recordings. [Repeat this plan](screens/recorder-repeat-en-4.8.png) on the pinned recording selected a 60-second interval and a five-minute limit with change logging off. Both languages identified the 21:27:02 session with one mark as next to go. Cancelling left all eight sessions in place. In a separate `.local` build, we switched, unpinned and deleted test baselines. The switch prompt showed both start times and the delete prompt identified the pinned session by date and time.

**The ninth recording.** At 21:45:24 we started Recorder 4.8.0 with a 15-second interval, an eight-hour limit and change logging on. After the first validated Wi-Fi reading we went home, turned the display off and left the network untouched. The service was still running before we woke the display. We stopped the run manually. [History](screens/recorder-history-en-4.8.png) still contained eight sessions. The oldest recording and both its marks survived. The 21:27:02 session named in the warning was gone.

[Sampling details](screens/recorder-timing-en-4.8.png) showed **531 readings over 2 h 12 min 30 s with zero gaps**. The first and last readings were at 0.014 and 7,950.014 seconds. The longest interval was 15.156 seconds. Android validation was 100.0% with zero updates. The app flagged the early finish. The full eight-hour target was 1,921 readings. This run did not test automatic stopping at eight hours, deep sleep on a phone or battery use.

**Three exported files.** We exported the earliest session as replay JSON and the other two runs as CSVs using 4.8.0. In offline Chrome, the standalone viewer located the second interval’s first unvalidated update at +00:03:10.559. The 61-reading CSV showed 86.7% validation. **Keep baseline, open next** brought up the 531-reading CSV with a 15.156-second longest interval. The JSON baseline retained six readings and two intervals to review. Both CSVs were identified as lacking updates. We observed no external HTTP requests and kept the files private.

**Simulated comparison.** The [viewer example](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#review) uses six synthetic updates. The switch to validated mobile data at 08:02:50 leaves two intervals to review. In offline Chrome we compared that JSON with the [two-update example](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#between), yielding two intervals versus one. Selecting an IMS CSV by mistake or cancelling interval selection left the comparison intact. **Keep baseline, open next** retained the original totals for a third file, a simulated five-second network CSV without updates. After ending the comparison, we could use that CSV as the new baseline.

# Pixel 助手 4.7.0 · 找到一段旧记录，回看标记，按原计划复测

[English results](#recorder-470) · [安装指南](https://linw-dev.github.io/pixel-helper/recorder.html?lang=zh#overview) · [看 24 秒操作实录](https://linw-dev.github.io/pixel-helper/media/history-zh.mp4)

2026 年 12 月 26 日 UTC，在同一台 Android 16 AOSP ARM64 模拟器上，从正式签名的 4.6.0 直接覆盖安装 4.7.0（40700）。下表的时刻采用模拟器本地时间。

## 五条旧记录都在

[历史记录 → 网络记录一览](screens/recorder-overview-zh-4.7.png)列出了三个版本的五条记录。每条记录的已知时长均覆盖实录时长，空档为零。最早的记录提前停止，末次读数只有 4 分钟，一览页保留了原来的 5 分钟上限提示。

| 开始时间 | 采集版本 | 间隔 | 实录 | 系统验证率 | 标记 | 补记 |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| 12-26 08:40:24 | 4.6 | 15 秒 | 30 分钟 | 100.0% | 4 | 未开启 |
| 12-26 08:07:15 | 4.6 | 60 秒 | 5 分钟 | 100.0% | 2 | 3 |
| 12-25 23:53:21 | 4.5 | 60 秒 | 8 小时 | 50.4% | 0 | 1 |
| 12-25 23:42:50 | 4.5 | 60 秒 | 5 分钟 | 100.0% | 0 | 3 |
| 12-25 23:34:48 | 4.4 | 60 秒 | 4 分钟 | 100.0% | 0 | 未开启 |

## 回看第二个标记

打开 08:07:15 那次采集，[第 2 个标记](screens/recorder-marks-zh-4.7.png)仍在开始后 138.306 秒。点「回看标记前后各 1 分钟」，[时间轴](screens/recorder-around-zh-4.7.png)定位到 08:08:33–08:10:33，显示一个蓝点和三条紫色短线。这两分钟的定时读数都已通过验证。补记单独显示，无法据此推算断网时长。

在「按时间定位」中[输入 080928 和 080950](screens/recorder-time-zh-4.7.png)。这 22 秒内只有标记，没有定时读数。[结果页](screens/recorder-range-zh-4.7.png)注明 100.0% 源于 08:09:15 的前一次读数。短时间内网络是否一直可用，定时读数无法证明。

## 复测与记录上限

打开 4.5 的 8 小时记录，点[按原计划复测](screens/recorder-repeat-zh-4.7.png)，间隔和时长上限分别选中 60 秒和 8 小时。旧记录开启过补记，新计划的补记开关保持关闭。中英文界面均可取消，确认前没有启动采集。

另用包名带 `.local` 的自测版检查容量。第 8 次开始前没有替换提示。准备第 9 次时，确认页列出最早一条记录的开始时间、类型和标记次数。取消后仍有 8 条记录。

## 按 4.5 的计划复测 8 小时

从同一条旧记录再次打开复测，手动开启补记后确认开始。模拟器的 Wi-Fi 已连接，移动数据关闭，允许通知。首次读数后返回桌面并熄屏，全程没有主动切换网络。到达 8 小时上限后，先确认服务已停止、屏幕仍关闭，再打开结果。

**[定时读数 481 / 481，采样空档 0 次](screens/recorder-timing-zh-4.7.png)**。首末读数在第 0.003 和 28,800.013 秒，最长间隔为 60.202 秒。[新的一览页](screens/recorder-retest-zh-4.7.png)显示系统验证率 100.0%、未验证 0 段、补记 0 条。上一条 30 分钟的记录则显示「未开启补记」。

点「与历史记录对比 → 网络记录一览」，从五条可选基准中选择 12-25 23:53:21 的记录。[对比页](screens/recorder-compare-zh-4.7.png)显示两次各有 8 小时已知时长，系统验证率从 50.4% 到 100.0%，相差 49.6 个百分点。[4.5 那次](#recorder-450)没有授予通知权限，中途手动关闭过 Wi-Fi，重新打开后直到亮屏才观察到重连。**两次条件不同，差值不能说明版本升级改善了网络。** 模拟器结果无法推断手机的深度休眠、耗电或实际断网时间。

## Recorder 4.7.0

[Installation guide](https://linw-dev.github.io/pixel-helper/recorder.html?lang=en#overview) · [Watch the 24-second walkthrough](https://linw-dev.github.io/pixel-helper/media/history-en.mp4)

**Upgrade.** On December 26, 2026 UTC, we installed release-signed Recorder 4.7.0 (40700) over 4.6.0 on the same Android 16 AOSP ARM64 emulator. [Network overview](screens/recorder-overview-en-4.7.png) retained the five recordings listed above. Both 4.6 sessions showed 100.0% validation. The 30-minute session had four marks with the change log off. The five-minute session had two marks and three updates. The 4.5 sessions showed one update over eight hours and three over five minutes. The four-minute 4.4 session still showed that the last reading fell short of its five-minute limit. All five had zero gaps.

**Replay.** In the 08:07:15 recording, [the second mark](screens/recorder-marks-en-4.7.png) was still at +00:02:18.306. Choosing **Replay up to 1 min on each side** [showed 08:08:33–08:10:33](screens/recorder-around-en-4.7.png) with one mark and three Android updates. Both scheduled readings showed validated Wi-Fi. The updates cannot establish the duration of an outage.

**Between readings.** We [entered 080928 and 080950](screens/recorder-time-en-4.7.png) in Find time. Those 22 seconds contained one mark and no scheduled readings. The [range view](screens/recorder-range-en-4.7.png) identified 08:09:15 as the reading behind the 100.0% estimate. It cannot establish continuous connectivity.

**Repeat a plan.** In the eight-hour 4.5 session, [Repeat this plan](screens/recorder-repeat-en-4.7.png) selected a 60-second interval and an eight-hour limit. The original had the change log on. The new plan left it off. We could cancel in English and Chinese without starting a recording.

**Separate capacity check.** In a `.local` build, the eighth plan showed no replacement warning. The ninth identified the oldest record by start time, type and mark count. Cancelling left all eight sessions intact.

**Eight-hour repeat.** We opened the 4.5 plan again, enabled the change log manually and started recording. Notifications were allowed, Wi-Fi was connected and mobile data was off. We returned to the home screen after the first reading, turned off the display and left network settings untouched. After eight hours, the service had stopped and the display was still off.

[Sampling details](screens/recorder-timing-en-4.7.png) showed **481 of 481 readings and zero gaps**. The first and last readings arrived at 0.003 and 28,800.013 seconds. The longest interval was 60.202 seconds. [Network overview](screens/recorder-retest-en-4.7.png) showed 100.0% Android validation, zero unvalidated periods and zero updates. The previous 30-minute session showed that the change log was off.

In **Compare sessions → Network overview**, we picked the 12-25 23:53:21 recording from five eligible baselines. The [comparison](screens/recorder-compare-en-4.7.png) showed eight hours of known time for each recording and a 49.6 percentage point difference in validation, from 50.4% to 100.0%. [The 4.5 run](#recorder-450) had notifications off. We toggled Wi-Fi in that run and only observed reconnection after the screen woke. **The different conditions prevent attributing the difference to the upgrade.** These emulator results cannot establish deep sleep, battery use or actual outage times on a phone.

# Pixel 助手 4.6.0 · 对照卡顿标记和系统补记

[English results](#recorder-460) · [安装指南](https://linw-dev.github.io/pixel-helper/recorder.html?lang=zh#marks) · [看 21 秒操作实录](https://linw-dev.github.io/pixel-helper/media/marks-zh.mp4)

2026 年 12 月 26 日 UTC，Android 16 AOSP ARM64 模拟器。覆盖升级和以下 5 分钟测试使用正式签名的采集版 4.6.0（40600）。只在模拟器里切换 Wi-Fi。实测无法代表实体手机、运营商或具体网站的可用性。

## 两次定时读数都已验证，为什么中间还能看到变化？

允许通知，打开「补记网络变化」，每 60 秒采一次。模拟器的移动数据已关闭。开始后第 7.063 秒在应用里点第一次标记。第 2 分钟过后关闭 Wi-Fi，展开采集通知点第二次标记，再打开 Wi-Fi。

| 距开始 | 来源 | 看到什么 |
| ---: | --- | --- |
| 120.075 秒 | 定时读数 | Wi-Fi 已验证 |
| 132.472 秒 | 系统补记 | 未见默认网络 |
| 138.306 秒 | 通知中的手动标记 | 只记录点击时刻 |
| 157.349 秒 | 系统补记 | Wi-Fi 尚未验证 |
| 158.667 秒 | 系统补记 | Wi-Fi 已验证 |
| 180.012 秒 | 定时读数 | Wi-Fi 已验证 |

[我的标记](screens/recorder-marks-zh-4.6.png)列出前后两条定时读数，以及区间内离标记最近的前后各一条补记。[时间轴](screens/recorder-changes-zh-4.6.png)可打开完整的补记列表。补记表示应用收到 Android 通知的时刻。它们可能延迟或遗漏，无法用来确定实际断网时长或卡顿原因。

到时自动结束。结束后终止应用的后台进程，再点完成通知，新进程打开了对应记录。**定时读数 6 / 6，系统验证率 100.0%，采样空档 0 次，标记 2 次，补记 3 条。** 首末读数在第 0.012 和 300.092 秒，按导出的毫秒时间计算，最长间隔 60.079 秒。

## 30 分钟内标记 4 次，跨过第 5 分钟

同一台模拟器上使用正式签名的 4.6.0，每 15 秒一次，关闭补记。每次在应用内点「标记此刻」后熄屏。标记分别落在 +00:00:05.023、+00:03:42.088、+00:05:35.157、+00:07:14.020。到时自动停止，确认服务已结束时模拟器仍然熄屏。

重新启动应用后，从历史记录打开这次采集，定时读数 **121 / 121**，空档 0 次，标记 4 次。「回看最集中的 5 分钟」找到了[08:43:22 至 08:48:22 的 3 个标记](screens/recorder-window-en-4.6.png)，覆盖第 5 分钟前后的三个时刻。点中间的圆点，打开[原记录的第 3 个标记](screens/recorder-window-mark-en-4.6.png)，前后两次定时读数在 +00:05:30.003 与 +00:05:45.122。全程未切换网络。

## 从 4.5.0 升级，回看前一晚的 8 小时

4.5.0 熄屏采集 8 小时并自动结束后，直接覆盖安装 4.6.0。[采样详情](screens/recorder-upgrade-en-4.6.png)显示采集版本 4.5.0、查看版本 4.6.0。旧记录保留 **481 / 481 次定时读数、1 条补记、0 次空档**。最长间隔仍为 60.182 秒。

在「回看最集中的 5 分钟」选择「网络变化补记」，[时间轴放大到 03:52:02–03:57:02](screens/recorder-long-en-4.6.png)。切换页签再返回，区间保持不变。点紫色短线，定位到 +04:01:10.454 收到的「未见默认网络」。这个时刻比下一次定时读数早约 50 秒。

**离线回放**　用 4.6.0 分别导出上面两次采集的回放 JSON。在离线 Chrome 中用回放页 4.6.1 打开，分别读出 6 次定时读数和 3 条补记、481 次定时读数和 1 条补记，未发出外部请求。旧记录按相对时间定位到 +04:01:10.454。两份文件都只含格式、间隔、定时读数和补记。文件内容没有开始日期、时钟时间或手动标记。文件名仍含导出时间，请勿公开上传。

**另外两项检查**　在关闭补记的 `.local` 开发版中，两次标记后立即停止，保留 2 次标记和 1 次定时读数。应用提示没有后续读数。用内置[网络示例](screens/recorder-time-zh-4.6.png)输入 `080322`，可对照 08:03:15 和 08:03:30 两条读数。

## Recorder 4.6.0

[Installation guide](https://linw-dev.github.io/pixel-helper/recorder.html?lang=en#marks) · [Watch the 21-second walkthrough](https://linw-dev.github.io/pixel-helper/media/marks-en.mp4)

On 26 December 2026 UTC, we tested the release-signed APK (40600) on an Android 16 AOSP ARM64 emulator. Only the emulator’s Wi-Fi changed. Results do not establish performance on a phone, carrier or particular website.

**Five minutes, two marks.** We allowed notifications, enabled the change log, disabled mobile data and used a 60-second interval. We tapped **Mark now** in the app at 7.063 seconds. We then switched Wi-Fi off, marked the moment from the expanded notification and switched Wi-Fi back on.

| Elapsed | Source | Observation |
| ---: | --- | --- |
| 120.075 s | Scheduled | Wi-Fi validated |
| 132.472 s | Android update | No default network visible |
| 138.306 s | Mark from notification | Time of tap only |
| 157.349 s | Android update | Wi-Fi without validation |
| 158.667 s | Android update | Wi-Fi validated |
| 180.012 s | Scheduled | Wi-Fi validated |

[My marks](screens/recorder-marks-en-4.6.png) shows both adjacent readings and the closest update on each side within that interval. The [timeline](screens/recorder-changes-en-4.6.png) opens the full change log. The app timestamps updates on receipt. Updates may arrive late or be missed, so they cannot establish outage duration or the cause of a stall.

Recording stopped at the time limit. We terminated the background app process and tapped the completion notification. A new process opened the correct recording with **6/6 scheduled readings, 100.0% Android validation, zero gaps, two marks and three updates**. First and last readings arrived at 0.012 and 300.092 seconds. The longest interval calculated from the exported timestamps was 60.079 seconds.

**Four marks across a five-minute boundary.** In a separate 30-minute test on the same emulator we set a 15-second interval, left the change log off and turned the screen off after each mark. We kept the network unchanged. The marks fell at +00:00:05.023, +00:03:42.088, +00:05:35.157 and +00:07:14.020. The service had stopped at the limit while the screen was still off. Relaunching the app showed **121/121 readings**, zero gaps and all four marks. The [busiest window, 08:43:22 to 08:48:22](screens/recorder-window-en-4.6.png), included the last three marks. Tapping its middle dot [opened mark 3 of 4](screens/recorder-window-mark-en-4.6.png), between readings at +00:05:30.003 and +00:05:45.122.

**Upgrade from 4.5.0.** We installed 4.6.0 over 4.5.0 after an eight-hour screen-off recording. [Sampling details](screens/recorder-upgrade-en-4.6.png) identified both versions and retained 481 of 481 scheduled readings, one update, zero gaps and a longest interval of 60.182 seconds. Choosing **Find the busiest five minutes → Network change log** [zoomed to 03:52:02–03:57:02](screens/recorder-long-en-4.6.png). The range held after switching tabs. Tapping the purple tick opened the update at +04:01:10.454, about 50 seconds before the next scheduled reading.

**Offline replay.** We exported both sessions as JSON using 4.6.0. Viewer 4.6.1 opened them in offline Chrome with no external requests. It showed six scheduled readings and three updates for the new session, and 481 readings and one update for the older one. That update was at +04:01:10.454. Both files contained only the format, interval, readings and updates. Neither included marks, dates or wall-clock times in the content. The filename still contains the export time. Keep the files private.

**Separate checks.** In a `.local` build with the change log off, stopping immediately after marking twice saved both marks and just one scheduled reading. The app indicated there was no later reading. In the built-in [network example](screens/recorder-time-en-4.6.png), entering `080322` showed the readings at 08:03:15 and 08:03:30.

# Pixel 助手 4.5.0 · 两次采样之间的网络变化

[English results](#recorder-450) · [安装与使用](https://linw-dev.github.io/pixel-helper/recorder.html?lang=zh) · [一分钟模拟示例](https://linw-dev.github.io/pixel-helper/replay.html?lang=zh#between)

2026 年 12 月 26 日 UTC，Android 16 AOSP ARM64 模拟器。以下升级和 5 分钟采集使用正式签名的采集版，未授予通知权限。只在模拟器中切换网络。

## 提前停止与覆盖升级

用 4.4.0 选择 5 分钟、每 60 秒一次，在第 5 次读数之后手动停止。旧版结果为 4 分钟、5 次读数。直接覆盖安装 4.5.0（40500），同一条历史记录仍有 5 次读数。新版提示末次读数早于 5 分钟上限，统计到该读数为止。

采样详情显示计划 6 次、末次在第 240.056 秒、空档 0 次。**没有空档也可能缺少末次读数。** 旧记录未保存采集版本，该项显示「—」，查看版本显示 4.5.0。旧记录未出现补记。

## 定时采样与补记

打开「补记网络变化」，设置每 60 秒一次、上限 5 分钟。模拟器内已关闭移动数据。在第 2 和第 3 次读数之间关闭 Wi-Fi，约 20 秒后重新开启。到时服务自行停止。重新打开历史记录，**定时读数 6 / 6，系统验证率 100.0%，空档 0 次**。首次和末次读数分别在第 0.004 和 300.074 秒，相邻读数最长间隔 60.131 秒。

| 距开始 | 来源 | 应用所见 |
| ---: | --- | --- |
| 60.090 秒 | 定时 | Wi-Fi 已验证 |
| 75.563 秒 | 补记 | 未见默认网络 |
| 100.465 秒 | 补记 | Wi-Fi 尚未验证 |
| 108.600 秒 | 补记 | Wi-Fi 已验证 |
| 120.019 秒 | 定时 | Wi-Fi 已验证 |

[看 16 秒操作实录](https://linw-dev.github.io/pixel-helper/media/changes-zh.mp4) · [采样详情截图](screens/recorder-timing-zh-4.5.png)

**时间的含义**　补记标注应用收到 Android 通知的时刻。通知可能延迟或遗漏，不能用两条通知的时间差确定断网时长。模拟器的结果不能代表特定手机、运营商或网站的可用性。

**另一次开发版测试**　在包名带 `.local` 的开发版里，第 60.032 秒是最后一次定时读数。第 68.541 秒收到「未见默认网络」后手动停止。末条补记保留在第二页，页面提示没有下次定时读数，统计仍止于第 60.032 秒。

**数据隔离**　用含 180.005 秒采样空档的合成记录做[定向检查](../tests/WatchLogTest.java)。补记落在空档内和末次定时读数之后，均未延长已知时长，定时事件、CSV 和公开统计摘要与不含补记的记录相同。当时的 4.5.0 离线回放页只在[模拟示例](https://linw-dev.github.io/pixel-helper/replay.html?lang=zh#between)展示模拟补记，打开本地 CSV 后会隐藏。

## 熄屏 8 小时，打开 Wi-Fi 开关后何时重新连上

同一台模拟器使用正式签名的 4.5.0，每 60 秒一次，开启补记，移动数据关闭。首次读数后熄屏。在本机时间 03:54:31 关闭模拟器 Wi-Fi，约 18 秒后重新打开开关。采集到时自行停止，确认服务已结束时设备仍在熄屏。

| 采样详情 | 结果 |
| --- | --- |
| 定时读数 | 481 / 481 |
| 首次与末次读数 | +0.003 秒、+28,800.012 秒 |
| 最长间隔、采样空档 | 60.182 秒、0 次 |
| 系统验证通过 | 50.4%，约 4 小时 2 分钟 |
| 未见默认网络 | 约 3 小时 58 分钟 |

第 4 小时 1 分 0.117 秒，定时读数仍为 Wi-Fi 已验证。第 4 小时 1 分 10.454 秒收到唯一一条补记，未见默认网络。从第 4 小时 2 分 0.152 秒的定时读数起，直到结束都未见默认网络。

模拟器系统记录显示，03:54:49 再次打开 Wi-Fi 后仍在断开状态。07:54:52 亮屏，约 4.6 秒后才收到连接事件。**开关打开和重新连上是两个不同的时刻。** 这是该次模拟器的表现，不能推断实体手机的熄屏重连、深度休眠或耗电情况。图表中的时长来自定时读数，无法确定实际断网的精确起止时间。

## Recorder 4.5.0

On 26 December 2026 UTC, we tested the release-signed APK on an Android 16 AOSP ARM64 emulator without granting notification permission. Only the emulator’s network settings changed.

**Upgrade from 4.4.0.** We stopped a five-minute recording after its fifth reading, before the final one was due. Installing 4.5.0 over 4.4.0 preserved all five readings and showed the early ending. The last reading was at 240.056 seconds. The app reported zero gaps and five of six planned readings. Even with zero gaps, a session can end early. The old recording had no change log or recorded version. The viewer version was 4.5.0.

**Five minutes at 60-second intervals.** We enabled change logging, disabled mobile data in the emulator and turned Wi-Fi off for about 20 seconds between readings two and three. The recorder stopped at the limit. History showed **6/6 readings, 100.0% Android validation and zero sampling gaps**. First and last readings arrived at 0.004 and 300.074 seconds. The longest interval was 60.131 seconds.

The scheduled readings at 60.090 and 120.019 seconds both showed validated Wi-Fi. In between, Android reported no visible default network at 75.563 seconds, Wi-Fi without validation at 100.465 seconds, and validated Wi-Fi at 108.600 seconds.

[Watch the 16-second walkthrough](https://linw-dev.github.io/pixel-helper/media/changes-en.mp4) · [Sampling details](screens/recorder-timing-en-4.5.png)

Updates are timestamped on receipt and may arrive late or be missed. Their times cannot establish outage duration. This emulator test does not establish real device, carrier or website availability.

**Separate development build.** In a `.local` build, the last scheduled reading was at 60.032 seconds. We stopped after a notification at 68.541 seconds. The change log retained that update on the second page, indicated there was no later scheduled reading and left the rates ending at 60.032 seconds.

**Data separation.** In a [synthetic check](../tests/WatchLogTest.java), updates during a 180.005-second gap and after the final reading left scheduled events, CSV and aggregate feedback unchanged. In the 4.5.0 offline viewer, opening a local CSV hid the updates from the [one-minute simulation](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#between).

### Eight hours with the screen off

The same signed build ran at 60-second intervals with the change log on and mobile data off. The screen went off after the first reading and was still off when we confirmed the service had stopped automatically. The recorder saved **481 of 481 readings with zero sampling gaps**. The first reading arrived at 0.003 seconds, the last at 28,800.012 seconds and the longest interval was 60.182 seconds.

Wi-Fi was still validated at +04:01:00.117. The only update, at +04:01:10.454, reported no visible default network. Scheduled readings from +04:02:00.152 onward showed the same state. Validation covered 50.4% of the recording, about four hours and two minutes. No default network was visible for about three hours and 58 minutes.

We switched the emulator’s Wi-Fi off at 03:54:31 local time and back on about 18 seconds later. Android’s Wi-Fi history showed it stayed disconnected after the switch went back on. A connection event arrived about 4.6 seconds after the screen woke at 07:54:52. These are emulator observations. They cannot establish a physical phone’s reconnection behavior, deep sleep, power use or exact outage times.

---

# Pixel 助手 4.4.0 · 保留历史升级与网络对比

[English results](#recorder-440) · [试用对比示例](https://linw-dev.github.io/pixel-helper/replay.html?lang=zh#mix) · [中英文安装指南](https://linw-dev.github.io/pixel-helper/recorder.html?lang=zh#mix) · [4.3 真机短测](#pixel-9-pro--android-17-真机短测)

2026 年 12 月 25 日 UTC，在 Android 16 AOSP 模拟器上使用正式签名的采集版。先用 GitHub 4.3.0（40300）采集 5 分钟，再直接覆盖安装 4.4.0（40400）。从历史记录打开旧记录，确认 61 次读数仍在。用新版再录 5 分钟，选择旧记录作为基准。

| 应用显示 | 4.3 基准 | 4.4 本次 |
| --- | ---: | ---: |
| 读数 / 计划 | 61 / 61 | 61 / 61 |
| Wi-Fi 已知时长 | 4 分钟 | 1 分钟 |
| 移动网络已知时长 | 1 分钟 | 4 分钟 |
| 整体验证率 | 100.0% | 100.0% |

两次均在模拟器内从 Wi-Fi 切到移动网络，服务到时自行停止。各网络的已知时段均通过验证。按基准时长重新估算后也是 100.0%。两次采样之间仍可能有短暂中断。第二次首读在第 0.004 秒，末次在第 300.004 秒，最长间隔 5.042 秒，采样空档 0 次。拖到时间轴起点会看到「等待首次读数」。修正英文回放按钮后，用最终安装包覆盖安装并重新打开了基准记录。

## Android 13 模拟器熄屏 8 小时

在独立的 Android 13 AOSP ARM64 模拟器上，用 4.3.0 开发版（包名带 `.local`）启动 8 小时网络采集，每 60 秒一次。未授予通知权限。开始后返回桌面并熄屏。第 4、6 小时检查时，系统仍显示熄屏，前台服务在运行。到时后先确认服务已停止，再唤醒模拟器。应用显示已达到时长上限，保存 481 次读数。

用同一临时签名覆盖安装 4.4.0 开发版，从「历史记录」打开这次采集。[采样详情截图](screens/recorder-history-8h-en-4.4.png)中的版本号是读取记录的版本。

| 指标 | 结果 |
| --- | ---: |
| 实际 / 计划读数（含起点和截止点） | 481 / 481 |
| 首次 / 末次读数距开始 | 0.005 / 28,800.070 秒 |
| 最长相邻间隔 | 60.207 秒 |
| 超过 150 秒的空档 | 0 次 |

模拟器熄屏不能代表真机深度休眠。没有测量耗电。按时读数也可能错过两次采样之间的网络变化。

## 交互示例

**两种网络各自改善，整体为何下降？** 下面是[模拟示例](https://linw-dev.github.io/pixel-helper/replay.html?lang=zh#mix)，与上面的升级实测分开。基准中 Wi-Fi 用 8 分钟，验证率 87.5%，移动网络用 2 分钟，验证率 25%。第二次两项分别为 100% 和 50%。改变第二次的 Wi-Fi 时长，安卓端与离线网页得到相同结果。

| 第二次的 Wi-Fi / 移动网络时长 | 基准 | 第二次 | 按基准时长估算 |
| --- | ---: | ---: | ---: |
| 2 / 8 分钟 | 75% | 60% | 90% |
| 5 / 5 分钟 | 75% | 75% | 90% |
| 8 / 2 分钟 | 75% | 90% | 90% |

只有两次已知时段均由 Wi-Fi 和移动网络组成，且两类网络都有数据时才显示估算。存在无默认网络的已知时段时，安卓定向检查和网页导入均保留该状态，跳过估算。网页另用一份虚构 CSV 区分了 2 秒首次等待、5 秒状态未知与 13.5 秒采样空档。

[同一段 5 分钟模拟回放](https://linw-dev.github.io/pixel-helper/replay.html?lang=zh#five-minutes)在离线 Chrome 中切换三种采样方式。每 5 秒一次时有 61 次读数，整体验证率 88.3%。移除连续 7 次读数后有一次 40 秒空档，已知时长 4 分 20 秒，验证率 100%。改为每 60 秒一次，6 次读数之间无空档，验证率仍为 100%。35 秒未见默认网络的时段落在两次读数之间。

[主服务对比](https://linw-dev.github.io/pixel-helper/replay.html?lang=zh#channels)使用[已有的四条模拟观测](../tests/SignalComparisonTest.java)，经完整版 Kotlin 代码生成 CSV 后在离线 Chrome 中打开。LTE 整体 RSRP 均值变化为 −0.5 dB，选择两次共有的 1300 频点后为 +4.0 dB。该频点的 RSRQ 和 SINR 各有一侧缺测，均不显示差值。LTE 6300 只出现在基准，NR 640000 只出现在本次。导入时未看到网络请求，关闭后原网络回放仍在。未采集真实小区数据。

[查看安卓示例截图](screens/recorder-mix-zh-4.4.png) · [查看采集版权限](../recorder/AndroidManifest.xml)

## Recorder 4.4.0

**In-place upgrade on an Android 16 AOSP emulator.** The release-signed 4.4.0 build opened all 61 readings from a five-minute session saved by 4.3.0. A second five-minute recording also finished automatically with 61 readings. Its first and last readings arrived at 0.004 and 300.004 seconds, the longest interval was 5.042 seconds and no gaps were reported. The first four milliseconds appear as a wait for the first reading. After an English button label changed, the final APK installed over the candidate and reopened the baseline.

The baseline had four minutes on Wi-Fi and one on mobile. The second session reversed those times. Both networks were validated throughout known time in both recordings. The observed and adjusted rates were all 100%. These emulator results do not establish physical-device sleep reliability, carrier behavior or conditions between readings.

**Eight hours with the screen off on an Android 13 emulator.** We started a local 4.3.0 development build with a 60-second interval, returned to the home screen and turned the screen off. Notifications were disabled. At four and six hours the screen was still asleep and the service was running. The service had stopped before we woke the emulator. The app reported reaching its time limit.

After a same-key upgrade, the local 4.4.0 build [reopened all 481 planned readings](screens/recorder-history-8h-en-4.4.png). The first and last arrived at 0.005 and 28,800.070 seconds. The longest interval was 60.207 seconds. None exceeded the 150-second gap threshold. The version in the screenshot identifies the reader. We did not measure battery use or test deep sleep on a physical phone.

**[Separate simulation](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#mix).** In the [Android demo](screens/recorder-mix-en-4.4.png) and offline viewer, the baseline was 75%. With two, five and eight minutes on Wi-Fi, the second rate was 60%, 75% and 90% respectively. Applying its rates to the baseline split always yielded 90%. A recording with time offline kept that category and showed no two-network estimate. The viewer also distinguished a two-second initial wait, five seconds of unknown state and a 13.5-second sampling gap in a synthetic CSV.

In the [five-minute simulation](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#five-minutes), Chrome offline showed 88.3% with 61 readings. After skipping seven readings, it showed 100% over 4 minutes and 20 seconds, excluding a 40-second gap. Sampling every minute gave six readings and 100% over five minutes with zero gaps. All 35 seconds without a visible network fell between readings.

**[Serving cell signals](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#channels).** The full app’s Kotlin exporter produced one CSV from the four synthetic measurements in [SignalComparisonTest](../tests/SignalComparisonTest.java). In offline Chrome, the change in mean LTE RSRP was −0.5 dB across channels and +4.0 dB on channel 1300. RSRQ and SINR each lacked a matching value on 1300. Neither showed a delta. LTE 6300 and NR 640000 each appeared in only one run. We observed no network requests during import. Closing the comparison restored the open network replay. No live radio data was used.

---

# Pixel 助手 4.3.0 · 网络采集版验证

[English results](#recorder-430) · [回放这 5 分钟](https://linw-dev.github.io/pixel-helper/replay.html#five-minutes) · [安装与使用](https://linw-dev.github.io/pixel-helper/recorder.html?lang=zh)

2026 年 12 月 25 日 UTC，版本号 40300。采集从应用界面启动，未授予通知权限。采集版[权限清单](../recorder/AndroidManifest.xml)没有联网、定位或电话权限。

## Pixel 9 Pro · Android 17 真机短测

将正式签名的独立采集版与完整版 4.0 并排安装。默认每 5 秒记录一次，服务在 5 分钟到时自行停止。采样详情显示 **61 / 61 次读数**，末次在第 300.010 秒，相邻读数最长间隔 5.005 秒，无超过 12.5 秒的采样空档。卸载采集版后，原有的 4.0 仍在。

这次只核对采样节奏与安装隔离。没有手动切换网络、读取 SIM 或导出原始记录。两次采样之间仍可能发生短暂中断。下方网络切换与回放数据全部来自模拟器。

## Android 16 · 5 分钟内的 5 次网络切换

模拟器使用本地签名的开发版，包名带 `.local` 后缀。在 AOSP ARM64 模拟器里选用默认的 5 秒间隔和 5 分钟上限。只在模拟器内开关 Wi-Fi 和移动数据。应用看到的默认网络依次为 Wi-Fi、移动网络、无默认网络、Wi-Fi、移动网络、Wi-Fi。前台服务到时自行停止。

| 观察项 | 结果 |
| --- | --- |
| 实际 / 计划读数 | 61 / 61，含起始和截止读数 |
| 首次 / 末次相对时间 | 0.003 秒 / 300.007 秒 |
| 相邻读数最长间隔 | 5.089 秒，超过 12.5 秒的空档为 0 次 |
| 未见默认网络 | 第 75.060 秒至第 110.013 秒，合计 34.953 秒 |
| 默认网络可见 / 系统已验证 | 两项均为 88.3%，显示 4 分 25 秒 / 5 分钟 |

用系统文件选择器导出逐次 CSV。离线回放页从文件名识别 5 秒间隔，显示 61 次读数、两项 88.3%，最长中断 35 秒，与应用一致。Chrome 导入期间没有发出网络请求。

**读数缺失和未见网络如何区分？** [交互示例](https://linw-dev.github.io/pixel-helper/replay.html#five-minutes)按上表的切换顺序和 5 秒刻度生成模拟读数。保留全部读数时，连续 7 次未见默认网络，约 35 秒。模拟漏掉这 7 次后，相邻读数从第 70 秒跳到第 110 秒，40 秒空档被排除。剩下的 4 分 20 秒均通过验证，100% 只覆盖这些已知时段。

| 开始采集 | 回放切换 | 采样详情 |
| :---: | :---: | :---: |
| ![每 5 秒采集一次，最长 5 分钟](screens/recorder-start-zh-4.3.png) | ![回放定位到从移动网络切到无默认网络的一刻](screens/recorder-result-zh-4.3.png) | ![实际和计划均为 61 次，0 次采样空档](screens/recorder-timing-zh-4.3.png) |

用相同的开发签名覆盖安装语言显示修复后，可从历史记录重新打开这次采集。另一次短测中，采集期间由英文切为简体中文，提前停止后切回英文，实时状态和停止提示跟随当前语言，界面明确标出记录提前结束。安装同版本完整版后，两版历史独立。卸载采集版后，完整版仍在运行。

## Recorder 4.3.0

**Pixel 9 Pro, Android 17.** The signed release APK ran alongside the full app 4.0 and stopped automatically at five minutes. It recorded **61 of 61 readings**, with the last at 300.010 seconds, a longest interval of 5.005 seconds and no gaps over 12.5 seconds. Removing Recorder left the full app installed. This single run checked timing and installation only. We did not switch networks, read SIM data or export the recording. Interruptions between readings can go undetected.

**Android 16 emulator.** On December 25, 2026 (UTC), an Android 16 AOSP emulator ran the local Recorder build with notifications off. Wi-Fi and mobile data were switched on the emulator only. The foreground service stopped at the five-minute limit. All 61 planned readings were saved. The last arrived at 300.007 seconds and the longest interval was 5.089 seconds. No interval exceeded the 12.5-second gap threshold.

From 75.060 to 110.013 seconds the app saw no default network. The app and offline viewer both showed **35 seconds without a visible network** and **88.3% validated**. The viewer read the exported CSV without network requests. [Try omitting seven readings](https://linw-dev.github.io/pixel-helper/replay.html#five-minutes) in a simulation of the same transitions. The 40-second gap leaves 4 minutes and 20 seconds of known time. All of that time was validated.

The recording survived a same-key update of the local build. A separate session checked switching languages during recording, stopping early and viewing the warning. The full app retained separate history and stayed installed after Recorder was removed. These results cannot establish carrier behavior, call quality, power consumption or physical-device sleep reliability.

[Start recording](screens/recorder-start-en-4.3.png) · [Inspect the interruption](screens/recorder-result-en-4.3.png) · [Check sample timing](screens/recorder-timing-en-4.3.png)

---

# Pixel 助手 4.2.0 发布前验证

2026 年 12 月 24 日，版本号 40200。在一台独立的 AOSP Android 16 ARM64 模拟器上操作应用，采集与导出均从界面发起。模拟器的网络状态只用于检查记录与回放。

## 对比两次采集

用同一把临时密钥签名，从 4.1.0 覆盖升级到 4.2.0。旧的 5 分钟记录可直接打开。两次都设置每 5 秒采集一次，中途切换模拟器的 Wi-Fi 和移动数据，服务均在到达时限时自行停止。后一次采集到 3 分钟时打开进度，当时有 37 次读数。服务结束后按提示刷新，显示 61 次。

| 指标 | 4.1.0 保存的基准 | 4.2.0 的第二次记录 | 本次减去基准 |
| --- | ---: | ---: | ---: |
| 读数 | 61 次 | 61 次 | 0 次 |
| 默认网络可见 | 91.7% | 96.7% | +5.0 个百分点 |
| 系统已验证 | 88.3% | 96.7% | +8.3 个百分点 |
| Wi-Fi 时段已验证 | 100%（210 秒） | 100%（180 秒） | 0 个百分点 |
| 移动网络时段已验证 | 84.6%（55 / 65 秒） | 100%（110 / 110 秒） | +15.4 个百分点 |
| 未见默认网络 | 25 秒 | 10 秒 | −15 秒 |

两段记录的网络切换时长不同，**不能用来判断升级是否改善网络**。两段 Wi-Fi 时段都通过验证。第一次有约 10 秒能看到移动网络，但系统尚未通过验证。表中时长四舍五入到秒，比率和差值用原始毫秒计算。

通过 Android 系统文件选择器导出两份 CSV，离线网页从文件名识别 5 秒间隔。Android 中文及英文界面的整体与分网络对比都和网页一致。 网页打开、切换和对比本机 CSV 期间未观察到 HTTP 请求。

## 八小时后台采集

使用 [4.2 采集版本](https://github.com/linw-dev/pixel-helper/commit/6681f60)的前台服务，选择 8 小时、每 5 秒一次，确认后返回系统桌面。开始时间为 2026 年 12 月 24 日 02:40:50 UTC。截图中的设备时钟按纽约时间显示，跨越当地午夜。未给应用授予定位或通知权限。

| 指标 | 读数或时长 |
| --- | ---: |
| 保存读数 | 5,761 次，含起始及截止读数 |
| 首次 / 末次相对时间 | 0.003 秒 / 28,800.008 秒 |
| 相邻间隔最短 / 中位数 / 最长 | 4.986 / 5.000 / 5.014 秒 |
| 计划采样时刻绝对偏差第 95 百分位 / 最大值 | 14 / 18 毫秒 |
| 超过 12.5 秒的采样空档 | 0 次 |

逐次读取保存的毫秒数，取中间 5,759 次读数计算相对 5 秒采样点的偏差。系统服务列表显示采集已自动结束。后续改动涉及界面、搜索和翻译资源，未改采集服务。用新版界面重新打开了整条记录。

模拟器从 Wi-Fi 切到移动网络。第 95.011 秒未见默认网络，第 100.006 秒再次看到移动网络，期间约 4.995 秒。应用与离线网页均把这一段显示为 5 秒，整体验证率标为 **>99.9%**，两端均可定位并放大到附近 5 分钟。网页读取的是通过系统文件选择器保存的完整 CSV，共 5,761 条数据。未看到采样空档，不代表两次采样之间网络一直可用。

[查看 8 小时数据概览](screens/record-8h-zh-4.2.png) · [定位短中断](screens/zoom-8h-zh-4.2.png) · [对比两条 5 分钟记录](screens/routes-zh-4.2.png)

## 交互示例与边界

- [缺测的一分钟](https://linw-dev.github.io/pixel-helper/replay.html#compare)中，9 分钟已知时间都通过验证。把缺测的一分钟分别设为未验证和已验证，全程占比为 90% 和 100%。两端相对 95% 基准的差值分别为 −5 和 +5 个百分点。
- [改变 Wi-Fi 时长](https://linw-dev.github.io/pixel-helper/replay.html#mix)中，基准为 75%。第二段 Wi-Fi 与移动网络分别固定在 100% 和 50%。把 Wi-Fi 时间设为 2、5、8 分钟，整体结果依次为 60%、75%、90%。这两个交互示例仅使用模拟数据。
- 网页另用 5,761 次模拟读数定位 8 小时内唯一的 5 秒中断。合并连续同色段后，两条轨道共绘制 6 段。未知状态和采样空档会分开前后的中断。

从包含最终应用代码的 Git 归档在含空格的目录离线构建，使用全新临时密钥签名并验证。检查了中文优先、英文备用时的资源匹配和切回英文的显示。 仅运行与改动相关的 `WatchLog` JVM 定向检查。本轮未测试实体 Pixel、真实 SIM、运营商 IMS 注册、实际通话、基带写入、耗电或真机深度休眠。应用不持有唤醒锁，真实设备仍可能出现采集空档。

## English summary

A same-key upgrade on an isolated Android 16 emulator retained the 4.1 recording. The two five-minute sessions each had 61 readings. Default network visibility differed by 5.0 percentage points and validation by 8.3 points. The Wi-Fi portions were both 100% validated. We varied the time offline, so these results check the calculations and cannot establish a network improvement. The separate eight-hour foreground recording ran in the background and stopped automatically at 28,800.008 seconds. It saved 5,761 readings at five-second intervals. The longest interval was 5.014 seconds. The app and the offline viewer both located the same 4.995-second period without a visible default network. [Compare the two shorter sessions by network](screens/routes-en-4.2.png).

The web viewer made no HTTP requests while importing and comparing the local files. No physical phone, carrier registration, calls, power consumption or real-device sleep behavior was tested.

---

# Pixel 助手 4.1.0 发布前验证

2026 年 12 月 23 日，版本号 40100。使用独立的 AOSP Android 16 ARM64 模拟器。以下三类记录分别来自应用前台服务、独立读取进程和模拟数据。

## 免 Root 网络采集

从应用内启动，未授予定位和通知权限。两次 15 秒间隔的采集均在启动后返回系统桌面，到点服务自行停止。应用未申请唤醒锁。

| 设置 | 读数 | 末次相对时间 | 观察结果 |
| --- | ---: | ---: | --- |
| 5 分钟，每 5 秒 | 61 | 300.006 秒 | 只切换模拟器的 Wi-Fi。第 45.045 秒见移动网络，第 80.078 秒切回 Wi-Fi，两次读数均通过系统验证。 |
| 修复前，2 小时，每 15 秒 | 481 | 7,200.007 秒 | 倒数第二次读数比计划晚 6.649 秒。进度快照提示刷新，刷新后显示全部 481 次。 |
| 修复后，30 分钟，每 15 秒 | 121 | 1,800.017 秒 | 间隔中位数为 15,000 毫秒，最短 14,981 毫秒，最长 15,017 毫秒。 |

三次均未见超过目标间隔 2.5 倍的空档。修复后根据采集起点计算下一个时间点，跳过错过的采样，仍保存实际读数时间。比较上表后两次的前 30 分钟，取第 1 至 119 个计划采样点，排除启动与截止点。相对计划时间的绝对偏差第 95 百分位从 **1,576 毫秒降至 22 毫秒**，最大偏差从 1,647 毫秒降至 23 毫秒。这里只做了一组模拟器对照，设备休眠仍可能留下空档。

## IMS 与主服务小区的独立读取

模拟器以系统身份运行开发阶段测试构建中的 `WatchBridge.stream()`。主机每 15 秒发送一次只读请求。首末读数相隔 **6 小时 7.196 秒**，共 1,441 次，进程正常退出。请求往返耗时中位数 19 毫秒，第 95 百分位 23 毫秒，最大 360 毫秒。相邻读数最长间隔 15.347 秒，没有超过 37.5 秒的空档。

用 4.1.0 的 `WatchLog` 回读全部记录。模拟器 1,441 次均上报 NR 频段 n41 和下行频点 9000，二者不匹配。回放保留这些读数并提示核对，未计入 n41 驻留时长。模拟器中 IMS 始终未注册。本项覆盖独立读取进程、统计与导出，未覆盖手机上的 Root 授权流程或六小时的应用前台服务。

## 升级、导出与回放

- **构建与升级**　从 Git 归档在含空格的目录离线构建，使用全新的本地测试密钥完成签名验证。用相同的临时签名从 4.0 覆盖升级到 4.1，保留了自定义首页入口和模拟历史。
- **跨端回放**　从升级前保存的两小时记录导出三列 CSV。离线网页从文件名识别 15 秒间隔，加载 481 次读数，统计与应用一致，导入时没有网络请求。单独检查了旧文件的间隔选择、两份同类记录的对比及离线 HTML 不含已打开的记录。
- **模拟记录**　[登录验证示例](https://linw-dev.github.io/pixel-helper/replay.html#network)和[通话示例](https://linw-dev.github.io/pixel-helper/replay.html)分别定位到 60 秒和 15 秒的观测等待。另用 5,760 次模拟读数检查密集事件回放、长报告分页和整份导出。没有实际运行八小时的前台服务。

按改动分阶段运行了 `WatchLog`、`ConnectionPoint`、`WfcDiagnosis`、`CallLogParser` 的 JVM 定向检查，未运行全量测试。4.1 本轮没有操作实体手机、真实 SIM、运营商网络或基带，无法据此判断真机注册、通话质量、耗电或休眠表现。

---

# Pixel 助手 4.0.0 发布前验证

2026 年 12 月 22 日。发布包版本号为 40000。验证集中在从 3.0 升级、新增工具和隐私边界。使用独立的 AOSP Android 16 ARM64 模拟器，另在 Pixel 9 Pro 上只读核对设备能力。文档截图中的节点、名单、双卡、场景和覆盖数据为演示样例。

## 改动与实测范围

| 范围 | 结果 |
| --- | --- |
| 构建与覆盖升级 | 离线构建和签名验证通过。从已安装的 3.0 覆盖到 4.0，模拟器保留首次安装时间和已关闭的启动自动连接选项。 |
| 代理与名单 | 按 NetProxy v8.9.3 的接口格式搭建模拟器回环服务。核对模式、组成员、备用名单的编辑与切回、对侧名单保留、读回和过期请求拒绝。未使用私人节点配置或密钥。 |
| Wi-Fi IPv6 | 在模拟器中让实际 wlan0 的 disable_ipv6 从 0 变为 1 再回到 0。检查过重载、服务停止和鉴权失败。单次只读检查不改网卡。 |
| 网络体检 | 系统 WebView 133 执行本机 ICE 收集，得到 1 个隐藏候选。检查了分应用差异提示、离页清除地址、报告省略 IP。公网项目只查看一次性同意界面。 |
| 场景与通知 | 检查了草稿取消、保存不应用、重叠规则优先级、只选本次规则、等待匹配和从首页停止。拒绝直接 Root 时，场景暂停，长期采集结束，系统收到相应通知。 |
| 长期采集 | 模拟器系统进程连续读取两次，检查 IMS 字段、匿名 NR 主服务与重复测量处理。用合成的 30 分钟、121 个采样点验证回放、事件跳转和相对网格选择。 |
| 应用与备份 | 经系统设置实际授权并撤销使用情况访问。通过 Android 文件选择器完成加密导出、解密预览和同名跳过。 |
| Tailscale | 仅在模拟器内用无联网权限的临时接收器核对出口显示名、允许局域网和停止使用出口的参数。未向真实客户端发送切换请求。 |

开发过程中分阶段通过了与改动相关的 JVM 定向检查，涉及 `ProxySnapshot`、`WifiIpv6Policy`、`PrivacyFindings`、`SceneRule`、`WatchLog`、`WfcDiagnosis`、`AppPolicy`、`PrivateArchive`。未运行全量测试。临时辅助程序、服务和测试密钥均不在发行包中。

## 包体与启动

| 指标 | 3.0.0 | 4.0.0 |
| --- | ---: | ---: |
| 已签名 APK | 1,294,575 B | 1,208,637 B |
| 未压缩 DEX | 3,551,432 B | 1,147,696 B |
| 冷启动 TotalTime | 257 / 368 / 426 ms | 233 / 387 / 401 ms |
| 冷启动中位数 | 368 ms | 387 ms |

4.0 使用 SDK 自带 R8 裁剪未使用的依赖代码，保留 Android、Root、Binder 和 Shizuku 入口。APK 缩小约 6.6%。同一模拟器关闭启动自动连接后，用 `am start -S -W` 各测 3 次。4.0 中位数高 19 ms，样本有限，无法推断真机启动快慢或长期耗电。

## 实体设备和验证边界

发布前在 Android 17 的 Pixel 9 Pro 上只读核对了机型、系统、基带、NetProxy 版本、电池能力、系统设置入口和 Tailscale 的广播接收入口。该机当前基带不在已验证写入范围，继续限制相关操作。充电阈值只读。

没有在用户网络上测试 Google、DNS、公网出口、STUN 或 Chrome 的 WebRTC，也没有在实体设备上切换实际节点、启动场景或采集、修改 APN、基带及通话配置。未实测整机重启、真实运营商注册、长时间耗电和实际 Shizuku 服务端。模拟器与本机 WebView 的结果不能证明真实浏览器的出口或泄露状况。
