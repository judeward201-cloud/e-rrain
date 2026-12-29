---
tags: [tools]
updated: 2026-12-28
---
# Tests on GitHub

`testAll` (or the fast `test`) of one commit on GitHub's machines instead of this PC. The local queue ([[Test scheduler]]) stays as it is and is not involved.

## Use it

Commit first, then in the worktree, in the background:

| Command | Does |
|---|---|
| `python tools\testq.py github testAll` | pushes the commit to its own branch `ci/<commit>`, starts the run, waits, prints failures and a `RESULT:` line like the local queue. `--machines 3` (default 5), `--again` for a new run of a commit that already has one |
| `python tools\testq\shards.py compare` | `build\test-results\testAll` (local) against `build\test-results-github\testAll`, by test name: missing, extra, another outcome. Two folders may be given |

- Exit codes: 0 passed, 1 failed, 2 not started or no usable result, 3 cancelled, 4 GitHub does not answer or takes over 3 hours (the same command waits on).
- A commit that already has a run of that task, going or finished, gets that run's result. Cancelled runs don't count.
- It never forces a push and never touches `main` or the work branch. `ci/<commit>` is removed when the run is over; one stays behind when the session stops early.

## How it works

- `.github/workflows/tests.yml`: up to 10 equal machines and a last job for the result. No planning job: every machine compiles, finds the test classes and works out the same shares, so nothing has to be handed over (each job is billed in whole minutes).
- `tools/testq/shards.py` (only Python, Linux and Windows) finds the classes in the **compiled** class files: annotations, tags, inherited tests. Shares go by `tools/test-times.tsv`, longest first to the machine with the least work; an unknown class counts 30 s. Then plain Gradle: `testAll --rerun --tests A --tests B ... -PtestForks=N`.
- **Processes per machine:** 2 on a private runner (2 processors, 8 GB), 3 on a public one (4, 16 GB), from the machine itself.
- **The result only counts when it is whole.** It fails when a class has no result or two, ran on the wrong machine, has tests in the sources but is not on the list, when a machine left nothing, or when Gradle failed without a failed test.
- The page of the run shows failures, slowest classes and the time of every machine. The artifact `result` has `summary.json` and all XML files (14 days).
- `tools/testq/github.py` is the client, and only runs in the session's own command. `VERSION` of the scheduler doesn't change with it.

## Safety (the repo becomes public)
Read-only token, no secrets, no pull request triggers, no own runners, actions pinned to full commits, inputs only through `env:`, only runs on `main` write the cache (`build.yml`). `test_shards.py` checks these rules for every workflow file. To update an action: `gh api repos/<owner>/<action>/commits/<tag> --jq .sha`.

`build.yml` runs on `main` only.

## Gotchas
- GitHub only starts a workflow by hand when its file is on the **default branch**: `tests.yml` must be on `main` there first. The run then uses the file of the tested commit.
- Meta-annotations of our own (`@SlowTest`) would not be found; there are none.
- Tests: `python tools\testq\test_shards.py`. One share on this PC: `python tools\testq.py run --mem 8 --priority low -- python tools\testq\shards.py run --task testAll --shard 20 --of 20 --forks 3`.

## State
First trial 2026-12-29, `testAll` on ed1764a with 5 private machines: 696 tests in 183 classes, 0 failed, the same as on the PC test by test. About 13 minutes (machines 8 to 13), about 54 billed minutes, 75 minutes of test time (38 on the PC). Not tried yet: a public runner, and a run with the trimmed tests of G5.4.26.

Related: [[Testing]], [[Test scheduler]].

## History
- 2026-12-28: first version (G5.4.27).
