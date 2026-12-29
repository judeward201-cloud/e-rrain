---
tags: [tools]
updated: 2026-12-18
---
# Build and install

Moved here from `CLAUDE.md` on 2026-12-18.

- Build and copy into the Prism test instance: `.\gradlew.bat installToPrism`
  - Copies `build/libs/earth_terrain-<version>.jar` into `%APPDATA%\PrismLauncher\instances\moddev\minecraft\mods` and deletes older `earth_terrain-*.jar` there.
  - Other folder: `-PprismModsDir="C:/path/to/mods"`.
- The machine-wide `JAVA_HOME` is Java 17. That is fine for running Gradle; the build compiles with a Java 21 toolchain (Java 21 is at `C:\Program Files\Eclipse Adoptium\jdk-21.0.5.11-hotspot`).
- **Avast Web Shield** intercepts HTTPS. The user added Avast exceptions for the download hosts; if a build fails with "PKIX path building failed" or "Plugin ... was not found", a new host needs an exception. Check a host's certificate issuer: if it is "Avast Web/Mail Shield Root", tell the user to add it. Hosts excepted so far: plugins.gradle.org, plugins-artifacts.gradle.org, services.gradle.org, downloads.gradle.org, repo.maven.apache.org, repo1.maven.org, maven.neoforged.net, maven.parchmentmc.org, api.foojay.io, libraries.minecraft.net, launchermeta.mojang.com, piston-meta.mojang.com, piston-data.mojang.com, resources.download.minecraft.net.

## Upload days: Tuesday, Thursday and Sunday (user request, 2026-12-10; Thursday instead of Friday since 2026-12-18)

On these days the day's **last usage run** (the last 5-hour window worked in) must end with everything on GitHub. This is the user's standing OK to push to `origin`; on other days push only when asked.

- **Keep usage for it.** Nobody can be sure which run is the last, so upload at the end of **every** run on these days: when a builder hands over, and at 95% of the 5-hour limit before anything else. Never let the limit run out first.
- **How:** commit all open work in your worktrees (unfinished work as `WIP: ...` on its own branch, never on `main`), give `main` its `testAll` if code changed since the tag `testall-ok` (`CLAUDE.md`, "Tests before a merge"), then run `.\tools\upload.ps1` from the main folder. It pushes `main` and every `feat/*` and `check/*` branch, checks they arrived, and lists anything left out. Ask a running checker or fixer to commit its own worktree; don't commit for it.
- **Done** means it prints "Everything is on GitHub". Otherwise fix what it lists and run it again; if that fails, tell the user what is missing. Never force-push, and never commit secrets or build output.
- **Missed one?** The next session to run uploads first.

Related: [[Test slots]], [[Models and textures]].
