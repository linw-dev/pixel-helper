# 离线依赖

Shizuku 版本固定为 `13.1.5`，来自项目声明的官方 Maven Central 发布。每个 `shizuku-*.jar` 都是对应 AAR 中原样提取的 `classes.jar`，没有修改字节码。AAR 不包含需合并的资源；Provider 的权限、元数据和 ContentProvider 声明由应用 Manifest 显式提供。

| 本地文件 | Maven 坐标 | 许可证 |
| --- | --- | --- |
| `shizuku-api-13.1.5.jar` | `dev.rikka.shizuku:api:13.1.5` | MIT |
| `shizuku-provider-13.1.5.jar` | `dev.rikka.shizuku:provider:13.1.5` | MIT |
| `shizuku-aidl-13.1.5.jar` | `dev.rikka.shizuku:aidl:13.1.5` | MIT |
| `shizuku-shared-13.1.5.jar` | `dev.rikka.shizuku:shared:13.1.5` | MIT |
| `androidx-annotation-1.3.0.jar` | `androidx.annotation:annotation:1.3.0` | Apache 2.0 |
| `kotlin-stdlib-2.2.0.jar` | `org.jetbrains.kotlin:kotlin-stdlib:2.2.0` | Apache 2.0 |

Shizuku POM 中的完整依赖关系：`provider → api + annotation`；`api → aidl + shared + annotation`；`shared → aidl + annotation`；`aidl`、`annotation` 无声明的传递依赖。原始 POM 保存在 `poms/`。

Kotlin 标准库固定为 `2.2.0`，从本机 Gradle 9.0.0 分发目录复制，未修改字节码。JAR 的 Manifest 声明 `Implementation-Version: 2.2.0-release-294`。官方 Maven POM 已保存在 `poms/kotlin-stdlib-2.2.0.pom`，其中声明的 `org.jetbrains:annotations:13.0` 为注解依赖。`LICENSE-Kotlin.txt` 是 Kotlin `v2.2.0` 标签下的原始 Apache 2.0 许可证文本。

编译器使用本机 Kotlin 2.2.0，由 `tools/kotlinc.sh` 调用；编译器本身不打包进 APK。Kotlin 标准库参与应用编译和 R8 裁剪和转换。

来源：

- Shizuku AAR/POM：`https://repo.maven.apache.org/maven2/dev/rikka/shizuku/{artifact}/13.1.5/{artifact}-13.1.5.{aar,pom}`。
- AndroidX JAR/POM：`https://dl.google.com/dl/android/maven2/androidx/annotation/annotation/1.3.0/annotation-1.3.0.{jar,pom}`。
- Shizuku MIT 许可证：<https://github.com/RikkaApps/Shizuku-API/blob/master/LICENSE>。
- AndroidX 依赖 POM 声明的 Apache 2.0 许可证：<https://www.apache.org/licenses/LICENSE-2.0.txt>。
- Shizuku 接入文档：<https://github.com/RikkaApps/Shizuku-API/blob/master/README.md>。
- Kotlin 标准库 JAR/POM：`https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/2.2.0/kotlin-stdlib-2.2.0.{jar,pom}`。
- Kotlin 2.2.0 许可证：<https://github.com/JetBrains/kotlin/blob/v2.2.0/license/LICENSE.txt>。

构建脚本把本目录 JAR 加入编译 classpath 和 R8 输入，并将 `LICENSE-*.txt`、`THIRD-PARTY-NOTICES.txt` 打包到 APK 的 `assets/licenses/`。使用 Android SDK AIDL 编译器把应用 `src/` 中的 `.aidl` 生成到 `build/generated/`；Java 仅用于 Android 自动生成代码，应用实现使用 Kotlin。后续构建不需联网。
