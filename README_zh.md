<p>
<a href="README.md">English README.md</a>&nbsp;&nbsp;&nbsp;
<a href="README_zh.md">中文 README_zh.md</a>
</p>

# TraceFix

TraceFix 是一个 Android 编译期字节码插桩插件，会在方法前后自动插入成对的 `android.os.Trace.beginSection/endSection`。这些 section 可以在 Perfetto 或其他平台 trace viewer 中看到；TraceFix 只负责增加 App 侧 trace section，不替代 Perfetto、`atrace`、`ProfilingManager` 等采集工具。

<!-- android-performance-ecosystem:start -->
## Android 性能分析生态

[Android Performance Ecosystem](https://github.com/Gracker/android-performance-ecosystem) 通过导航 Hub 与七个核心项目，把可选插桩、采集、分析、系统知识与可复现案例连接成一套完整路径。

| 阶段 | 项目 | 作用 | 地址 |
| --- | --- | --- | --- |
| 导航 | [Android Performance Ecosystem](https://github.com/Gracker/android-performance-ecosystem) | 维护统一项目地图、交接元数据、README 导航区块与漂移检查。 | [GitHub](https://github.com/Gracker/android-performance-ecosystem) |
| 插桩 | [TraceFix](https://github.com/Gracker/TraceFix) | 在编译期注入 App 侧 android.os.Trace section，让方法执行在运行时 Trace 中可见。 | [GitHub](https://github.com/Gracker/TraceFix) |
| 采集与测量 | [Perfetto Tools](https://github.com/Gracker/perfetto-tools) | 抓取可复现的 Perfetto Trace，并采集 FPS 或 Simpleperf 测量结果。 | [GitHub](https://github.com/Gracker/perfetto-tools) |
| 分析 | [SmartPerfetto](https://github.com/Gracker/SmartPerfetto) | 通过 AI 辅助 Web UI、CLI、报告、会话、对比和证据工作流分析 Trace。 | [GitHub](https://github.com/Gracker/SmartPerfetto) |
| Agent 分析 | [Perfetto Skills](https://github.com/Gracker/Perfetto-Skills) | 为 Agent 提供可移植的 Android、Linux、Chromium Perfetto 分析 Skill，并通过固定版本流程同步选定资产。 | [GitHub](https://github.com/Gracker/Perfetto-Skills) |
| 学习 | [Android Performance Blog](https://github.com/Gracker/Gracker.github.io) | 通过文章、系统原理和案例复盘讲解 Perfetto 与 Systrace 分析。 | [AndroidPerformance.com](https://www.androidperformance.com/) · [GitHub](https://github.com/Gracker/Gracker.github.io) |
| 系统知识 | [Android Internal Wiki](https://github.com/Gracker/android-internals-wiki) | 处于 alpha 阶段的 Android 系统知识库，覆盖 App、Framework、Native 与 Kernel 机制。 | [GitHub](https://github.com/Gracker/android-internals-wiki) |
| 复现 | [Trace for Blog (SystraceForBlog)](https://github.com/Gracker/SystraceForBlog) | 提供文章使用的 Perfetto、Systrace 及相关案例文件，支持动手复现。 | [GitHub](https://github.com/Gracker/SystraceForBlog) |
<!-- android-performance-ecosystem:end -->

## Android 17 基线

TraceFix `0.2.x` 面向 Android 17 / API 37 code base：

| 组件 | 版本 |
| --- | --- |
| Artifact | `io.github.gracker:TraceFix:0.2.1` |
| Android Gradle Plugin | `9.1.1` |
| Gradle | `9.3.1` |
| Compile SDK / Target SDK | `37` |
| Java | `17` |

`0.1.x` 是旧的 AGP 7.4/8.3 兼容线。Android 17 / AGP 9.1.x 项目使用 `0.2.x`；只有旧构建还需要之前兼容矩阵时，才继续使用 `0.1.x`。

## 先看怎么选

| 你的目标 | 选择 | 看这一节 |
| --- | --- | --- |
| 在业务 App 里接入 TraceFix | 远程插件 | 「远程插件用法」 |
| 在本仓库开发/调试插件 | 本地插件（`mavenLocal`） | 「本地插件用法」 |
| 验证 Android 17 行为 | trace regression 脚本 | 「兼容性验证」 |

## 远程插件用法

0.2.1 的 [GitHub Release](https://github.com/Gracker/TraceFix/releases/tag/v0.2.1) 提供 Maven 仓库 ZIP。解压后，把含有 `io/` 的目录加入 `buildscript.repositories`，例如 `maven { url = uri('/path/to/extracted/repo') }`，同时保留 Google 和 Maven Central 供依赖解析。Central 的公开版本可查 [仓库索引](https://repo.maven.apache.org/maven2/io/github/gracker/TraceFix/)。

Gradle 坐标：

```groovy
classpath("io.github.gracker:TraceFix:0.2.1")
```

module 或 root `build.gradle` 示例：

```groovy
buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath("io.github.gracker:TraceFix:0.2.1")
    }
}

apply plugin: 'com.android.application'
apply plugin: 'auto-add-systrace'
```

可选配置：

```groovy
traceFix {
    enabled = true

    // include 为空表示全部启用；exclude 优先级高于 include。
    includedVariants = []
    excludedVariants = []
    includedBuildTypes = []
    excludedBuildTypes = []
    includedClassPrefixes = []
    excludedClassPrefixes = [
        'com.example.generated.'
    ]

    traceConstructors = true
    traceClassInitializers = true
    traceSyntheticMethods = false
    traceBridgeMethods = false
}
```

TraceFix 会跳过 abstract/native 方法，因为它们没有可插桩的方法体。synthetic/bridge 方法默认跳过，避免把编译器生成的方法大量写进 trace；只有明确需要观察编译器生成代码时再打开。

插件按模块处理项目自身的类。需要追踪哪个 application、Android library 或 dynamic feature，就在哪个模块应用插件。`includedBuildTypes = ['debug']` 可以覆盖不同 flavor 的 debug 变体。构建类型和完整变体名的 include 同时生效，命中任一 exclude 就跳过。类前缀接受点号和斜线，匹配整个包时请保留末尾分隔符。带 synthetic 标记的 bridge 方法也由 `traceBridgeMethods` 单独控制。

构造器从委托构造器成功返回后开始记录。minSdk 低于 18 的变体会在运行时检查设备 API，minSdk 达到 18 的变体直接调用 Trace。

section 名称保留可读的类名/方法名，并追加稳定 hash 后缀，同时限制在 Android trace section 的 127 个 UTF-16 code unit 上限内。

## 本地插件用法

先发布到本地 Maven：

```bash
./gradlew :android-systrace-plugin:publishTraceFixLocalPublicationToMavenLocal
```

构建本地 demo：

```bash
./gradlew -PTRACEFIX_ENABLE_DEMOS=true \
  :android-systrace-sample-high-local-debug:assembleDebug \
  :android-systrace-sample-high-local-debug:assembleRelease
```

demo module 默认不会参与 settings，这样日常开发只构建插件本身，不会被 sample app 配置拖住。

## 兼容性验证

运行 Android 17 trace regression：

```bash
./scripts/verify-compatibility.sh
```

脚本会验证：

1. AGP 9.1.1 的本地 Java fixture，debug 和开启 R8 的 release。
2. 通过 file-backed Maven 仓库拉取插件的远端 Kotlin fixture，debug 和开启 R8 的 release。
3. 通过 `javap` 做方法级字节码断言，包括普通返回和异常路径。
4. 边界情况：重载方法、synchronized 方法、长方法名、interface default 方法、abstract class 中的 concrete 方法、跳过 abstract/native 方法、跳过 Kotlin synthetic `$default` 方法。

Release 检查使用 SDK 的 `dexdump` 读取最终 APK，确认 R8 之后的 DEX 里仍有 beginSection 和 endSection 调用。脚本也构建 Android library 和 dynamic feature，检查构建类型筛选与低 minSdk 分支。插件的 JVM 测试会加载并执行插桩后的类，用 Trace 替身记录调用顺序。

验证另一组消费端工具链时，给脚本传入环境变量 `AGP_VERSION` 和 `GRADLE_BIN`。设置 `COMPILE_SDK` 可以测试本机已安装的其他 SDK。插件本身仍用仓库 wrapper 构建，默认版本集中在 `gradle.properties`。

远端 demo 可以手动这样构建：

```bash
./gradlew -PTRACEFIX_ENABLE_REMOTE_DEMOS=true \
  -PTRACEFIX_REMOTE_REPO_URL=file://$PWD/build/tracefix-remote-repo \
  :android-systrace-sample-remote-debug:assembleDebug \
  :android-systrace-sample-remote-debug:assembleRelease
```

推送与 `TRACEFIX_VERSION` 一致的版本标签（例如 `v0.2.1`）会触发兼容性矩阵，并把已验证的 Maven 仓库 ZIP 发布到 GitHub Releases。Central 的手动发布工作流使用独立凭据。

## 发布到 Maven Central

维护者可以在 GitHub Actions 里打开 `Publish TraceFix` workflow，选择包含已验证发布提交的分支并手动运行。先配置这些 repository secrets：

| Secret | 必需 | 说明 |
| --- | --- | --- |
| `OSSRH_USERNAME` | 是 | Central Portal token username。也支持 `MAVEN_CENTRAL_USERNAME` 或 `SONATYPE_USERNAME`。 |
| `OSSRH_PASSWORD` | 是 | Central Portal token password。也支持 `MAVEN_CENTRAL_PASSWORD` 或 `SONATYPE_PASSWORD`。 |
| `SIGNING_KEY` | 是 | 用于 in-memory signing 的 ASCII-armored PGP 私钥。 |
| `SIGNING_PASSWORD` | 是 | 签名 key 密码。也支持 `SIGNING_PASSPHRASE`。 |
| `SIGNING_KEY_ID` | 可选 | 只有内存私钥需要显式 key id 时才配置。 |

可选 repository variables：

| Variable | 默认值 |
| --- | --- |
| `TRACEFIX_CENTRAL_NAMESPACE` | `io.github.gracker` |
| `TRACEFIX_CENTRAL_PUBLISHING_TYPE` | `automatic` |
| `TRACEFIX_CENTRAL_SKIP_FINALIZE` | 不设置 |

发布 workflow 会先运行 Android 17 build 和 trace regression，再发布 artifact。本地手动发布仍然可以使用 legacy keyring 或系统 GPG；GitHub workflow 刻意使用 in-memory signing，因为 GitHub-hosted runner 没有你的本地 GPG keyring。

也可以在本地手动发布：

1. 配置 Central Portal token：

```bash
export OSSRH_USERNAME=... # https://central.sonatype.com/usertoken 的 token username
export OSSRH_PASSWORD=... # https://central.sonatype.com/usertoken 的 token password
```

也可以放在根目录 `local.properties`：

```properties
ossrhUsername=...
ossrhPassword=...
```

2. 配置签名：

```bash
export SIGNING_KEY='-----BEGIN PGP PRIVATE KEY BLOCK-----...'
export SIGNING_PASSWORD=...
export SIGNING_KEY_ID=... # 可选
```

也支持 Gradle 传统签名配置和系统 GPG：

```properties
signing.keyId=...
signing.password=...
signing.secretKeyRingFile=/path/to/secring.gpg

# 或
useGpgCmd=true
```

3. 先做发版配置检查：

```bash
./gradlew :android-systrace-plugin:verifyReleasePublishConfig
```

4. 发布 release artifact：

```bash
./gradlew :android-systrace-plugin:publishReleaseToCentral
```

兼容别名命令：

```bash
./gradlew :android-systrace-plugin:publishReleaseToSonatype
```

发布后验证 Maven Central：

```bash
curl -I https://repo1.maven.org/maven2/io/github/gracker/TraceFix/0.2.1/TraceFix-0.2.1.pom
```
