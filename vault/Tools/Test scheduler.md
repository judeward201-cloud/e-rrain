---
tags: [tools]
updated: 2026-12-28
---
# Test scheduler

One queue for the whole PC that runs the unit tests and headless tools of every worktree (`tools\testq.py`). Nobody waits for memory by hand any more: submit, and the command returns when the job is done.

## Use it

Run it in the worktree you want to test, in the background. It returns with the result: exit code 0 = all passed, 1 = failures, 2 = could not start (compile error, no such test), 3 = cancelled.

| Command | Does |
|---|---|
| `python tools\testq.py test testAll` | a test task of `build.gradle` (`test`, `testCore`, `testChunk`, `testWeather`, `testAll`; several at once is fine: a class that two of them have runs once, in the one that runs all of it, and its result file is only in that task's folder) |
| `python tools\testq.py test test --slow --tests *RiverEndsTest` | only some classes or methods, same patterns as Gradle; `--slow` is Gradle's `-Pslow` |
| `python tools\testq.py tool runGenTool --args="--seed 42 --out maps/"` | a headless tool of `build.gradle`; `--mem 6` says how many GB it may need |
| `python tools\testq.py run --mem 6 -- python tools\riverscan.py ...` | any other headless command |
| `... --title "Boat scan, seed 42"` with `run` or `tool` (before the `--`) | the name in the list. Without it: the script or main class and its last three arguments, such as `scan.sh amount 3 42` |
| `python tools\testq.py status` | the queue, the workers, the time left, and why something waits |
| `... priority <job> high\|normal\|low` | who goes first |
| `... workers <n\|auto>`, `... workers <n\|auto> --job <job>` | limit the workers, for the whole PC or one job |
| `... pause [minutes]`, `... resume` | pause ends by itself (60 minutes unless you say otherwise) |
| `... cancel <job>`, `... wait <job>` | stop a job; wait for one again when its first command was cut off |

`tools\progress.ps1 -Watch` shows the same status, refreshed.

## How it works

- **Submit (client).** Gradle compiles once and `tools\testq\describe.gradle` (an init script, so older branches work too) writes down what the task would run: Java, JVM arguments, system properties, classpath, working folder, tags, filters. The compiled classes are copied to the job, so later edits in the worktree don't change a job that is queued. `TestWorker discover` then asks JUnit for the list of classes.
- **Scheduler.** One background Python process, started by the first client, gone 5 minutes after the last job. It holds a lock on a file, which Windows drops when the process ends, so no lock can go stale.
- **Workers.** One JVM per worker (`TestWorker serve`) runs one class at a time and asks for the next, longest first. Like Gradle's it stays alive between classes, so kept regions are reused.
- **Where it keeps things.** `..\earth-terrain-worktrees\.queue`: one folder per job with a journal of every start and result. A new scheduler reads the journals and goes on.

### How many workers
- A new worker starts when free memory, minus what the running workers may still grow, minus the **reserve** (3 GB; 5 GB while a Minecraft window is open), fits one more, and the processor is under 95% (70% with Minecraft; workers run below normal priority). The processor limit doesn't stop the first worker of a job when only jobs of a lower priority run: one `run` job can fill 12 cores by itself.
- **What a test class counts for** is its own peak from earlier runs plus 10% and 0.1 GB (`ram all <class>` or `ram fast <class>` in `times.json`, working set, measured once a second). Classes don't peak together, so on top of that only the two that could grow most count for their whole heap. A class nobody measured yet, or that was stopped for memory, counts for heap + 0.4 GB (2.4), and for half of the rest after two minutes.
- Between two classes a worker cleans its heap (`System.gc()`), so it gives memory back and the next class is measured on its own.
- The `peak` in `scheduler.log` is per worker and in private memory, not per class. A worker that computed under a minute hardly passes 1 GB; one that computed over 7 minutes mostly reaches 2.3. So don't take the average of those lines for what a big test needs.
- A `run` or `tool` job counts for `--mem` only in its first minute, then for the most it has used so far times 1.25 plus 0.3 GB (its whole process tree). What an exact command used is remembered, in any worktree, and replaces `--mem` the next time if it is less. A command nobody has measured starts with at most 3 GB (`FIRST`), whatever was asked; if it is stopped for memory it gets all it asked for.
- When there is less room, a worker that finishes a class stops instead of taking the next.
- Only under 1.5 GB free (2.5 GB with Minecraft) the youngest test class is stopped and put back in the queue; a `run` or `tool` job only when no test class is running, and it then gets all of its `--mem` for the next try.
- With no worker running, one may start as soon as it fits above that danger line plus a little, whatever the reserve says. So the queue slows down but doesn't stand still.
- Usual times are learned from passed runs, apart for the fast suite and for full tasks (a class without its slow tests is much shorter); until then `test-times.tsv` counts.
- Workers run below normal priority, so the game and the desktop go first.

### Who gets them
- **Priority comes first.** A `high` job gets every worker that fits. Lower ones only get what it can't use: when it has no more classes to hand out or has all workers it may have (`workers`), or at most one worker together while there is too little memory for the higher one. Their workers make room after their running class.
- **A terrain batch always goes first** (user, 2026-12-23): every job of a `feat/terrain-batch...` branch, also a `run` or a single test, gets a level of its own above `high`, whatever `--priority` says. While it waits for memory no other job starts, others make room after their running class, and a busy processor doesn't hold it back while others work. A class or tool that already runs is not stopped for it. Only the command `priority <job> <level>` changes it.
- Within one priority a job without a worker goes before a second worker for another, then the next worker goes to the job with the most work left per worker. **Small jobs** (less than a quarter of the work of the largest one that waits) get about a third of the workers together, at least one. When there is room for one worker only, small and large take turns.
- A job with at most 2 classes left keeps its worker until it is done; only a higher priority or too little memory takes it away. A job that lost its worker keeps its place in line (by when it was submitted). Before, a nearly finished job went to the back and could wait over an hour for its last class (user, 2026-12-22).
- A job that has waited 2 minutes for enough memory makes the others of the same or a lower priority hold back at their next class until it fits, but only when everything that runs should end within 2 minutes, or when it has waited 20 minutes. Holding back behind a long class only left the PC idle (seen on 2026-12-22). Running classes are never stopped for it.

### What it does when something breaks

| What | Then |
|---|---|
| Worker crashes, or a class computes nothing for 5 minutes, or computes longer than its limit (6 times its usual time, at least 10 minutes; waiting for a busy processor doesn't count) | the class runs again in a new worker; the second time it counts as a **failure** |
| Class stopped for memory | back in the queue, not counted against it |
| Scheduler dies | Windows stops its workers; any waiting client starts a new one within seconds; only the running classes are repeated |
| Scheduler hangs | a client that sees no sign of life for 90 s stops it and starts a new one |
| Client or session gone | the job gets no new work and is cancelled after 60 s (time for `wait`) |
| A newer version of the scheduler (`VERSION`) | the old one finishes its running classes, starts no others and ends; a waiting client starts the new one, which keeps all results |
| A long job ends after more than 30 later ones | finished jobs are removed by when they ended, not by number, and never while a command still waits for them. A command whose job is gone says so and ends with code 4 |
| Reboot | all clients are gone, so the leftover jobs are cancelled |

A job only passes when every class on its list has exactly one result. Classes that were repeated are named in the summary.

## Differences from a Gradle run
- `earth_terrain.testProgress` points into the job's folder instead of `build\test-progress`. All other JVM arguments are Gradle's own.
- The project's classes come from a copy in the job's folder. Files a test reads by path (`src/...`) are read when it runs, so don't edit those while a job runs.
- Tests in a `@Nested` class are written into the result file of the outer class. There are none today.
- No HTML report; the XML files in `build\test-results\<task>` are the same shape as Gradle's and replace them.
- A class that runs out of memory in a JVM that already ran others gets one more try in a fresh one. The summary says so.
- `describe.gradle` stops with an error when a test task uses a Gradle setting the scheduler doesn't know, instead of quietly running something else.

## Why not Gradle itself
Gradle fixes the number of processes and hands out the classes when a task starts, and knows nothing about other worktrees. Its public API has no way to change either while a task runs. So Gradle still compiles and says what to run, and only the running is ours. Plain `gradlew test` keeps working.

## Measured (2026-12-22)
- Fast suite, the same commit through Gradle and through the queue: 107 classes, 423 tests, all passed, no difference by name or result; in the queue's run a worker and the scheduler were killed on the way.
- `testCore` (44 classes), 4 workers each, on a fairly quiet PC: Gradle 101 s with 38% of the worker time idle, the queue 73 s with 12% idle. The whole PC's processor was idle 71% and 63% of the time.
- `testAll` worked out from `test-times.tsv`, not run: with 6 workers 21 min dealt out in advance as Gradle does, 12 min longest first. The 12 minutes of `WaterGuardSpotsTest` are then the limit: splitting that class is the next gain.
- Memory: a test program took 5 GB, and the workers went 2 -> 1, then to 3 when it was released. With the danger line set high on purpose, two workers were stopped, one class was repeated, and all 36 classes were counted once.
- After a killed scheduler the next one had a busy worker within a second; a hanging one was replaced after about 95 s; a job whose session vanished was cancelled after its grace time.

## Trying out a change to the scheduler
`python tools\testq\test_testq.py` checks the rules. Set `TESTQ_DIR` to an empty folder to get a queue of your own, and `TESTQ_RESERVE=<reserve>,<danger>` to move the memory limits there. Raise `VERSION` in `testq.py` with every change, or the running copy in `.queue\bin` stays in use.

Related: [[Testing]], [[Test slots]], [[Tests on GitHub]] (`testq.py github`).

## History
- 2026-12-22: first version (user: no more waiting for memory by hand, the longest work gets the most, something always uses the computer).
- 2026-12-22: version 6, priority comes first and small jobs share a third of the workers (a batch's `testAll` had 1 worker of 4 while many one-class jobs had the rest).
- 2026-12-23: version 7 (G5.4.22). A test class counts for its own measured peak, so more workers fit; a result can't be cleaned up before its command read it (job 135); no more `held()` crash; nearly finished jobs keep their worker; terrain batches always go first; clear names in the list and `--title`. Version 6 before it, over 12 minutes of a `testAll` with Minecraft closed: 4.5 workers on average, at most 6, processor 71%, 10 GB still free. Version 7, first hour in real use (48 minutes of it with Minecraft closed, mixed work of many sessions): 5.4 workers on average, usually 6, at most 8, processor 76%, 11 GB free on average and never under 7; no class stopped for memory, nothing hung. With Minecraft open (about 17 GB) 0 to 3 workers. Not measured alone, so the two are not a clean comparison.
- 2026-12-28: version 8. On that day 25 scans asked for 3 to 7 GB, used about 2, and waited while 13 GB were free; and `testChunk test --slow` ran 67 classes twice (243 instead of 176).
