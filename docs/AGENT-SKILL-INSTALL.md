# Install the dd agent skill

Why `dd` exists and when an agent should choose it: [WHY-DD.md](WHY-DD.md).

The `dd` skill is a **published product** of DopaDroid, next to the CLI. It teaches an agent how to convert an APK into a standard AGP/Gradle project (usable in Android Studio) for secondary development with the DopaDroid `dd` CLI. It is **not** for developing this DopaDroid source repository, and cloning or opening this repository does **not** install it into any agent.

## Where it lives in this repository

| What | Path |
| --- | --- |
| Canonical skill (one copy, the source of truth) | [`bin/skills/dd/SKILL.md`](../bin/skills/dd/SKILL.md) |
| Cursor plugin package | [`bin/cursor-plugin/`](../bin/cursor-plugin/) (`marketplace.json` + `plugins/dd/`) |

`bin/skills/` sits next to `bin/DopaDroid-cli/`. The skill file inside `bin/cursor-plugin/plugins/dd/skills/dd/` is a hardlink to the canonical copy, so the two stay identical.

## Copy it into your own agent

Copy `bin/skills/dd/` (the folder, including `SKILL.md`) into the skills directory of the project or user where you want to run `dd`, for example the project that holds the APK you want to convert:

| Platform | Copy to |
| --- | --- |
| **Cursor** | `<project>/.cursor/skills/dd/` |
| **Codex / Agent Skills** | `~/.agents/skills/dd/` (user) or `<project>/.agents/skills/dd/` |
| **Claude Code** | `<project>/.claude/skills/dd/` or your Claude skills directory |

Example (Cursor, from the root of this repository):

```bash
mkdir -p /path/to/your-project/.cursor/skills
cp -R bin/skills/dd /path/to/your-project/.cursor/skills/dd
```

## Cursor plugin

To install via Cursor's plugin flow instead of copying files, point it at [`bin/cursor-plugin/`](../bin/cursor-plugin/) as the plugin marketplace source (it contains `marketplace.json`, which lists `plugins/dd`).

After install, invoke `dd` with `/dd` plus the APK path, or ask the agent in plain language to convert an APK with DopaDroid.
