# Pixel Helper · Pixel 助手

[中文说明](README.zh-CN.md) · [Installation guide](https://linw-dev.github.io/pixel-helper/recorder.html?lang=en) · [Try a replay](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#review) · [Screenshots](#screenshots) · [Device support](#device-support) · [Build](#build)

When a video stalls or a call cuts out, tap **Mark now**. Replay the Wi-Fi, mobile and VPN readings around that moment and see what Android reported in between.

**[Download Pixel Helper Recorder 4.8.0 for Android 13+](https://github.com/linw-dev/pixel-helper/releases/download/v4.8.0/pixel-helper-recorder-4.8.0.apk)** · [Release notes and offline viewer](https://github.com/linw-dev/pixel-helper/releases/tag/v4.8.0)

<details>
<summary>On a computer? Scan to open the installation guide on your phone.</summary>

<a href="https://linw-dev.github.io/pixel-helper/recorder.html"><img src="docs/recorder-qr.png" width="164" alt="Open the Pixel Helper Recorder installation guide"></a>

</details>

[![Replay a five-minute simulation with Wi-Fi, mobile and 35 seconds without a visible default network](docs/network-preview.png)](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#five-minutes)

| Edition | What you can do |
| --- | --- |
| [Recorder APK](https://linw-dev.github.io/pixel-helper/recorder.html?lang=en) · English and Chinese | Record, compare and export network changes. No internet, location or phone permission. No root or SIM required. |
| [Full app 4.8.1](#build) · build from source | Use the same recorder, check each SIM’s Wi-Fi Calling switch and IMS registration, or set up [Google VPN fallback](#google-vpn-fallback). Most advanced screens are in Chinese. [Access requirements vary](#device-support). |

**Updating Recorder from GitHub?** Finish your recording, then install the new APK over the existing version to keep history. You can pin an older recording as a baseline. [See the upgrade test](docs/validation.md#recorder-480). For future releases, choose **Watch → Custom → Releases** on GitHub or follow the [Atom feed](https://github.com/linw-dev/pixel-helper/releases.atom).

Recorder installs alongside the full app. Each keeps its own history. Keep the full app installed if it holds recovery records. Pixel Helper is an independent open-source project.

## Start without root

1. Open **Pixel Helper Recorder** and choose **Record network**. Keep **5 s** and **5 min**. **Mark now** works with these defaults. To also save network changes reported by Android, turn on **Log changes between readings** (off by default each time). Tap **Start recording**. You can leave the app.
2. Tap **Mark now** when you notice a problem. If you allow notifications, you can mark a time without leaving the app you are using.
3. Tap the completion notification or **View results → My marks**. Choose **Replay up to 1 min on each side** to check the timeline around your tap. [Watch the 24-second walkthrough](https://linw-dev.github.io/pixel-helper/media/history-en.mp4).
4. Choose **[Repeat this plan](https://linw-dev.github.io/pixel-helper/recorder.html?lang=en#repeat)** to reuse the interval and time limit. Adjust either before starting. The optional change log starts off each time. Open the second recording and choose **Compare sessions** to use the first as a baseline.

**Which session should I open?** Once two network recordings finish, open **[History → Network overview](https://linw-dev.github.io/pixel-helper/recorder.html?lang=en#overview)**. Check your marks, intervals to review and sampling gaps. **Sampling details** shows the last reading and longest interval.

**Want to use the same baseline next week?** Open a finished session and tap **[Keep as baseline](https://linw-dev.github.io/pixel-helper/recorder.html?lang=en#baseline)**. It appears first in History and in compatible comparisons. It takes one of eight slots. Once full, Recorder names the oldest unpinned session before you start and removes it after saving the first reading. You can unpin the baseline or choose a different one at any time.

Marks work even when the change log is off. Each stores only the elapsed time on this device. Marking takes no new reading and adds nothing to exports or feedback. To try it without recording, open **Try a replay → Network demo → Example marks**.

The recorder reads Android’s network state without sending probes or saving Wi-Fi names or IP addresses. Android can hide a default network from a restricted app. Validation cannot guarantee access to any particular site.

### What happened between two checks?

[Try the one-minute example](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#between). Android reported a validated connection at **08:01** and **08:02**. In between, two simulated updates show no visible default network at **08:01:15** and validated Wi-Fi at **08:01:50**. Open **Try a replay → Network demo → What happened between two checks?** on Android for this interval and two more.

Turn on **Log changes between readings** when starting a network recording. In the results, open **Network change log** to see each update alongside the surrounding scheduled readings. Android can delay or omit updates. The timestamps show when the app heard about a change and cannot establish the exact duration of an outage.

This option starts off for each session and saves up to 1,000 updates. Scheduled counts, gaps, rates and CSV exports stay unchanged. The full TXT report includes updates.

[See why six simulated updates flag two intervals for review](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#review) even though every scheduled reading passed validation. On Android, open **Network change log → Intervals to review**. Each pair of validated readings with an unvalidated update in between counts once. Sampling gaps are excluded. In your recording, tap **Replay this interval** to jump to the first such update.

In the web example, choose **Key moments → Intervals to review**. Press **Next** twice to visit **08:01:15** and **08:03:45**. The second interval has two unvalidated updates. Only the first appears in Key moments.

**On a computer**, use **Export session → Export replay JSON with updates** when the recording contains updates. Choose **Open CSV or JSON** in the [offline viewer](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#between). Tap a purple tick to see an update next to its scheduled readings. JSON carries the interval and elapsed times, omitting the start time and your marks. Keep the file private. Compare two replay JSON files to see how many intervals each flags. A CSV omits the change log.

[Watch the 24-second simulated replay](https://linw-dev.github.io/pixel-helper/media/review-en.mp4) or [see a real emulator recording](https://linw-dev.github.io/pixel-helper/media/changes-en.mp4). In the emulator run, all six scheduled readings passed validation and Android sent three updates between readings two and three.

### Explore simulated recordings in a browser

[No network or no readings?](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#five-minutes) In this five-minute simulation, no default network is visible for 35 seconds. The timing follows [an emulator recording](docs/validation.md#recorder-430), rounded to five-second intervals. Select **Inspect just these 35 seconds**, then switch sampling modes to compare the same range. You can also [watch the 24-second video](https://linw-dev.github.io/pixel-helper/media/sampling-en.mp4).

| Setting | Readings | Android validated | What happened |
| --- | ---: | ---: | --- |
| [Every 5 s](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#five-minutes) | 61 | 88.3% | Seven consecutive readings showed no default network. |
| [Skip seven](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#skip-seven) | 54 | 100% | A 40-second gap left 4 minutes and 20 seconds of known time. |
| [Every 60 s](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#between) | 6 | 100% | All six readings arrived on time. The entire interruption fell between two of them. |

[Which interval should I pick?](https://linw-dev.github.io/pixel-helper/recorder.html?lang=en#sampling) Move the same 35-second change from 15 to 30 seconds into the simulation. Sampling every minute now estimates 60 seconds without validation, up from zero. Try a three-second change with five-second readings.

Expand **Sampling details** below the timeline to see where time went. The viewer separates the wait for the first reading, gaps between readings and time with an unknown state. Compare two CSVs to see both sets of timings side by side. CSVs omit the planned duration, so check the full target in the Android app.

[Where did the 75 unvalidated seconds go?](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#network) Expand **Time without Android validation** under the timeline. In this simulation, Android required sign-in for **60 seconds** starting at **08:00:45**. At **08:03:15** the app lost sight of the default network for **15 seconds**. Select either time to jump there. The upper track shows the network and the lower track shows validation.

[One minute or six 10-second stretches?](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#patterns) Both simulated recordings have 90% Android validation. Split the same minute into shorter stretches and select **Replay the longest current period** to inspect one on the timeline. In Recorder, **Compare sessions** shows the count, longest stretch and total time when either session has unvalidated periods. It lists intervals flagged by Android updates separately.

For your files, open a network CSV or replay JSON, then choose **Compare another recording**. Expand **No Android validation** for the count, longest stretch and total time in each recording. Gaps and unknown states separate periods. Short changes can fall between readings, so these counts cannot establish the number of outages.

[Does 100% beat 95%?](https://linw-dev.github.io/pixel-helper/replay.html#compare) In the second recording, Android validated all nine known minutes. Try changing the missing minute. The full rate could be as low as 90%, five percentage points below the baseline. The controls affect only this example.

Expand **Wi-Fi to Android validation** below the graph to jump to both ends of the longest observed wait. The recorder counts switches from mobile or no visible default network to Wi-Fi. If readings go missing, Wi-Fi stops being the default or recording ends before validation, the switch stays unconfirmed.

### Find a problem by time

In the Android timeline, tap a blue dot for a mark or a purple tick for an update. After an overnight recording, choose **Find the busiest five minutes** to jump to the window with the most marks.

**On Android**, open a recording and choose **Replay → Find time**. Enter `08:03:22` or `080322` for a single moment. Add an end time to measure a range, even across midnight. If it falls between readings, the [estimate identifies the earlier reading](docs/screens/recorder-range-en-4.7.png). Gaps stay unknown. Choose **Full session** to zoom out.

Open [Viewer 4.8.1](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#between) and select **Find 08:01:15 on the timeline**. A purple tick shows the Android update. Choose either adjacent scheduled reading to inspect it. Try **Download sample JSON**, reopen it with **Open CSV or JSON** and look up the 82nd second (`00:01:22`). Looking up a single time in a long session shows the surrounding five minutes.

[One 45-second interruption or three lasting 20 seconds?](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#bursts) In this 30-minute example, open **Find the busiest five minutes → No Android validation**. Three short interruptions between 08:07:55 and 08:12:55 add up to 60 seconds. Android validation covers 80.0% of those five minutes and 93.9% of known time across the full session. A 90-second gap appears separately. Longer recordings with Android updates also show the five minutes with the most updates.

For your own CSV or replay JSON, choose **Go to time** next to the timeline. Use the start time from History on your phone. Add an optional **End** to focus on a range. For a session starting at 23:59:50, choosing 23:59:55 through 00:00:02 selects just seven seconds across midnight. Read the selected totals below the timeline. The top of the page still shows the full session. Choose **Full session** to zoom out.

If the entire range falls between two regular readings, the viewer identifies the earlier reading used for the estimate. Only the overlap with a sampling gap counts as missing time. The filename contains the export time. If the device clock changed during recording, use elapsed time. Opening another file clears the clock setting.

For repeated problems, expand **Interruptions and sampling gaps**. The longest period of each type appears first. Choose a type to see every occurrence in order, then select a row to jump to the start of an interruption or the middle of a gap. Categories can overlap. Choose **Download offline viewer** to save the updated HTML.

## A 15-second Wi-Fi Calling delay

[Open the interactive example](https://linw-dev.github.io/pixel-helper/replay.html) at **08:05:00**. Wi-Fi is the default network, yet IMS is still registered over LTE. Choose **Next** to see Wi-Fi voice become available 15 seconds later. In this simulated walk, availability is **63.9%** across the session and **95.8%** while Wi-Fi is the default network. A one-minute sampling gap is excluded from both rates.

- **On Android**, open **Try a replay → Voice demo** in Recorder. Simulated examples leave no history. Tap **Wi-Fi to voice availability** to inspect the first Wi-Fi reading and the first sign of voice availability. The actual transition may have happened earlier. Live IMS recording requires the full app and direct root.
- **In a browser**, open [the viewer](docs/replay.html) locally or use the hosted version. Choose **Open CSV or JSON** and select a file from **Export session → Export sample CSV**. The viewer reads the interval from filenames made by 4.1 or later. For older or renamed files, choose the original interval when prompted. Use **Change interval** to correct it. The file stays in the tab.
- **Compare several sessions to the same baseline.** Open the first CSV or replay JSON and choose **Compare another recording**. Use network recordings together or IMS recordings together. To compare a third file to the first, choose **Keep baseline, open next**. The tab keeps only the first file’s totals and shows the latest file on the timeline. **End comparison** drops the baseline and leaves the current file open.
- **Cross-SIM voice.** If an IMS CSV reports this field, the viewer shows the selected reading and availability over known time, even if the state never changed. A blank field stays unknown.
- **Offline**, open the [hosted viewer](https://linw-dev.github.io/pixel-helper/replay.html#network) online once. When the footer says **Ready offline**, you can reopen it without a connection. Choose **Install viewer** if your browser offers it, or **Download offline viewer** to keep a single HTML file. The interactive examples work offline. The viewer reads your files in memory in the current tab. The browser viewer cannot record your phone’s network.

### Why the overall rate can fall

[Try changing the time on Wi-Fi](https://linw-dev.github.io/pixel-helper/replay.html#mix). In this example, Wi-Fi validation rises from 87.5% to 100% and mobile validation rises from 25% to 50%. Yet the phone spends eight minutes on mobile instead of two, and the overall rate falls from **75% to 60%**.

Expand **Android validation by default network**. The blue bar estimates the second rate using the first recording’s times. Eight minutes at 100% on Wi-Fi plus two minutes at 50% on mobile gives **nine of ten minutes, or 90%**. The viewer also shows this estimate for two local network CSVs when all known time in each spans just these two networks. It leaves gaps unfilled and keeps the observed totals visible.

**On Android**, open **Try a replay → Network demo → Why did the overall rate fall?** to change the second recording’s Wi-Fi time. To check your own sessions, open the second one, choose **Compare sessions**, select the baseline and tap **By network**. The estimate uses the same conditions as the viewer.

### Compare signal on the same channel

[Try the LTE and 5G example](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#channels). Across all LTE observations, mean RSRP fell by 0.5 dB. Select **LTE · 1300**, the only channel in both runs. Its reading rose from −99 to −95 dBm, a change of **+4 dB**. These are simulated measurements. The same channel can serve different cells.

In the full app, open **主服务对比 → 预览 CSV** and save the file. Choose **Open CSV or JSON** in the viewer. Signal exports include the selected readings and any matching baseline in one file. Each reported value counts once. Missing values stay blank. The standalone Recorder does not collect cell measurements.

## Screenshots

| Pinned baseline | Review updates | Find the first change | Compare sessions |
| :---: | :---: | :---: | :---: |
| ![The pinned recording appears first in a history of three](docs/screens/recorder-overview-en-4.8.png) | ![Three updates between two validated readings](docs/screens/recorder-review-en-4.8.png) | ![One mark and three updates with the cursor on the first, showing no visible network](docs/screens/recorder-jump-en-4.8.png) | ![Unvalidated periods and intervals to review appear separately](docs/screens/recorder-compare-en-4.8.png) |

Recorder 4.8 opened recordings from 4.7 on an Android 16 emulator. Why did Android report no default network between two validated readings? [See the test results](docs/validation.md#recorder-480) · [Watch the 4.7 walkthrough](https://linw-dev.github.io/pixel-helper/media/history-en.mp4)

<details>
<summary>Earlier recordings, comparisons and Wi-Fi Calling examples</summary>

[Changes between readings](docs/screens/recorder-changes-en-4.5.png) · [Sampling details](docs/screens/recorder-timing-en-4.5.png) · [Replay](docs/screens/recorder-result-en-4.3.png) · [Compare at the same split](docs/screens/recorder-mix-en-4.4.png)

| Record without root | Compare two recordings | Wi-Fi sign-in | Wi-Fi Calling |
| :---: | :---: | :---: | :---: |
| ![Five-minute network session with five-second sampling](docs/screens/record-en-4.2.png) | ![Android validation increased from 88.3% to 96.7% across two emulator sessions](docs/screens/compare-en-4.2.png) | ![Wi-Fi requires sign-in at 08:00:45 in the network example](docs/screens/signin-en-4.2.png) | ![Wi-Fi returns while IMS is still on LTE at 08:05:00](docs/screens/voice-en-4.2.png) |

The first two screens show five-minute emulator tests with different periods offline. The last two use the built-in examples. Read the [illustrated guide](https://linw-dev.github.io/pixel-helper/) in Chinese, or open [docs/index.html](docs/index.html) offline. In the [eight-hour emulator test](docs/validation.md#english-summary), the recorder saved 5,761 readings. The app and the viewer both found the same five-second interruption.

</details>

## Full app features

- **Wi-Fi Calling (VoWiFi).** With two active SIMs, open **SIM 与通话 → 双卡通话差异** on the home screen. This read-only view compares nine fields from the last refresh, including registration, voice availability and roaming preferences. Unknown values stay separate. IMS paths are compared only when both SIMs are registered and both paths are known. The [diagnostic report](src/cn/lin/wificalling/WfcDiagnosis.kt) separates current observations from earlier gateway and call errors.
- **Signal history.** Compare two samples at the same spot or record up to eight hours. The [timeline](src/cn/lin/wificalling/WatchLog.kt) separates unknown time from outages. Jump to the longest loss of IMS registration, filter events or zoom in on five minutes around the cursor. Channels outside the reported band’s known downlink range stay visible and are excluded from time spent on that band.
- **Network privacy.** Inspect local WebRTC candidates, then choose whether to run external DNS, HTTPS and STUN probes. Compare the results before and after switching networks.
- **Configuration and recovery.** Preview Wi-Fi Calling settings, review APN changes, control Wi-Fi IPv6 manually and apply saved NetProxy modes and policy groups. Review saved values before restoring them.

**Upgrading to 4.8.1?** Saved network scenes now run manually. Wi-Fi IPv6 keeps your manual setting. If it used to follow NetProxy, it returns to system control. NetProxy 8 and 9 both support manual configuration.

### Google VPN fallback

This option starts off. It requires direct root, VPN by Google on a Pixel and NetProxy 9 with the eBPF backend. Save a working proxy mode such as Rule, then open **设置 → 网络与隐私 → Google VPN 兜底** in the full app.

- On a validated network the helper waits 15 seconds without a VPN, or 60 seconds of Google VPN retrying without a tunnel, before starting NetProxy. **Pausing Google VPN counts as a disconnect. Traffic may go directly during the delay.**
- Once Google VPN has been connected and validated for 10 seconds, the helper checks that the running NetProxy instance is the one it started before stopping it. It waits during calls, when another VPN is active or when the network state is unclear.
- Pause fallback from the notification or settings to keep the current connection. Manually starting, stopping or replacing NetProxy also pauses fallback. Stopping NetProxy also stops its built-in Tailscale connection.

Standby was checked on a Pixel with Google VPN connected. The [switching tests](tests/VpnFallbackPolicyTest.java) use simulated network transitions. A live VPN outage and recovery have yet to be tested.

## Device support

Recorder uses its own package, `io.github.linw_dev.pixelhelper.recorder`. The full app retains `cn.lin.wificalling.kotlin`. To update either one, keep the same signature. In the full app, start with **设置 → 设备与权限** (Settings → Device and permissions). You can explore local network details, WebRTC checks and the LTE/NR frequency calculator without privileged access.

| Task | Requirements |
| --- | --- |
| Record default network changes and Android validation | Android 13+. No root, Shizuku, SIM or location access required. |
| Read per-SIM status and cell data | Root or Shizuku 13+. Shell access has system restrictions. |
| Record IMS and radio sessions, manage Wi-Fi IPv6 or apply NetProxy settings | Direct root. The coverage grid also requires precise location. |
| Edit carrier settings | Direct root or root-backed Shizuku. Your carrier must support and provision the service. |
| Change Android scan ranges | Pixel 9 Pro (`caiman`) only, subject to system support. |
| Write modem bands or channels **(experimental)** | Root privileges, Pixel 9 Pro and baseband `g5400c-260604-260807-B-16035863`. LTE edits also require SKU `GR83Y`. |

> [!WARNING]
> Read the [test results and limitations](docs/validation.md) before using the full app. Modem, APN and calling changes can interrupt service on both SIMs. Check backups under **修改与恢复** before making changes. Before uninstalling or clearing app data, stop active tasks, restore any settings you want to undo and return Wi-Fi IPv6 to **跟随系统**. Uninstalling removes local recovery records.

## Build

Install Bash, zip, a JDK (tested with Temurin 25), Android SDK Platform 36 and Build Tools 36.1.0. Set `ANDROID_SDK_ROOT` or `ANDROID_HOME` if your SDK is outside `~/Library/Android/sdk`.

The scripts invoke Kotlin 2.2.0 directly. If you already have the Gradle 9.0.0 binary distribution in your Gradle Wrapper cache, the scripts can find its compiler. Otherwise, unpack the [Gradle 9.0.0 binary distribution](https://services.gradle.org/distributions/gradle-9.0.0-bin.zip) and set `KOTLIN_COMPILER_LIB` to the extracted `gradle-9.0.0/lib` directory. You do not need to run Gradle.

```sh
git clone https://github.com/linw-dev/pixel-helper.git
cd pixel-helper
./build.sh recorder
```

The build runs offline once the tools are installed. Pick the edition you need.

| Command | Output | Signing key |
| --- | --- | --- |
| `./build.sh recorder` | `build/recorder/pixel-helper-recorder-4.8.1.apk` | `.signing/recorder-local.p12` |
| `./build.sh` | `build/pixel-helper-4.8.1.apk` | `.signing/local-debug.p12` by default |

Both commands create a local key if needed and verify the signed APK. Local Recorder builds use the package suffix `.local` and have their own history. They can coexist with the release recorder and the full app. Keep your keys private and reuse them for updates. Finish any calls and stop recordings before updating. A different signature cannot update an existing installation. See [how the two builds are separated](CONTRIBUTING.md#android-editions).

### Focused tests

Run `./compile.sh` or build the full app first. The shared tests use both network and IMS samples. Set `JSON_JAR` to the downloaded [Android-compatible org.json JAR](https://repo.maven.apache.org/maven2/com/vaadin/external/google/android-json/0.0.20131108.vaadin1/android-json-0.0.20131108.vaadin1.jar) if it is outside the Maven cache path in [test.sh](test.sh).

```sh
./test.sh WfcDiagnosis WatchLog PrivacyFindings
```

## Privacy and feedback

[Contributing](CONTRIBUTING.md) maps the replay, diagnostics and privacy code to focused checks you can run without a phone.

Recording starts after confirmation and can run for up to eight hours. Each installation keeps up to eight sessions, including one optional pinned baseline. The app takes no wake lock, so sleep can leave gaps. Refresh an open snapshot after recording stops. Network-only CSV files contain elapsed time, network type and Android validation state.

Open **Sampling details** to review the model, OS, settings, number of readings, last reading, longest interval and gaps. The preview leaves out network types, connection results, SIM details and clock times. A five-minute network session at five-second intervals targets **61 readings**, including both endpoints. One skipped reading can leave a ten-second interval. Only intervals longer than 12.5 seconds count as gaps at this setting. Rates cover the time up to the last reading, even if the session stopped early.

In the full app, external probes require confirmation each time. The selected services may see your public IP. Session exports omit coordinates, SIM identifiers and actual cell IDs. Timestamps and radio channels can still reveal where you were. **Export session → Preview statistics** gives you aggregate connection results without clock times, SIM slots, channels or individual readings.

[Suggest a feature](https://github.com/linw-dev/pixel-helper/issues/new?template=feature.yml), [report a problem](https://github.com/linw-dev/pixel-helper/issues/new?template=bug.yml) or [share a device compatibility observation](https://github.com/linw-dev/pixel-helper/issues/new?template=compatibility.yml). Read-only observations are useful. Please do not change modem settings to fill out a report. For security concerns, [report privately](SECURITY.md).

In the [web viewer](https://linw-dev.github.io/pixel-helper/replay.html?lang=en#review), choose **Preview feedback** at the bottom. Review the interval and counts for each file before copying. The summary omits filenames, clock times, network results and radio channels. Opening the GitHub form leaves it blank. Choose **Download offline viewer** to refresh an older saved copy.

Open **About and feedback** in Recorder, or **设置 → 设备与权限 → 问题反馈** in the full app. Opening GitHub sends none of the preview fields. Paste only what you want to share. Keep raw logs, phone numbers, SIM identifiers, IP addresses, locations, credentials and backups out of public issues.

## License

Pixel Helper is licensed under the [GNU General Public License v3.0](LICENSE) (`GPL-3.0-only`). [Bundled libraries](libs/README.md) and icons retain their own licenses. See the [third-party notices](libs/THIRD-PARTY-NOTICES.txt).
