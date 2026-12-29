# E-rrain (Earth Terrain)

NeoForge **1.21.1** terrain generation mod. Mod ID `earth_terrain`, base package `com.earthterrain`.

Details that only some sessions need live in the vault (read them when the task needs them):
- [Test slots](vault/Tools/Test%20slots.md): testing in the game (`testenv.ps1`, the `testgame` MCP, the user's `moddev` instance, in-game gotchas).
- [Test scheduler](vault/Tools/Test%20scheduler.md): the queue that runs every unit test and headless tool on this PC (rule below: "One test queue").
- [Build and install](vault/Tools/Build%20and%20install.md): `installToPrism`, Java, Avast hosts, and **upload days** (see the short rule below).
- [Models and textures](vault/Tools/Models%20and%20textures.md): hand-written JSON + Pillow, Blockbench, Blender.

## One test queue (user request, 2026-12-22)

All unit tests and headless tools of all worktrees go through one queue, which shares out memory and processor by itself:

- `python tools\testq.py test <task> [--slow] [--tests <pattern>]` (`test`, `testCore`, `testChunk`, `testWeather`, `testAll`), `python tools\testq.py tool <runGenTool|...> --args="..."`, or `python tools\testq.py run --mem <GB> -- <command>` for a script such as `riverscan.py`. `check.ps1` uses the queue itself.
- **Run it with `run_in_background` and end your turn.** It returns when the job is done, with the result and the failures. Waiting for its turn is part of the command.
- **Never** write a script that waits for free memory, never start tests with `gradlew test...` or a `-PtestForks` number, and never submit the same job twice because it seems slow. `python tools\testq.py status` says in one line why something waits.
- `gradlew build` runs the tests outside the queue: use `gradlew build -x test`.
- Another session's job is not yours to `cancel`, `pause` or lower; the user and the coordinator may change `priority` and `workers`.
- The user watches with `tools\progress.ps1 -Watch`.

## Workflow: build, check, fix, in parallel

Three roles:

| Role | Who | Model | Job |
|---|---|---|---|
| **Builder** | the main session | Opus 5.6, **low** effort | Writes features and their tests, hands them off, runs the fix loop, merges. |
| **Checker** | `mod-checker` agent | Sonnet 5.6, **medium** | Checks a large non-terrain feature, makes up to **two** fix attempts. |
| **Fixer** | `mod-fixer` agent | Opus 5.6, **medium** (high only when stuck, see below) | Takes over when the checker's fix fails; also tests terrain batches directly. |

If the main session isn't on Opus 5.6 low effort, tell the user once at the start. Subagents can't start other agents, so **the builder runs the whole loop**.

### Small change or large feature?

Decide before building, and note it on the board line (`small` / `large`).

- **Small** (all of these): one system or two closely tied ones; roughly 300 changed lines or fewer, tests not counted; no new blocks, items, models or textures; no change to save formats; no broad change to how terrain looks (a new worldgen stage, reworked rivers or biomes, a new noise layer). **If unsure, treat it as small**: the self-check below catches what doesn't fit.
- **Large**: everything else. Terrain (`gen/`) goes into a batch (below); other large work goes the normal route (build, checker, fixer).

**Small changes: the builder checks them itself**, with no checker:

1. Build on a `feat/<name>` branch in its own worktree, with unit tests, as in step 1.
2. Check it yourself: `.\tools\check.ps1 -Scope auto` (the scope's unit tests and headless tools, see "Test scopes"), the tests the change needs before a merge (see "Tests before a merge"), and compare against `main` where the change should move a number. If it needs a look in the game, take a test slot yourself from the feature worktree ([Test slots](vault/Tools/Test%20slots.md)), and **always** `testenv.ps1 release` after.
3. Merge into `main`, then remove the worktree and the branch, as in step 4. Board `[x]`, "Done recently" and the vault changelog as usual.
4. If the self-check turns up more than a quick fix, or the change grows past "small", hand it on as a large feature (a terrain one joins the next batch).

### 1. Build a feature (builder)

- Keep the main folder on `main` (it holds the task board). Build each feature in its own worktree and branch: `git worktree add ..\earth-terrain-worktrees\build-<name> -b feat/<name> main` (or off another `feat/` branch if it needs that work; rebase after that one merges).
- Pick work from `TASKS.md` (inbox first, then the next `[ ]` task in milestone order) and mark it `[>]` before starting.
- Write the code **and its tests**:
  - **Unit tests** in `src/test/java` (JUnit 5; `gen.core` is plain Java, no Minecraft). Run `python tools\testq.py test test` (fast) or the scope's task and make them pass. A test that takes over ~5 s gets `@Tag("slow")`.
  - An **in-game test plan** only if the scope needs the game: seeds, coordinates, commands, and what should be seen.
- Update the feature's **vault notes** (`vault/Systems/`) on the same branch: how it works, what it talks to, state, gotchas, a History line. New system: copy `vault/Templates/System note.md`.
- `.\gradlew.bat build -x test` must pass. Commit.

### 2. Hand off to the checker (builder, large non-terrain features)

- Make a worktree for it: `git worktree add ..\earth-terrain-worktrees\<name> -b check/<name> feat/<name>`.
- Start `mod-checker` **in the background** (no `isolation`), with a hand-off containing:
  - the worktree's absolute path and branch;
  - the **spec**: which sections of `terrain-climate-mod-spec.md` / `DESIGN.md` it implements, and what the result should look like;
  - **what's done**, and what's **not done yet** (so it isn't reported);
  - **Scope**: the output of `.\tools\testscope.ps1`, plus anything it can't see (e.g. "renders differently: check in game");
  - the **builder's tests**: unit test class names, the `check.ps1` arguments (seed, `-Areas`, `-Layers`, `-Crop`), and a short in-game plan only if the scope needs the game: a few points (seed + x,z) and what should be there. Concrete points keep the checker from exploring.
- Keep the hand-off text: every later agent gets it too.

### 3. Keep building while it tests (builder)

- Start the next feature on a new branch while the checker runs. The builder may use the test queue and `gradlew build -x test`, but **not** `testenv.ps1`, `installToPrism` or the game MCP tools (`testgame`, `mcpfabric`): testers own the game slots. (Exception: self-checking a **small** change, above, in a free slot.)
- Never edit files in a worktree a checker or fixer is working in.
- **Testers run in parallel, one test slot each** (3 slots, the third only when memory allows). Before starting another checker/fixer, run `.\tools\testenv\testenv.ps1 status`: if every slot is taken, wait for one to finish.

### 4. Act on the result (builder)

- **PASS** or **FIXED**: merge `check/<name>` into `main`, remove the worktree (`git worktree remove`), delete `feat/<name>` and `check/<name>`. Rebase any feature branch that was built on it.
- **ESCALATE** (checker) or **FAIL** (fixer): start `mod-fixer` in the background on the **same worktree**, with the hand-off plus the last report and a short summary of the earlier ones. Repeat with a new fixer after each FAIL.
- **Effort:** fixers run on medium. Start one on **high** (Agent tool `effort: "high"`) only when medium is stuck: a medium fixer FAILs twice in a row on the same problem, or reports it can't find the cause. Go back to medium for the next feature.
- **Stop after 5 fixer attempts** on one feature: tell the user what's failing and what was tried, and ask how to go on. The other features keep going meanwhile.
- A feature is done only when it passes and is merged.

### Terrain batches (user request, 2026-12-17; cap and fixer added 2026-12-18)

Terrain changes (`gen/`) are tested **together, once**, not one feature at a time. For terrain this replaces the per-feature checker and the per-feature tests before a merge.

1. Each builder builds on its own `feat/<name>` branch, runs only its own unit tests and the fast suite (`testq.py test test`), and commits. Its **last commit** message starts with `Ready for batch: <task IDs>`; that is the signal, no board edit. No checker, no `testAll`, no merge into `main`.
2. **Cut a batch** when 4 branches are ready, or when the oldest ready branch has waited 2 days, whichever comes first. **At most 5 features per batch**; the rest wait for the next. Find ready branches with `git log --all --grep "^Ready for batch" --format="%D %s"` (branches not yet merged into `main`).
3. One session (the one that started the builders, else the last builder to finish) makes `feat/terrain-batch` from `main` in its own worktree and merges every ready branch into it, one after another. It resolves conflicts and bumps `RegionStore.GENERATOR_VERSION` once for the batch. Mark the batch's tasks `[?]` in one board commit.
4. One **`mod-fixer`** (not the checker: no hand-over between agents) tests the batch and fixes what fails: `testAll` once, plus `check.ps1` and cropped maps against `main`. The hand-off lists each feature and what it should look like, and how they should look combined. FAIL → a new fixer, as in step 4 above.
5. To find which feature causes a failure, compare cropped maps (`runGenTool`) of single feature branches against the batch before re-running tests. A feature that can't be fixed soon is left out, so it doesn't hold up the rest.
6. On PASS the batch merges into `main` in one go, and all its board tasks become `[x]` in the same commit as the Changelog line.

Other work (weather, client, tools) keeps the normal route.

### Saving usage (user request, 2026-12-10)

All sessions and agents share one 5-hour limit. Measured on 2026-12-09/10: about 65% of usage was sessions re-reading their own long conversation on every step, so **short conversations and few steps** save the most.

- **Fresh builder per task.** A builder session does **one large task, or up to three small ones**, then hands over and stops. It also hands over at the next clean point once its context passes ~120k tokens (`get_usage`, `context`). Never give a finished builder another task: start a new session.
- **Handing over:** merge or commit everything, set the board statuses, put what the next builder needs on the board line or in the vault note (not in chat), release the test slot, and end with a report of at most 10 lines: merged, unfinished (branch, worktree, next step), questions for the user.
- **Starting a builder:** the brief is short: area, task IDs, unfinished branches, what other sessions own. The board and vault hold the rest. Opus 5.6, low effort.
- **Check the limit** (`get_usage`, `plan`) before starting a large task, checker or fixer. From **95%** of the 5-hour limit (user, 2026-12-17; was 80%) start none of those: finish or commit what is open, note the next step on the board, and stop until it resets.
- **Fewer steps:** put independent calls in one message, chain commands, and don't poll or end turns with "still waiting": background work wakes the session by itself.
- **Small outputs:** search, then read only the part needed; send long output to a file and show the tail or the failures.
- **Few messages between sessions:** each one makes the receiver re-read its conversation. Only send what changes the other's work, in one message; routine news goes on the board.
- **Fixers:** after ~60 steps without a passing fix, commit, report FAIL with what was learned, and let a fresh fixer continue. Give the next one a short summary of earlier attempts plus the last report, not every report in full.

### Tests before a merge (user request, 2026-12-21)

Not every merge needs `testAll`. `.\tools\testscope.ps1` ends with a "Before the merge" line that says which of these applies:

| Change | Tests |
|---|---|
| One area (such as weather) | `test` plus all of that area's tests, slow ones too (`testWeather`), in one job: `testq.py test test testWeather` |
| Only textures, docs, vault or tools | no unit tests, only the check that fits |
| Terrain (`gen/`) | `testAll`, once per batch |
| Build files, other main code, code that another area uses, or several areas | `testAll` |
| Not sure | `testAll` |

**Before an upload, `main` gets one `testAll`**, unless no code changed since the last one that passed: `git diff --stat testall-ok main -- src build.gradle gradle.properties`. Run it in a worktree of `main`; when it passes, move the mark: `git tag -f testall-ok <commit>`. If it fails, find the merge that caused it and fix that first; if that can't be done in time, tell the user before uploading.

### Upload days: Tuesday, Thursday and Sunday (user request, 2026-12-10; Thursday instead of Friday since 2026-12-18)

On these days, end **every** run (each builder hand-over, and at 95% of the limit before anything else) by committing open work (unfinished as `WIP: ...` on its own branch, never on `main`) and running `.\tools\upload.ps1` from the main folder until it prints "Everything is on GitHub". This is the user's standing OK to push; on other days push only when asked. Never force-push. Details: [Build and install](vault/Tools/Build%20and%20install.md).

### Task board (`TASKS.md`)

The board lists what still needs to be made and what is being worked on: goals (G1) > areas (G1.1) > tasks (G1.1.1) > sub-tasks as deep as needed. The user adds things to its **Inbox** and may edit any part.

- **Only the builder edits it, only in the main folder on `main`.** Commit board changes on their own (`Board: ...`), never on a feature branch, so merges never conflict. Re-read the file right before each edit: the user may have changed it.
- **Few board commits (2026-12-18).** About a third of all commits were board edits, each costing steps. A task gets **two** board commits: one when work starts (`[>]` with branch, plus any inbox filing done this session), and one at merge (`[x]`, "Done recently" with the merge commit, and the vault `Changelog.md` line, together). Fold other edits (new tasks from "Board notes", `[!]`) into the next of those two commits instead of committing them alone; commit them on their own only at hand-over. Batch tasks get one more: `[?]` when the batch is cut. No commit for "ready for batch" or progress notes.
- **Inbox:** at the start of each session and whenever you pick new work, move each inbox line into the right goal/area as a task (new area or goal if none fits). If a line is unclear, ask the user instead of guessing. Never delete the user's words without filing them somewhere.
- **Statuses:** `[>]` with branch while building, `[?]` while a checker/fixer or a batch has it, `[x]` when merged, `[!]` with a reason when blocked or waiting for the user.
- **Split big tasks** into sub-tasks before building them; one feature branch should finish one task or sub-task.
- **Checker and fixer don't edit the board.** Their reports end with "Board notes" (new bugs, follow-ups, things out of scope); the builder files those as tasks.
- Don't renumber existing IDs; new tasks take the next free number.

### Vault (`vault/`, an Obsidian vault)

Notes on how each system works, what is done, how the systems interact, and ideas. Start at `vault/Home.md`; the rules are in `vault/How this vault works.md`. The board says *what to do*; the vault says *how things work*.

- **Read the notes** of the systems a task touches before building or checking it.
- **System notes change with the code**, on the feature branch (builder) or in the check worktree (checker/fixer: correct what turned out wrong, add Gotchas). Notes about other systems: put it in "Board notes".
- **On `main`, the builder only:** `Changelog.md` (a line per merge, with the board edit), `Home.md` / `Map of the mod.md` links, and moving `Ideas.md` "Ready for the board" items into `TASKS.md` during inbox triage.
- The user writes anywhere in the vault. Re-read a note before editing it; never delete the user's words.
- Absolute dates, plain words, link with `[[Note name]]` instead of repeating; `DESIGN.md` stays the place for spec deviations.

Commit messages end with: `Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>`

### Test scopes (keep tests small)

Test only what a change touches; usage grows with every tool call and every image an agent reads.

**Less in-game testing (user request, 2026-12-13).** The game is the most expensive check, so it is the exception:
- **Default: no game.** Unit tests and the headless tools (`runGenTool`, `runRiverScan`, `runWeatherTool`) are enough for terrain, rivers, biomes, caves and weather-core changes, including when "the look changed": compare cropped maps instead.
- **Open the game only when** a change can't be judged any other way (rendering, textures, models, client screens, sky and clouds), or to confirm a bug the user saw in game at their coordinates. Then: one slot, server-only text tools first, a viewer only for the few screenshots needed, and no retry loops. If the viewer fails twice, skip the in-game part and note it on the board. How: [Test slots](vault/Tools/Test%20slots.md).
- **Not every change needs a checker in the game either:** the checker runs the scope's unit tests and headless tools; in game only under the rule above.
- Unit tests stay as they are (they cost little usage): the scope's tests, and before a merge what "Tests before a merge" says.

| Changed | Unit tests | Headless tool | In game |
|---|---|---|---|
| `gen/core`, `gen/region` | `test` (fast suite) | `runGenTool --layers <touched> --crop ... --maxPx 512` | no (maps instead) |
| `gen/chunk` | `testChunk` (slow ones too) | `runRiverScan`, all areas in one call | no, unless a user-reported spot needs it: server only, text tools |
| `weather/core` | `testWeather` | `runWeatherTool` | no |
| other `weather/` (blocks, client) | `testWeather` | | server + viewer only if it renders differently |
| `client/`, `assets/`, `tools/textures` | | | viewer, look at it |
| `resources/data` | | | server: loads, `locate` |
| `build.gradle`, other main code | `testAll` | | server starts |
| docs, vault, `.claude`, tools | none | | |

- `.\tools\testscope.ps1` prints the scopes for a branch; `.\tools\check.ps1 -Scope auto` runs them in one call and prints a short summary (logs in `build\check\`).
- The task `test` skips tests tagged `slow`; `testCore`, `testChunk`, `testWeather` run one package; `testAll` runs everything.
- Agents: at most 6 images per run, cropped maps, text tools before screenshots.
