---
tags: [meta]
updated: 2026-12-07
---
# How this vault works

## What goes where
| Question | Where |
|---|---|
| What still needs doing? Who is on it? | `TASKS.md` (task board) |
| Why does the code differ from the spec? | `DESIGN.md` |
| How does X work, what does it touch, what's its state? | a note in `Systems/` |
| How do the parts fit together? | [[Map of the mod]] |
| What changed lately? | [[Changelog]] |
| Half-formed ideas, questions, "what if" | [[Ideas]] |
| Commands and tools | `Tools/` |

Keep notes short and plain. Link instead of repeating: if `DESIGN.md` already explains a decision, link to it.

## Every system note has
Front matter: `status` (planned / building / checking / done / needs work), `tasks` (board IDs), `code` (main
classes), `spec` (spec sections), `updated` (date). Then these sections, from [[System note]] (in `Templates/`):
- **What it does**: two or three sentences a player could follow.
- **How it works**: the steps, the main classes, the numbers that matter.
- **Talks to**: links to the systems it reads from and feeds, and what passes between them.
- **State**: what works, what's being checked, known problems.
- **Gotchas**: things that bit someone, so the next agent doesn't repeat them.
- **History**: one dated line per real change, with the commit or branch.

## You (the user)
Write anywhere, any time. Add ideas to [[Ideas]], comment in any note, add new notes. Obsidian's graph view
shows how the systems connect. If you want something *built*, also put it in the `TASKS.md` inbox (or write it in
[[Ideas]] under "Ready for the board" and the builder moves it).

## Agents
- **Builder:** update the system notes for a feature **on the feature branch, with the code**, so notes and code
  merge together. When a branch merges, add a line to [[Changelog]] on `main` (with the board edit). Triage
  [[Ideas]] "Ready for the board" into `TASKS.md` with the inbox.
- **Checker / fixer:** in your worktree, fix anything in the notes of the feature you're checking that turned out
  wrong, and add Gotchas you learned. Commit with your work. Anything about other systems goes in your report's
  "Board notes"; don't edit other notes.
- New system? Copy [[System note]], link it from [[Home]] and [[Map of the mod]].
- Rewrite stale text instead of piling on; History keeps the old story in one line.
- Dates are absolute (2026-12-07), never "today".
