# DopaDroid([DopaDroid.jar](https://github.com/dopaxio/DopaDroid/releases))
[English](README.md) · 中文

[![Release](https://img.shields.io/badge/release-v1.0.13-blue)](https://github.com/dopaxio/DopaDroid/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![X](https://img.shields.io/badge/X-%40tensorstaff-black)](https://x.com/tensorstaff)

DopaDroid 可将 APK 转换为**标准的 AGP（Android Gradle Plugin）/ Gradle 工程**，可用 Android Studio 按常规方式打开和使用，便于二次开发。生成的工程支持 Java 与 Smali 混编，并提供 native hook API；若原包为 Unity IL2CPP 游戏，还会生成对应的 C++ 脚手架。

这不是一个 AI 项目，而是可被 Agent 调用的底层工具链。


## 简介

- 在一个Apk上优雅地写代码
- 直接将Apk文件转换为可以进行二次开发的Android项目的工具,支持so hook,对于il2cpp的游戏apk直接生成il2cpp c++脚手架
- 将痛苦的逆向环境，转化为舒服的开发环境，告别汇编，告别二进制，还有啥好说的~~

为什么需要 `dd`（接 SDK、写业务代码、调试、agent 效率）：见 [为什么需要 dd](docs/WHY-DD.md)（中文在同文档「中文」一节）。

## 特性

- 生成可用 Android Studio 打开的标准 Gradle 工程
- 生成java脚手架以实现smali和java代码混编
- 写 Java / Kotlin 代码替换原有类
- 修改 Smali 增量回编译
- 提供 native hook API（`hookNative`）
- 针对 Unity IL2CPP 游戏生成 C++ 脚手架
- 支持将指定包中的类折叠到 asset（`sensitiveOptions`）

## 环境要求

| 用途 | 要求 |
| --- | --- |
| 运行 DopaDroid | JDK 17+ |
| IL2CPP 脚手架 | 需安装 [.NET](https://dotnet.microsoft.com/download)（macOS 和 Linux 请自行安装） |

## 安装
从 [Releases](https://github.com/dopaxio/DopaDroid/releases) 下载 `DopaDroid.jar`。

查看版本：

```bash
java -jar DopaDroid.jar --version
```

查看使用方式：

```bash
java -jar DopaDroid.jar
```

## 用法

将 APK 转换为标准 AGP / Gradle 工程：

```bash
java -jar DopaDroid.jar dd <apk路径>
java -jar DopaDroid.jar dd <apk路径> -o <输出目录>
```

示例：

```bash
java -jar DopaDroid.jar dd ./test.apk
java -jar DopaDroid.jar dd ./test.apk -o ./out
```
未指定 `-o` 时，工程会生成在 APK 的同级目录，目录名由 APK 文件名转换而来。

若原包为 Unity IL2CPP 游戏，生成脚手架还需本机已安装 [.NET](https://dotnet.microsoft.com/download)（macOS 和 Linux 请自行安装）。

然后用 Android Studio 打开生成后的工程根目录。首次同步可能较久。请保留工程中已配置的 `dev.dopadroid.application` 插件，不要自行改成 Android Gradle Plugin。

主命令是 `dd`。JAR 中仍保留 apktool 兼容命令（`d`、`b`、`if` 等），可运行 `java -jar DopaDroid.jar --advanced` 查看全部选项。

## 二次开发

### 开发新的代码

你可以在生成的项目上按正常的android开发方式对项目进行开发且正常支持新三方库的引用

### 调用原有类

项目完成第一运行后会生成Java scaffolding的jar包依赖
在 `app/src/main/java` 中编写 Java 代码，借助 Java scaffolding 调用原有类。

### 替换原有类

在 `app/src/main/java` 中编写与原类包名、类名相同的 Java / Kotlin 源文件。

### 修改 Smali

可在工程中直接修改 Smali。构建时会做增量回编译；修改后 Java scaffolding 会同步。

### Native hook

在 JNI 中使用 `hookNative` API hook `.so` 中的函数。

### IL2CPP 游戏

若原包为 Unity IL2CPP 游戏，可结合生成的 `Il2cpp-Scaffolding` 使用 `hookNative`对il2cpp中的函数进行hook替换。

### 折叠指定包

在 `app/build.gradle.kts` 中启用 `sensitiveOptions`，将指定包中的类折叠到 asset。`collapseToAssetFile` 的文件名必须与 C++ 中 `loadDex` 的最后一个参数一致，默认是 `dex`。不要折叠 `Application` 及其直接依赖的类。

```kotlin
import dev.dopadroid.build.gradle.dsl.sensitiveOptions

android {
    // ...
    sensitiveOptions {
        collapseToAssetFile("dex")
        collapsePackage("com.example.sdk")
    }
}
```

## 限制

- 部分经过资源混淆的 APK，`res` 或 `AndroidManifest.xml` 可能无法直接编译，需要根据编译错误自行修正
- 加固或尚无法直接解码的 APK，需要先处于可解码状态
- 含完整性校验的应用，工程运行后可能还需要按实际情况处理
- 部分大型或特殊资源结构的 APK，资源解码可能不完整
- 如遇内存不足，可在 Android Studio 的 Help → Change Memory Settings 中提高内存，或调大工程 `gradle.properties` 里的 `org.gradle.jvmargs`

## 支持我

给我一个Gtihub Star免费的，或者关注我的[X](https://x.com/tensorstaff)。


## 反馈

遇到问题请到 [Issues](https://github.com/dopaxio/DopaDroid/issues) 提交。

## 许可证

本项目采用 [MIT License](LICENSE)。

## 给 AI agent

面向 agent 的说明见 [AGENTS.md](AGENTS.md)。

`dd` skill 是发布产物，和 CLI 并排放在 [`bin/skills/dd/`](bin/skills/dd/)。请把它拷贝到你自己工程或用户目录的 skills 下（Cursor `.cursor/skills/dd/`、Codex `.agents/skills/dd/`、Claude `.claude/skills/dd/`）。Cursor 插件包在 [`bin/cursor-plugin/`](bin/cursor-plugin/)。详见 [docs/AGENT-SKILL-INSTALL.md](docs/AGENT-SKILL-INSTALL.md)。
