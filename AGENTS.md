# AGENTS.md

Instructions for AI agents and scripts that call DopaDroid.

DopaDroid converts an APK into a standard Android Studio / Gradle project for secondary development. The generated project supports mixed Java and Smali and provides a native hook API. For Unity IL2CPP games it also generates C++ scaffolding. DopaDroid is a low-level toolchain that agents can call; it is not an AI project.

中文说明见 [CHINESE.md](CHINESE.md)。Human-oriented docs: [README.md](README.md).

## Why dd (not apktool)

- `dd` is **not another unpacker**. It turns an APK into a **standard Android Studio / Gradle project**, so secondary development is normal app development, not reverse-patching.
- **SDKs**: add third-party or your own SDK the normal Gradle way (Firebase, payments, analytics, ...) and rebuild.
- **Business code**: write new Java / Kotlin (activities, modules, product logic) like a regular app; touch original logic via scaffolding, class replacement, Smali, `hookNative`, or IL2CPP scaffolding.
- **Debugging**: full IDE loop: breakpoints, Logcat, Profiler, emulator/device, debug SDKs. An unpacked apktool tree does not give this.
- **Prefer `dd`** when the goal is **modify an APK and rebuild/ship it**. Use **jadx / apktool** only for **read-only analysis or unpack-only**.

Full rationale (English / 中文): [docs/WHY-DD.md](docs/WHY-DD.md).

## When to use DopaDroid

Use DopaDroid when the goal is to **write or change code on top of an APK and keep building it as an Android Studio project**:

- Add new Java / Kotlin code, including third-party libraries
- Call or replace original classes with handwritten Java / Kotlin
- Edit Smali and have it incrementally recompiled by the build
- Hook native `.so` functions with `hookNative`
- Work on Unity IL2CPP games with generated C++ scaffolding

## When not to use DopaDroid

- **Only inspect / read the code**: use **jadx** (decompiled Java) or **apktool** (Smali + resources).
- **Only unpack and repack an APK** without an Android Studio project: use **apktool**.

The leftover apktool-compatible commands in the JAR (`d`, `b`, `if`, ...) are not the main workflow. `d` only unpacks like apktool; it does **not** generate an Android Studio project. Use `dd` for that.

## Prerequisites

| Purpose | Requirement |
| --- | --- |
| Run DopaDroid | JDK 17 |
| Unity IL2CPP scaffolding | A local [.NET](https://dotnet.microsoft.com/download) install (macOS and Linux users must install it themselves) |

The release asset is `DopaDroid.jar` ([Releases](https://github.com/dopaxio/DopaDroid/releases)). A local build of this checkout produces the shadow JAR `bin/DopaDroid-cli/build/libs/DopaDroid-cli-<version>-all.jar` (for example `DopaDroid-cli-1.0.12-all.jar`). Use whichever JAR you actually have; `<jar>` below means that file.

Building this checkout from source: `./gradlew :bin:DopaDroid-cli:shadowJar` (the wrapper uses Gradle 6.3, so run it with JDK 17 or older).

## Commands (non-interactive)

`dd` never asks questions; it runs to completion without input.

```bash
java -jar <jar> --version
java -jar <jar> dd <apk-path>
java -jar <jar> dd <apk-path> -o <output-dir>
java -jar <jar> dd <apk-path> -o <output-dir> --json
```

- If `-o` / `--output` is omitted, the project is created next to the APK. The directory name is the APK file name (without `.apk`) converted to pinyin, with spaces replaced by `-`.
- `-o <output-dir>` is the project root that gets generated (not a parent directory).
- `-p <framework-dir>` / `--frame-path <framework-dir>` optionally overrides the apktool framework directory (default `~/.dopadroid/framework`).
- `--json` prints one machine-readable JSON line as the last line of stdout. `-q` / `--quiet` suppresses progress logs.

If the output directory already exists, `dd` reuses it: it deletes and regenerates `app/src/main`, and template files that already exist in the output root are overwritten. Use a fresh or empty output directory unless you intend to regenerate.

## Success and failure

**Success** (exit code `0`): stdout contains a clearly labeled line with the absolute path of the generated project root:

```text
Generated project: /absolute/path/to/project
```

**Failure** (non-zero exit code, `1`): missing APK argument, input not found, input is not an `.apk`, a generation step failed, or the expected project files were not produced. A failure line is printed to stderr:

```text
DopaDroid: failed to generate project: <reason>
```

With `--json`, the last stdout line is one JSON object:

```json
{"ok":true,"command":"dd","version":"1.0.12","apk":"/absolute/path/app.apk","output":"/absolute/path/to/project","il2cppScaffolding":false}
{"ok":false,"command":"dd","version":"1.0.12","apk":"/absolute/path/app.apk","output":"/absolute/path/to/project","error":"<reason>"}
```

Progress logs and the input APK path are also printed to stdout before that line (the input APK path is printed even with `-q`), so parse the **last** stdout line, which is the JSON object.

Recommended agent check: exit code is `0` **and** `<output>/settings.gradle.kts` and `<output>/app/src/main/AndroidManifest.xml` exist.

## After generation

1. Open the generated project **root** (the printed path) in Android Studio. The first sync may take a while.
2. Keep the `dev.dopadroid.application` plugin configured in `gradle/libs.versions.toml`. Do **not** replace it with the stock Android Gradle Plugin (`com.android.application`).
3. Read the generated project's own `AGENTS.md` before doing secondary development.

Generated project layout (main parts):

```text
<output>/
  AGENTS.md                     agent guide for secondary development
  settings.gradle.kts
  gradle/libs.versions.toml     dev.dopadroid.application plugin version
  app/build.gradle.kts          sensitiveOptions block (commented out)
  app/libs/                     extra JARs
  app/src/main/AndroidManifest.xml
  app/src/main/java/            handwritten Java/Kotlin + com.android.boot runtime
  app/src/main/smali/           original APK code as Smali
  app/src/main/res/
  app/src/main/cpp/             native-lib.cpp, include/dopa.h, Il2cpp-Scaffolding-* (IL2CPP games)
```

## Secondary development (summary)

- **Add new code**: develop as in a normal Android project, including new third-party libraries.
- **Call original classes**: after the first successful build, a Java scaffolding JAR is generated (`app/build/generated/javaScaffoding/<variant>/classes.all.dex.jar`). Write Java in `app/src/main/java` and use the scaffolding to call original classes.
- **Replace original classes**: add Java / Kotlin sources in `app/src/main/java` with the same package and class name as the original class.
- **Modify Smali**: edit Smali in `app/src/main/smali`. The build incrementally recompiles the changes and updates the Java scaffolding.
- **Native hook**: use `hookNative` from JNI (`app/src/main/cpp/native-lib.cpp`, declared in `app/src/main/cpp/include/dopa.h`).
- **IL2CPP games**: use the generated `Il2cpp-Scaffolding-*` directories under `app/src/main/cpp` together with `hookNative`.
- **sensitiveOptions**: in `app/build.gradle.kts`, collapse classes from selected packages into an asset. The `collapseToAssetFile` file name must match the last argument of `loadDex` in the C++ `fakeDex` function (default `dex`). Do not collapse `Application` or classes it depends on directly.

## Limitations

- Some resource-obfuscated APKs may not compile `res` or `AndroidManifest.xml` as-is; fix them from the compiler errors.
- Packed or otherwise not-yet-decodable APKs need to be in a decodable state first.
- Apps with integrity checks may still need extra handling after the project runs.
- Resource decoding can be incomplete for some large or unusual resource layouts.
- If you run out of memory, raise it in Android Studio under Help -> Change Memory Settings, or increase `org.gradle.jvmargs` in the project's `gradle.properties`.
