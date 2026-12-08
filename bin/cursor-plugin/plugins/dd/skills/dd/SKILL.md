---
name: dd
description: Use when converting an APK into a standard AGP/Gradle project (usable in Android Studio) for secondary development, or when the user mentions DopaDroid, APK二次开发, Smali/Java mixed rebuild, hookNative, or Unity IL2CPP scaffolding on an APK.
---

# dd

Turn an APK into a **standard AGP (Android Gradle Plugin) / Gradle project** for secondary development with [DopaDroid](https://github.com/dopaxio/DopaDroid). The project can be opened and used in Android Studio the normal way. This is a toolchain wrapper, not an AI product.

Load this skill and follow it end-to-end. Prefer the project's own `AGENTS.md` after generation for secondary-dev details.

## Why dd

- `dd` turns an APK into a **standard AGP / Gradle project**, so it works with Android Studio the normal way and secondary development is normal app development.
- **SDKs**: add third-party or your own SDK the normal Gradle way (Firebase, payments, analytics, ...) and rebuild.
- **Business code**: write new Java / Kotlin (activities, modules, product logic) like a regular app; touch original logic via scaffolding, class replacement, Smali, `hookNative`, or IL2CPP scaffolding (see the generated `AGENTS.md`).
- **Debugging**: full IDE loop: breakpoints, Logcat, Profiler, emulator/device, debug SDKs.
- **Prefer `dd`** when the goal is **modify an APK and rebuild/ship it**.
- Full rationale: `docs/WHY-DD.md` in the [DopaDroid repo](https://github.com/dopaxio/DopaDroid) (only present in a checkout of that repo; the bullets above are self-contained).

## When to use

- Goal is **write or change code on an APK** and keep building it as a **standard AGP / Gradle project** (usable in Android Studio)
- Need mixed Java/Kotlin + Smali, `hookNative`, or Unity IL2CPP C++ scaffolding

## When NOT to use

- Only **read / inspect** code, with no need to change it or rebuild it
- Only **unpack / repack** an APK, without needing a standard AGP / Gradle project
- Do **not** use leftover jar commands `d` / `b` / `if` for the main flow. The project command is **`dd`**.

## Prerequisites

- **JDK 17** to run the jar
- **[.NET](https://dotnet.microsoft.com/download)** if the APK is a Unity IL2CPP game (scaffolding)
- Network access to GitHub Releases (public download)

## 1. Get the tool jar

Prefer the **latest** public Release asset from https://github.com/dopaxio/DopaDroid/releases

- Asset name pattern: `DopaDroid-cli-<version>-all.jar`
- Example (update if a newer Release exists): https://github.com/dopaxio/DopaDroid/releases/download/1.0.12/DopaDroid-cli-1.0.12-all.jar

Do **not** assume the filename `DopaDroid.jar` unless that exact asset exists on the Release.

Download with curl or `gh release download` into a working directory the user allows. Reuse a jar already on disk if the user points to one.

```bash
# Prefer latest: list assets, then download the matching jar
gh release download -R dopaxio/DopaDroid -p 'DopaDroid-cli-*-all.jar' --clobber
java -jar DopaDroid-cli-*-all.jar --version
```

Or pin a version:

```bash
curl -fsSL -o DopaDroid-cli-1.0.12-all.jar \
  https://github.com/dopaxio/DopaDroid/releases/download/1.0.12/DopaDroid-cli-1.0.12-all.jar
java -jar DopaDroid-cli-1.0.12-all.jar --version
```

## 2. Run `dd` (non-interactive)

```bash
java -jar <jar> dd <apk-path> -o <output-dir> --json
```

- `-o` is the **project root** to generate (not a parent folder). Use a fresh or empty directory unless regenerating on purpose.
- If `-o` is omitted, the project is created next to the APK (name derived from the APK filename).
- Optional: `-p` / `--frame-path` to override the framework directory (default `~/.dopadroid/framework`).
- `--json` prints one JSON object as the **last** stdout line (parse the last line only).

## 3. Check success

- Process exit code must be `0`
- Look for: `Generated project: /absolute/path/to/project`
- With `--json`, last line should have `"ok":true` and an `output` path
- Confirm these exist under `output`:
  - `settings.gradle.kts`
  - `app/src/main/AndroidManifest.xml`
  - `AGENTS.md` (generated agent guide)

On failure (exit `1`): read stderr `DopaDroid: failed to generate project: …` and/or JSON `error`. Do not continue as if the project exists.

## 4. After generation

1. Treat the printed path as the project **root** (standard AGP / Gradle; open in Android Studio).
2. **Keep** the `dev.dopadroid.application` plugin (see `gradle/libs.versions.toml`). Do **not** replace it with stock `com.android.application`.
3. Open and follow the generated **`AGENTS.md`** before editing.
4. Secondary-dev reminders (details in that file):
   - Call originals via Java scaffolding after the first successful build
   - Replace a class with same package + same name under `app/src/main/java`
   - Edit Smali under `app/src/main/smali` (incremental rebuild)
   - Native: `hookNative` in `app/src/main/cpp`
   - IL2CPP: use `Il2cpp-Scaffolding-*` under `app/src/main/cpp` when present
   - `sensitiveOptions`: do not collapse `Application` or its direct dependencies

## Limitations to expect

- Resource-obfuscated or packed APKs may need fixes or unpacking first
- Integrity-checked apps may need extra work after the project runs
- Large projects may need more Gradle / IDE memory

## Repo docs

- https://github.com/dopaxio/DopaDroid
- Root `AGENTS.md` / `README.md` / `CHINESE.md` on that repo
