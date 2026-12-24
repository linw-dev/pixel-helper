# Pixel Helper · Pixel 助手

[中文说明](README.zh-CN.md) · [Try the replay](https://linw-dev.github.io/pixel-helper/replay.html) · [Screenshots](#screenshots) · [Device support](#device-support) · [Build](#build) · [Releases](https://github.com/linw-dev/pixel-helper/releases)

**Wi-Fi is back. Is Wi-Fi Calling ready?** Pixel Helper shows each SIM’s Wi-Fi Calling switch, IMS registration path and current Wi-Fi voice capability. Replay a recording to see how these changed as the phone moved between networks.

**4.1.0 · Android 13+ · Chinese app · English and Chinese web viewer**. This independent project is distributed as source. [Build a local APK](#build) or explore the example in your browser.

## Start without root

[Try the network replay](https://linw-dev.github.io/pixel-helper/replay.html#network). At **08:00:45** the phone joins Wi-Fi, and Android reports that sign-in is required. A minute later, Android validates the connection. The top track shows the app’s default network and the bottom track shows validation. All examples use simulated data.

[Does 100% beat 95%?](https://linw-dev.github.io/pixel-helper/replay.html#compare) In the second recording, Android validated all nine known minutes. Try changing the missing minute. The full rate could be as low as 90%, five percentage points below the baseline. The controls affect only this example.

Expand **Wi-Fi to Android validation** below the graph to jump to both ends of the longest observed wait. The recorder counts switches from mobile or no visible default network to Wi-Fi. If readings go missing, Wi-Fi stops being the default or recording ends before validation, the switch stays unconfirmed.

On Android, search for **长期采集** and choose **开始网络采集**. Start with five minutes. No SIM, root or location access is required. The recorder reads Android’s network state without sending probes or saving Wi-Fi names or IP addresses. Android can hide a default network from a restricted app. Validation cannot guarantee access to any particular site.

## A 15-second Wi-Fi Calling delay

[Open the interactive example](https://linw-dev.github.io/pixel-helper/replay.html) at **08:05:00**. Wi-Fi is the default network, yet IMS is still registered over LTE. Choose **Next** to see Wi-Fi voice become available 15 seconds later. In this simulated walk, availability is **63.9%** across the session and **95.8%** while Wi-Fi is the default network. A one-minute sampling gap is excluded from both rates.

- **On Android**, search for **采集示例**. The example runs without root, a SIM or location access and leaves no history. Tap **切入 Wi-Fi 后的语音能力** to jump between the first Wi-Fi reading and the first sign of voice availability. These are observations at the sampling interval. The actual transition may have happened earlier.
- **In a browser**, open [the viewer](docs/replay.html) locally or use the hosted version. Choose **Open local CSV** and select a per-sample export from **长期采集**. The viewer reads the interval from the 4.1 filename. For older or renamed files, choose the original interval when prompted. Use **Change interval** to correct it. The file stays in the tab.
- **Compare two sessions** by opening the first CSV, then choosing **Compare another CSV**. Use two network-only recordings or two IMS recordings. The graph follows the second session. The cards show both sessions’ known times and the difference in percentage points. The first file is reduced to totals in memory. Different observation conditions can affect the result.
- **Offline**, choose **Download offline viewer** on the [hosted page](https://linw-dev.github.io/pixel-helper/replay.html). Open the saved HTML in a browser. It contains all three examples and no imported records.

## Screenshots

| Network changes · no root | By default network | Wi-Fi Calling replay | Signal coverage |
| :---: | :---: | :---: | :---: |
| ![A 35-second switch from Wi-Fi to mobile on an emulator](docs/screens/network-replay-4.1.png) | ![Wi-Fi versus mobile registration paths](docs/screens/sample-networks-4.1.png) | ![Wi-Fi returns while IMS is still on LTE](docs/screens/sample-replay-4.1.png) | ![Mean signal strength by grid cell](docs/screens/sample-coverage-4.1.png) |

The first screenshot shows a five-minute emulator recording. The others use sample data. Read the [illustrated guide](https://linw-dev.github.io/pixel-helper/) in Chinese, or open [docs/index.html](docs/index.html) offline. See [validation notes](docs/validation.md) for test scope and limitations.

## What you can check

- **Wi-Fi Calling (VoWiFi).** Compare both SIMs and check whether IMS registered over cellular or Wi-Fi. The [diagnostic report](src/cn/lin/wificalling/WfcDiagnosis.kt) separates current observations from earlier gateway and call errors.
- **Signal history.** Compare two samples at the same spot or record up to eight hours. The [timeline](src/cn/lin/wificalling/WatchLog.kt) separates unknown time from outages. Jump to the longest loss of IMS registration, filter events or zoom in on five minutes around the cursor. Channels outside the reported band’s known downlink range stay visible and are excluded from time spent on that band.
- **Network privacy.** Inspect local WebRTC candidates, then choose whether to run external DNS, HTTPS and STUN probes. Compare the results before and after switching networks.
- **Configuration and recovery.** Preview Wi-Fi Calling settings, review APN changes, control Wi-Fi IPv6 and set up NetProxy rules. Review saved values before restoring them.

## Device support

Start with **设置 → 设备与权限** (Settings → Device and permissions). You can explore local network details, WebRTC checks and the LTE/NR frequency calculator without privileged access.

| Task | Requirements |
| --- | --- |
| Record default network changes and Android validation | Android 13+. No root, Shizuku, SIM or location access required. |
| Read per-SIM status and cell data | Root or Shizuku 13+. Shell access has system restrictions. |
| Record IMS and radio sessions, manage Wi-Fi IPv6 or run NetProxy rules | Direct root. The coverage grid and named Wi-Fi rules also require precise location. |
| Edit carrier settings | Direct root or root-backed Shizuku. Your carrier must support and provision the service. |
| Change Android scan ranges | Pixel 9 Pro (`caiman`) only, subject to system support. |
| Write modem bands or channels **(experimental)** | Root privileges, Pixel 9 Pro and baseband `g5400c-260604-260807-B-16035863`. LTE edits also require SKU `GR83Y`. |

> [!WARNING]
> Version 4.1 was checked on an Android 16 emulator. Physical Pixel 9 Pro checks in 4.0 were read-only. Modem, APN and calling changes can interrupt service on both SIMs. Check backups under **修改与恢复** before making changes. Before uninstalling or clearing app data, stop active tasks, restore any settings you want to undo and return Wi-Fi IPv6 to **跟随系统**. Uninstalling removes local recovery records.

## Build

Install Bash, zip, a JDK (tested with Temurin 25), Android SDK Platform 36 and Build Tools 36.1.0. Set `ANDROID_SDK_ROOT` or `ANDROID_HOME` if your SDK is outside `~/Library/Android/sdk`.

The scripts invoke Kotlin 2.2.0 directly. If you already have the Gradle 9.0.0 binary distribution in your Gradle Wrapper cache, the scripts can find its compiler. Otherwise, unpack the [Gradle 9.0.0 binary distribution](https://services.gradle.org/distributions/gradle-9.0.0-bin.zip) and set `KOTLIN_COMPILER_LIB` to the extracted `gradle-9.0.0/lib` directory. You do not need to run Gradle.

```sh
git clone https://github.com/linw-dev/pixel-helper.git
cd pixel-helper
./build.sh
```

The build runs offline once the tools are installed. The script signs and verifies `build/pixel-helper-4.1.0.apk`. At signing time it creates `.signing/local-debug.p12` if needed. Keep this key private and reuse it for updates. An APK signed with a different key cannot directly update an existing installation.

### Focused tests

After building, set `JSON_JAR` to the downloaded [Android-compatible org.json JAR](https://repo.maven.apache.org/maven2/com/vaadin/external/google/android-json/0.0.20131108.vaadin1/android-json-0.0.20131108.vaadin1.jar) if it is outside the Maven cache path in [test.sh](test.sh).

```sh
./test.sh WfcDiagnosis WatchLog PrivacyFindings
```

## Privacy and feedback

[Contributing](CONTRIBUTING.md) maps the replay, diagnostics and privacy code to focused checks you can run without a phone.

Both recorders run only after confirmation, for up to eight hours. They keep the latest eight sessions together. The app takes no wake lock, so sleep can leave gaps. Refresh the recording after it stops to include all saved readings. Network-only CSV files contain elapsed time, network type and Android validation state.

External probes require confirmation each time. The selected services may see your public IP. Session exports omit coordinates, SIM identifiers and actual cell IDs. Timestamps and radio channels can still reveal where you were. For public feedback, **导出采集结果 → 预览统计摘要** gives you aggregate statistics without clock times, SIM slots, channels or individual readings.

[Report a problem](https://github.com/linw-dev/pixel-helper/issues/new?template=bug.yml) or [share a device compatibility observation](https://github.com/linw-dev/pixel-helper/issues/new?template=compatibility.yml). Read-only observations are useful. Please do not change modem settings to fill out a report. For security concerns, [report privately](SECURITY.md).

Under **设置 → 设备与权限 → 问题反馈**, preview and copy the app version, phone model, Android version and access method. Opening GitHub sends none of those fields. Paste only what you want to share. Keep raw logs, phone numbers, SIM identifiers, IP addresses, locations, credentials and backups out of public issues.

## License

Pixel Helper is licensed under the [GNU General Public License v3.0](LICENSE) (`GPL-3.0-only`). [Bundled libraries](libs/README.md) and icons retain their own licenses. See the [third-party notices](libs/THIRD-PARTY-NOTICES.txt).
