<#
.SYNOPSIS
  A status page for the user: what is being worked on, by which branch, test slots, recent commits.
  Reads only local files and git; uses no Claude usage.

.EXAMPLE
  .\tools\status.ps1            # opens the page in the browser and refreshes it every 20 s (Ctrl+C stops)
  .\tools\status.ps1 -Once      # write the page once and open it
#>
param(
    [int]$Interval = 20,
    [switch]$Once,
    [switch]$NoOpen,
    [string]$Out = (Join-Path $env:LOCALAPPDATA 'earth-terrain-status\status.html')
)
$ErrorActionPreference = 'Continue'
$repo = Split-Path -Parent $PSScriptRoot
# Always read the board from the main folder (the board lives on main there), even when run from a worktree.
$mainDir = (git -C $repo worktree list --porcelain | Select-Object -First 1) -replace '^worktree ', ''
$mainDir = $mainDir -replace '/', '\'
New-Item -ItemType Directory -Force (Split-Path $Out) | Out-Null

function Enc([string]$s) { [System.Net.WebUtility]::HtmlEncode($s) }
function Ago([long]$unix) {
    $d = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds() - $unix
    if ($d -lt 90) { return 'just now' }
    if ($d -lt 3600) { return "$([int]($d / 60)) min ago" }
    if ($d -lt 172800) { return "$([math]::Round($d / 3600, 1)) h ago" }
    return "$([int]($d / 86400)) days ago"
}
function Clean([string]$s) { ($s -replace '\*\*', '' -replace '`', '' -replace '~~', '').Trim() }

$statusName = @{ '>' = 'Building'; '?' = 'Being checked'; '!' = 'Blocked / needs you' }
$statusCls = @{ '>' = 'build'; '?' = 'check'; '!' = 'block' }

function Build-Page {
    $now = Get-Date
    $board = Get-Content (Join-Path $mainDir 'TASKS.md') -Encoding UTF8

    # --- board: active tasks, grouped by goal
    $active = @(); $goal = ''
    foreach ($line in $board) {
        if ($line -match '^## (G\d+\.\s*.*)') { $goal = $Matches[1] }
        if ($line -match '^## Done recently') { break }
        if ($line -match '^\s*- \[([>?!])\]\s*(.*)$') {
            $st = $Matches[1]; $text = Clean $Matches[2]
            $id = if ($text -match '(G\d+(\.\d+)+)') { $Matches[1] } else { '' }
            $br = if ($text -match '((feat|check)/[\w.\-]+)') { $Matches[1] } else { '' }
            $active += [pscustomobject]@{ St = $st; Id = $id; Branch = $br; Text = $text; Goal = $goal }
        }
    }
    # --- done recently
    $done = @(); $inDone = $false
    foreach ($line in $board) {
        if ($line -match '^## Done recently') { $inDone = $true; continue }
        if ($inDone -and $line -match '^## ') { break }
        if ($inDone -and $line -match '^- (.*)') { $done += (Clean $Matches[1]); if ($done.Count -ge 10) { break } }
    }
    # --- inbox
    $inbox = @(); $inInbox = $false
    foreach ($line in $board) {
        if ($line -match '^## Inbox') { $inInbox = $true; continue }
        if ($inInbox -and $line -match '^(## |---)') { break }
        if ($inInbox -and $line -match '^\s*- (.*)') { $inbox += (Clean $Matches[1]) }
    }

    # --- test slots
    $slots = @()
    # testenv prints its slots with Write-Host: catch the information stream and read the "Key : value" blocks
    try {
        $txt = (& (Join-Path $mainDir 'tools\testenv\testenv.ps1') status 6>&1 2>$null | Out-String)
        foreach ($blk in ($txt -split '(?m)^(?=Slot\s+:)')) {
            if ($blk -notmatch 'Slot\s+:\s*(\d+)') { continue }
            $o = [ordered]@{}
            foreach ($m in [regex]::Matches($blk, '(?m)^(\w+)\s+:\s*(.*?)\s*$')) { $o[$m.Groups[1].Value] = $m.Groups[2].Value }
            $slots += [pscustomobject]$o
        }
    } catch {}

    # --- worktrees
    $wts = @(); $cur = $null
    foreach ($l in (git -C $mainDir worktree list --porcelain)) {
        if ($l -match '^worktree (.*)') { $cur = [ordered]@{ Path = ($Matches[1] -replace '/', '\'); Branch = '' }; $wts += $cur }
        elseif ($l -match '^branch refs/heads/(.*)') { $cur.Branch = $Matches[1] }
    }
    $wtRows = foreach ($w in $wts) {
        if (-not (Test-Path $w.Path)) { continue }
        $last = git -C $w.Path log -1 --format='%ct%x09%s' 2>$null
        $t, $msg = $last -split "`t", 2
        $dirty = @(git -C $w.Path status --porcelain 2>$null).Count
        $ahead = if ($w.Branch -and $w.Branch -ne 'main') { git -C $mainDir rev-list --count "main..$($w.Branch)" 2>$null } else { '' }
        $task = ($active | Where-Object { $_.Branch -and $_.Branch -eq $w.Branch } | Select-Object -First 1)
        if (-not $task) {
            # board lines often name the branch without the prefix ("feat/b4-water" vs "build-b4-water")
            $short = $w.Branch -replace '^(feat|check)/', ''
            $task = ($active | Where-Object { $_.Text -match [regex]::Escape($short) } | Select-Object -First 1)
        }
        $slot = ($slots | Where-Object { $_.Owner -eq $w.Path } | Select-Object -First 1)
        [pscustomobject]@{
            Name = Split-Path $w.Path -Leaf; Branch = $w.Branch; T = [long]$t; Msg = $msg; Dirty = $dirty
            Ahead = $ahead; Task = $task; Slot = $slot
        }
    }
    $wtRows = @($wtRows | Sort-Object T -Descending)

    # --- recent commits on all branches
    $commits = @(git -C $mainDir log --all --since='36 hours ago' -n 30 --source --format='%ct%x09%h%x09%S%x09%s' 2>$null)

    # ---------- HTML
    $sb = New-Object System.Text.StringBuilder
    $null = $sb.Append(@"
<!DOCTYPE html><html><head><meta charset="utf-8"><meta http-equiv="refresh" content="$Interval">
<title>E-rrain: what's going on</title>
<style>
:root{--bg:#16181d;--card:#1f232b;--line:#2c313b;--text:#e6e8ec;--dim:#9aa1ad;--build:#4aa3ff;--check:#e0b341;--block:#ef6461;--ok:#55c27a}
body{margin:0;background:var(--bg);color:var(--text);font:14px/1.45 system-ui,Segoe UI,sans-serif}
main{max-width:1200px;margin:0 auto;padding:20px}
h1{font-size:20px;margin:0 0 2px}h2{font-size:15px;margin:26px 0 8px;color:var(--dim);text-transform:uppercase;letter-spacing:.06em}
.sub{color:var(--dim);font-size:12px}
.grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(340px,1fr));gap:10px}
.card{background:var(--card);border:1px solid var(--line);border-radius:8px;padding:10px 12px}
.card.live{border-left:4px solid var(--ok)}.card.idle{opacity:.55}
.tag{display:inline-block;font-size:11px;font-weight:600;padding:1px 7px;border-radius:10px;margin-right:6px;color:#111}
.build{background:var(--build)}.check{background:var(--check)}.block{background:var(--block)}.ok{background:var(--ok)}.off{background:#555;color:#ddd}
.id{font-weight:600}.br{font-family:Consolas,monospace;font-size:12px;color:var(--dim)}
details summary{cursor:pointer;list-style:none}details summary::-webkit-details-marker{display:none}
details[open] summary .short{display:none}.full{color:var(--dim);margin-top:6px;white-space:pre-wrap}
table{width:100%;border-collapse:collapse}td{padding:4px 8px;border-bottom:1px solid var(--line);vertical-align:top}
td.t{white-space:nowrap;color:var(--dim);width:90px}
ul{margin:0;padding-left:18px}li{margin:3px 0}
.legend span{margin-right:12px}
</style></head><body><main>
<h1>E-rrain: what's going on</h1>
<div class="sub">Updated $(Enc ($now.ToString('ddd d MMM, HH:mm:ss'))) &middot; refreshes every $Interval s &middot; from TASKS.md, git and the test slots (no Claude usage)</div>
"@)

    # Live work (worktrees)
    $liveCut = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds() - 6 * 3600
    $null = $sb.Append('<h2>Branches being worked on</h2><div class="sub legend"><span><span class="tag ok">active</span>commit in the last 6 h or using the game</span><span>faded = idle</span></div><div class="grid" style="margin-top:8px">')
    foreach ($r in $wtRows) {
        if ($r.Branch -eq 'main') { continue }
        $live = ($r.T -gt $liveCut) -or $r.Slot
        $cls = if ($live) { 'card live' } else { 'card idle' }
        $null = $sb.Append("<div class='$cls'><div><span class='br'>$(Enc $r.Branch)</span></div>")
        if ($r.Task) {
            $null = $sb.Append("<div style='margin:4px 0'><span class='tag $($statusCls[$r.Task.St])'>$($statusName[$r.Task.St])</span><span class='id'>$(Enc $r.Task.Id)</span></div>")
        }
        $null = $sb.Append("<div>Last commit $(Ago $r.T): $(Enc $r.Msg)</div><div class='sub'>")
        $bits = @()
        if ($r.Ahead -ne '') { $bits += "$($r.Ahead) commits not on main" }
        if ($r.Dirty -gt 0) { $bits += "$($r.Dirty) files changed, not committed yet" }
        if ($r.Slot) { $bits += "test slot $($r.Slot.Slot): server $($r.Slot.Server), viewer $($r.Slot.Viewer)" }
        $null = $sb.Append((($bits | ForEach-Object { Enc $_ }) -join ' &middot; ') + '</div></div>')
    }
    $null = $sb.Append('</div>')

    # Board: active tasks
    $null = $sb.Append("<h2>Board: in progress, checking, blocked ($($active.Count))</h2><div class='grid'>")
    $liveBr = @($wtRows | Where-Object { $_.Branch -ne 'main' -and (($_.T -gt $liveCut) -or $_.Slot) } | ForEach-Object { $_.Branch })
    foreach ($a in $active) {
        $a | Add-Member -Force NoteProperty Live ([bool]($liveBr | Where-Object { $a.Branch -eq $_ -or $a.Text -match [regex]::Escape(($_ -replace '^(feat|check)/', '')) }))
    }
    foreach ($a in ($active | Sort-Object @{ e = { -not $_.Live } }, @{ e = { @{ '?' = 0; '>' = 1; '!' = 2 }[$_.St] } })) {
        $short = if ($a.Text.Length -gt 170) { $a.Text.Substring(0, 170) + '...' } else { $a.Text }
        $cc = if ($a.Live) { 'card live' } else { 'card' }; $now2 = if ($a.Live) { "<span class='tag ok'>active now</span>" } else { '' }
        $null = $sb.Append("<div class='$cc'><details><summary>$now2<span class='tag $($statusCls[$a.St])'>$($statusName[$a.St])</span><span class='id'>$(Enc $a.Id)</span> <span class='br'>$(Enc $a.Branch)</span><div class='short'>$(Enc $short)</div></summary><div class='full'>$(Enc $a.Text)</div></details><div class='sub'>$(Enc $a.Goal)</div></div>")
    }
    $null = $sb.Append('</div><div class="sub" style="margin-top:4px">Click a card to read the whole board line. Green = a branch for it had a commit in the last 6 h; the rest are marked on the board but nobody is on them right now.</div>')

    # Test slots
    $null = $sb.Append('<h2>Test slots (the game)</h2><div class="grid">')
    if (-not $slots) { $null = $sb.Append('<div class="card">Could not read the test slots.</div>') }
    foreach ($s in $slots) {
        $free = $s.Owner -match 'free'
        $tag = if ($free) { "<span class='tag off'>free</span>" } else { "<span class='tag build'>taken</span>" }
        $who = if ($free) { '' } else { Enc (Split-Path $s.Owner -Leaf) }
        $null = $sb.Append("<div class='card'>$tag<b>Slot $($s.Slot)</b> $who<div class='sub'>server $(Enc $s.Server) &middot; viewer $(Enc $s.Viewer)</div></div>")
    }
    $null = $sb.Append('</div>')

    # Recent commits
    $null = $sb.Append('<h2>Recent commits (last 36 h, all branches)</h2><div class="card"><table>')
    foreach ($c in $commits) {
        $t, $h, $src, $s = $c -split "`t", 4
        $src = $src -replace '^refs/(heads|remotes)/', ''
        $null = $sb.Append("<tr><td class='t'>$(Ago ([long]$t))</td><td class='br'>$(Enc $src)</td><td>$(Enc $s)</td></tr>")
    }
    $null = $sb.Append('</table></div>')

    # Done recently + inbox
    $null = $sb.Append('<h2>Done recently (from the board)</h2><div class="card"><ul>')
    foreach ($d in $done) { $null = $sb.Append("<li>$(Enc $d)</li>") }
    $null = $sb.Append('</ul></div>')
    $inboxHtml = if ($inbox) { ($inbox | ForEach-Object { "<li>$(Enc $_)</li>" }) -join '' } else { '<li class="sub">empty</li>' }
    $null = $sb.Append("<h2>Your inbox on the board</h2><div class='card'><ul>$inboxHtml</ul></div>")
    $null = $sb.Append('</main></body></html>')

    # write to a temp file and swap, so the browser never loads half a page
    $tmp = "$Out.tmp"
    [System.IO.File]::WriteAllText($tmp, $sb.ToString(), (New-Object System.Text.UTF8Encoding $false))
    Move-Item -Force $tmp $Out
}

Build-Page
if (-not $NoOpen) { Start-Process $Out }
if ($Once) { Write-Host "Status page: $Out"; return }
Write-Host "Status page: $Out (updates every $Interval s; close this window or press Ctrl+C to stop)"
while ($true) {
    Start-Sleep -Seconds $Interval
    try { Build-Page } catch { Write-Warning $_ }
}
