# Pixel Helper · Pixel 助手

[中文说明](README.zh-CN.md) · [Screenshots](#screenshots) · [Device support](#device-support) · [Build](#build) · [Validation notes](docs/validation.md)

**Why is a call still going over cellular when Wi-Fi Calling is on?** Pixel Helper shows the switch, the IMS registration path and the current Wi-Fi voice capability side by side for each SIM. Record a session to see when those signals changed as the phone moved between networks.

**4.0.0 · Android 13+ · Chinese interface**. This independent project is distributed as source. [Build a local APK](#build) to try it.

## Screenshots

| Dual SIM | Session replay | Signal coverage | Local checks |
| :---: | :---: | :---: | :---: |
| ![IMS and Wi-Fi Calling status for each SIM](docs/screens/demo-home-4.png) | ![Timeline of IMS and network changes](docs/screens/demo-replay-b.png) | ![Mean signal strength by grid cell](docs/screens/demo-map-4.png) | ![Local WebRTC candidate check](docs/screens/health-local-done-4.png) |

The screenshots use sample data. Open [docs/index.html](docs/index.html) locally for the full illustrated guide in Chinese.

## What you can check

- **Wi-Fi Calling (VoWiFi).** Compare both SIMs and check whether IMS registered over cellular or Wi-Fi. The [diagnostic report](src/cn/lin/wificalling/WfcDiagnosis.kt) separates current observations from earlier gateway and call errors.
- **Signal history.** Compare two samples at the same spot, inspect LTE and 5G channel changes, or record up to eight hours. The [timeline](src/cn/lin/wificalling/WatchLog.kt) excludes long sampling gaps from availability figures. The optional grid shows where readings were taken.
- **Network privacy.** Inspect local WebRTC candidates, then choose whether to run external DNS, HTTPS and STUN probes. Compare the results before and after switching networks.
- **Configuration and recovery.** Preview Wi-Fi Calling settings, review APN changes, control Wi-Fi IPv6 and set up NetProxy rules. Review saved values before restoring them.

## Device support

Start with **设置 → 设备与权限** (Settings → Device and permissions). You can explore local network details, WebRTC checks and the LTE/NR frequency calculator without privileged access.

| Task | Requirements |
| --- | --- |
| Read per-SIM status and cell data | Root or Shizuku 13+. Shell access has system restrictions. |
| Record long sessions, manage Wi-Fi IPv6 or run NetProxy rules | Direct root. The coverage grid and named Wi-Fi rules also require precise location. |
| Edit carrier settings | Direct root or root-backed Shizuku. Your carrier must support and provision the service. |
| Change Android scan ranges | Pixel 9 Pro (`caiman`) only, subject to system support. |
| Write modem bands or channels **(experimental)** | Root privileges, Pixel 9 Pro and baseband `g5400c-260604-260807-B-16035863`. LTE edits also require SKU `GR83Y`. |

> [!WARNING]
> The 4.0 checks used an emulator and read-only inspection on a Pixel 9 Pro. Modem, APN and calling changes can interrupt service on both SIMs. Check backups under **修改与恢复** before making changes. Before uninstalling or clearing app data, stop active tasks, restore any settings you want to undo and return Wi-Fi IPv6 to **跟随系统**. Uninstalling removes local recovery records.

## Build

Install Bash, ripgrep, zip, a JDK (tested with Temurin 25), Android SDK Platform 36 and Build Tools 36.1.0. Set `ANDROID_SDK_ROOT` or `ANDROID_HOME` if your SDK is outside `~/Library/Android/sdk`.

The scripts invoke Kotlin 2.2.0 directly. If you already have the Gradle 9.0.0 binary distribution in your Gradle Wrapper cache, the scripts can find its compiler. Otherwise, unpack the [Gradle 9.0.0 binary distribution](https://services.gradle.org/distributions/gradle-9.0.0-bin.zip) and set `KOTLIN_COMPILER_LIB` to the extracted `gradle-9.0.0/lib` directory. You do not need to run Gradle.

```sh
git clone https://github.com/linw-dev/pixel-helper.git
cd pixel-helper
./build.sh
```

The script signs and verifies `build/pixel-helper-4.0.0.apk`. It generates a local debug key under `.signing/` by default. Keep it private and reuse it for updates. An APK signed with a different key cannot directly update an existing installation.

### Focused tests

After building, set `JSON_JAR` to the downloaded [Android-compatible org.json JAR](https://repo.maven.apache.org/maven2/com/vaadin/external/google/android-json/0.0.20131108.vaadin1/android-json-0.0.20131108.vaadin1.jar) if it is outside the Maven cache path in [test.sh](test.sh).

```sh
./test.sh WfcDiagnosis WatchLog PrivacyFindings
```

## Privacy and feedback

External probes require confirmation each time. The selected services may see your public IP. Session exports omit coordinates, SIM identifiers and actual cell IDs. Timestamps and radio channels can still reveal where you were.

[Report a problem](https://github.com/linw-dev/pixel-helper/issues/new?template=bug.yml) or [share a device compatibility observation](https://github.com/linw-dev/pixel-helper/issues/new?template=compatibility.yml). Read-only observations are useful. Please do not change modem settings to fill out a report.

Under **设置 → 设备与权限 → 问题反馈**, preview and copy the app version, phone model, Android version and access method. Opening GitHub sends none of those fields. Paste only what you want to share. Keep raw logs, phone numbers, SIM identifiers, IP addresses, locations, credentials and backups out of public issues.

## License

Pixel Helper is licensed under the [GNU General Public License v3.0](LICENSE) (`GPL-3.0-only`). [Bundled libraries](libs/README.md) and icons retain their own licenses. See the [third-party notices](libs/THIRD-PARTY-NOTICES.txt).
