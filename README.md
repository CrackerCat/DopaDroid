# DopaDroid([DopaDroid.jar](https://github.com/dopaxio/DopaDroid/releases))

English · [中文](CHINESE.md)

[![Release](https://img.shields.io/badge/release-v1.0.13-blue)](https://github.com/dopaxio/DopaDroid/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![X](https://img.shields.io/badge/X-%40tensorstaff-black)](https://x.com/tensorstaff)

Write code on an APK, elegantly.

DopaDroid converts an APK into a standard AGP (Android Gradle Plugin) / Gradle project for secondary development. You can open and use it in Android Studio the normal way. The generated project supports mixed Java and Smali, and provides a native hook API. For Unity IL2CPP games, it also generates matching C++ scaffolding.

This is not an AI project. It is a low-level toolchain that agents can call.


## Features

- Generates a standard Gradle project that opens in Android Studio
- Generate Java scaffolding so you can mix Java and Smali.
- Call or replace original classes with handwritten Java / Kotlin
- Incrementally recompiles Smali changes during the build
- Provides a native hook API (`hookNative`)
- Generates C++ scaffolding for Unity IL2CPP games
- Can collapse classes from selected packages into an asset (`sensitiveOptions`)

Why `dd` (SDKs, business code, debugging, agents): [Why dd](docs/WHY-DD.md).

## Requirements

| Purpose | Requirement |
| --- | --- |
| Run DopaDroid | JDK 17 |
| IL2CPP scaffolding | A local [.NET](https://dotnet.microsoft.com/download) install is required (macOS and Linux users need to install this themselves) |

## Install

Download `DopaDroid.jar` from [Releases](https://github.com/dopaxio/DopaDroid/releases).

Print the version:

```bash
java -jar DopaDroid.jar --version
```

Print usage:

```bash
java -jar DopaDroid.jar
```

## Usage

Convert an APK into a standard AGP / Gradle project:

```bash
java -jar DopaDroid.jar dd <apk-path>
java -jar DopaDroid.jar dd <apk-path> -o <output-dir>
```

Examples:

```bash
java -jar DopaDroid.jar dd ./test.apk
java -jar DopaDroid.jar dd ./test.apk -o ./out
```

If `-o` is omitted, the project is created next to the APK. The directory name is derived from the APK file name.

For Unity IL2CPP games, generating scaffolding also requires a local [.NET](https://dotnet.microsoft.com/download) install (macOS and Linux users need to install this themselves).

Then open the generated project root in Android Studio. The first sync may take a while. Keep the `dev.dopadroid.application` plugin already configured in the project; do not replace it with the Android Gradle Plugin.

The main command is `dd`. The JAR still includes leftover apktool-compatible commands (`d`, `b`, `if`, and others). Run `java -jar DopaDroid.jar --advanced` to list all options.

## Secondary development

### Add new code

You can develop on the generated project the same way you would on a normal Android project, including adding new third-party libraries.

### Call original classes

After the first successful build, a Java scaffolding JAR is generated as a dependency. Write Java code in `app/src/main/java` and use that scaffolding to call original classes.

### Replace original classes

In `app/src/main/java`, add Java / Kotlin sources with the same package name and class name as the original class.

### Modify Smali

You can edit Smali directly in the project. The build incrementally recompiles the changes, and the Java scaffolding is updated afterward.

### Native hook

Use the `hookNative` API from JNI to hook functions in `.so` libraries.

### IL2CPP games

If the original APK is a Unity IL2CPP game, use the generated `Il2cpp-Scaffolding` with `hookNative` to hook or replace IL2CPP functions.

### Collapse selected packages

Enable `sensitiveOptions` in `app/build.gradle.kts` to collapse classes from selected packages into an asset. The file name passed to `collapseToAssetFile` must match the last argument of `fakeDex` in C++; the default is `dex`. Do not collapse `Application` or classes it depends on directly.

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

## [Classes](https://youtube.com/playlist?list=PLIcHNNvL35Gc&si=5UiXva_dT66iuAfD)

[DopaDroid class 1: Turn an APK into an Android Studio project](https://www.youtube.com/watch?v=CLh28eBFHM4&list=PLIcHNNvL35Gc)



## Limitations

- Some resource-obfuscated APKs may not compile `res` or `AndroidManifest.xml` as-is; fix them from the compiler errors
- Packed or otherwise not-yet-decodable APKs need to be in a decodable state first
- Apps with integrity checks may still need extra handling after the project runs
- Resource decoding can be incomplete for some large or unusual resource layouts
- If you run out of memory, raise it in Android Studio under Help → Change Memory Settings, or increase `org.gradle.jvmargs` in the project's `gradle.properties`


## Support Me

Give me a star on GitHub free, or follow me on [X](https://x.com/tensorstaff).


## Feedback

Please file issues at [Issues](https://github.com/dopaxio/DopaDroid/issues).



## License

This project is licensed under the [MIT License](LICENSE).

## For AI agents

Agent-oriented instructions live in [AGENTS.md](AGENTS.md).

The `dd` skill is a published product, shipped next to the CLI in [`bin/skills/dd/`](bin/skills/dd/). Copy it into your own project's or user's skills directory (Cursor `.cursor/skills/dd/`, Codex `.agents/skills/dd/`, Claude `.claude/skills/dd/`). The Cursor plugin package is [`bin/cursor-plugin/`](bin/cursor-plugin/). Details: [docs/AGENT-SKILL-INSTALL.md](docs/AGENT-SKILL-INSTALL.md).


