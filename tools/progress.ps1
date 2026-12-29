# How far every test run is, in all worktrees, with a guess of the time left: the shared queue (tools\testq.py) first,
# then runs that somebody started with Gradle itself.
#   powershell -ExecutionPolicy Bypass -File tools\progress.ps1            # once
#   powershell -ExecutionPolicy Bypass -File tools\progress.ps1 -Watch     # keeps updating (Ctrl+C stops it)
#   ... -SaveTimes   # writes how long each test class took in finished runs to tools\test-times.tsv
# The test processes write build\test-progress\<task>-<pid>.txt (src\test\java\com\earthterrain\TestProgress.java).
# This script only reads them. Classes count by how long they usually take, not one each.
param([switch]$Watch, [int]$Every = 5, [switch]$SaveTimes)

$TimesFile = Join-Path $PSScriptRoot 'test-times.tsv'
$UnknownSec = 3          # a class nobody has timed yet
$Full = [string][char]0x2588; $Empty = [string][char]0x2591

function Get-NowMs { [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds() }

function Read-Progress($path) {
    $r = @{ classes = @(); path = $path; end = $null }
    try { $lines = [IO.File]::ReadAllLines($path) } catch { return $null }
    foreach ($l in $lines) {
        $p = $l.Split("`t")
        switch ($p[0]) {
            { $_ -in 'todo', 'run', 'done' } { $r.classes += [pscustomobject]@{ state = $p[0]; name = $p[1]; ms = [long]$(if ($p.Count -gt 2) { $p[2] } else { 0 }) } }
            'task' { $r.task = $p[1] }
            default { $r[$p[0]] = [long]$p[1] }
        }
    }
    if ($r.task -and $r.started) { $r } else { $null }
}

function Get-Times {
    $t = @{}
    if (Test-Path $TimesFile) { foreach ($l in [IO.File]::ReadAllLines($TimesFile)) { $p = $l.Split("`t"); if ($p.Count -eq 2) { $t[$p[0]] = [double]$p[1] } } }
    $t
}

function Get-Worktrees {
    git -C $PSScriptRoot worktree list --porcelain | Where-Object { $_ -like 'worktree *' } | ForEach-Object { $_.Substring(9).Replace('/', '\') }
}

function Format-Span($sec) {
    if ($sec -lt 60) { 'under 1 min' } else { '{0} min' -f [int][Math]::Ceiling($sec / 60) }
}

function Get-Report {
    $times = Get-Times; $now = Get-NowMs; $out = @()
    $workers = @(Get-CimInstance Win32_Process -Filter "name='java.exe'" | Where-Object { $_.CommandLine -match 'GradleWorkerMain' -and $_.CommandLine -match 'earth_terrain\.worktree=' })
    $alive = @{}; foreach ($w in $workers) { $alive[[long]$w.ProcessId] = $w }
    $shown = @{}
    foreach ($wt in Get-Worktrees) {
        $dir = Join-Path $wt 'build\test-progress'
        if (-not (Test-Path $dir)) { continue }
        $files = @(Get-ChildItem $dir -Filter *.txt | ForEach-Object { Read-Progress $_.FullName } | Where-Object { $_ })
        foreach ($g in ($files | Group-Object { $_.task })) {
            # One run: the processes that started within two minutes of the newest one and had not ended by then, or that still live.
            $last = ($g.Group | ForEach-Object { $_.started } | Measure-Object -Maximum).Maximum
            $run = @($g.Group | Where-Object { ($_.started -gt $last - 120000 -and -not ($_.end -and $_.end -lt $last)) -or $alive.ContainsKey($_.pid) })
            $live = @($run | Where-Object { $alive.ContainsKey($_.pid) })
            foreach ($r in $live) { $shown[$r.pid] = $true }
            if ($live.Count -eq 0 -and $now - $last -gt 7200000) { continue }   # finished long ago
            $run = @($run | Where-Object { $alive.ContainsKey($_.pid) -or $_.end })
            $state = if ($live.Count) { 'running' } elseif ($run.Count) { 'finished' } else { 'stopped' }
            if ($state -eq 'stopped') { $out += "{0}  {1}: stopped before the end" -f (Split-Path $wt -Leaf), $g.Name; continue }
            $total = 0.0; $done = 0.0; $left = 0.0; $n = 0; $nDone = 0; $failed = 0; $busy = @(); $untimed = 0
            foreach ($r in $run) {
                $usual = 0.0; $took = 0.0; $mine = 0.0
                foreach ($c in $r.classes) {
                    $w = if ($times.ContainsKey($c.name)) { [Math]::Max(0.1, $times[$c.name]) } else { $UnknownSec }
                    $n++; $total += $w; if (-not $times.ContainsKey($c.name)) { $untimed++ }
                    if ($c.state -eq 'done') { $nDone++; $done += $w; $usual += $w; $took += $c.ms / 1000 }
                    elseif ($c.state -eq 'run') { $s = ($now - $c.ms) / 1000; $part = [Math]::Min($s, 0.9 * $w); $done += $part; $mine += $w - $part; $busy += '{0} ({1:n0} s)' -f $c.name.Split('.')[-1], $s }
                    else { $mine += $w }
                }
                # This process against the usual times: a busy PC makes everything slower.
                $pace = if ($usual -gt 20) { [Math]::Min(5, [Math]::Max(0.3, $took / $usual)) } else { 1 }
                $left = [Math]::Max($left, $mine * $pace); $failed += $r.failed
            }
            if ($n -eq 0) { continue }
            $share = if ($state -eq 'finished') { 1 } elseif ($total -gt 0) { [Math]::Min(0.99, $done / $total) } else { 0 }
            $first = ($run | ForEach-Object { $_.started } | Measure-Object -Minimum).Minimum
            $bar = ($Full * [int][Math]::Floor($share * 30)).PadRight(30, $Empty[0])
            $out += "{0}  {1}" -f (Split-Path $wt -Leaf), $g.Name
            $tail = if ($state -eq 'finished') { 'finished in ' + (Format-Span ((($run | ForEach-Object { $_.end } | Measure-Object -Maximum).Maximum - $first) / 1000)) }
                    else { '{0} left, {1} so far, {2} worker(s)' -f $(if ($untimed -gt $n / 4) { 'unknown time' } elseif ($left -lt 60) { 'under 1 min' } else { 'about ' + (Format-Span $left) }), (Format-Span (($now - $first) / 1000)), $live.Count }
            $out += "  $bar {0,3:n0}%  {1}/{2} classes, {3}, {4}" -f [Math]::Floor($share * 100), $nDone, $n, $(if ($failed) { "$failed FAILED" } else { '0 failed' }), $tail
            if ($busy) { $out += '  now: ' + ($busy -join ', ') }
        }
    }
    # Test processes of branches without the progress file: say at least that they run.
    foreach ($w in $workers) {
        if ($shown[[long]$w.ProcessId]) { continue }
        $m = [regex]::Match($w.CommandLine, 'earth_terrain\.worktree=([^"]+?)"?\s+-')
        $out += '{0}  running since {1:HH:mm}, no progress known (its branch is older than the progress bar, or it is just starting)' -f (Split-Path $m.Groups[1].Value -Leaf), $w.CreationDate
    }
    Push-Location $PSScriptRoot
    try { $q = @(& python (Join-Path $PSScriptRoot 'testq.py') status) } finally { Pop-Location }
    if ($out) { $out = @('', 'Started with Gradle, outside the queue:') + $out }
    $q + $out
}

if ($SaveTimes) {
    $t = Get-Times
    foreach ($wt in Get-Worktrees) {
        # Gradle's own results first, for branches without the progress file.
        Get-ChildItem (Join-Path $wt 'build\test-results') -Filter 'TEST-*.xml' -Recurse -ErrorAction SilentlyContinue | Sort-Object LastWriteTime | ForEach-Object {
            $m = [regex]::Match((Get-Content $_.FullName -TotalCount 2) -join ' ', '<testsuite name="([^"]+)" tests="\d+" skipped="\d+" failures="0" errors="0".*? time="([\d.]+)"')
            if ($m.Success) { $t[$m.Groups[1].Value] = [double]::Parse($m.Groups[2].Value, [Globalization.CultureInfo]::InvariantCulture) }
        }
        $dir = Join-Path $wt 'build\test-progress'
        if (Test-Path $dir) { Get-ChildItem $dir -Filter *.txt | Sort-Object LastWriteTime | ForEach-Object { Read-Progress $_.FullName } | Where-Object { $_ -and $_.end -and -not $_.failed } |
            ForEach-Object { $_.classes | Where-Object { $_.state -eq 'done' } | ForEach-Object { $t[$_.name] = [Math]::Round($_.ms / 1000, 1) } } }
    }
    $inv = [Globalization.CultureInfo]::InvariantCulture
    $lines = @($t.Keys | Sort-Object | ForEach-Object { "$_`t" + $t[$_].ToString($inv) })
    [IO.File]::WriteAllText($TimesFile, ($lines -join "`n") + "`n", (New-Object Text.UTF8Encoding $false))
    "Saved the times of $($lines.Count) test classes to $TimesFile"
    return
}
try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch {}
if (-not $Watch) { Get-Report; return }
while ($true) {
    $r = Get-Report
    Clear-Host
    "Test runs, $(Get-Date -Format 'HH:mm:ss') (Ctrl+C stops this window, not the tests)"; ''
    $r
    Start-Sleep $Every
}
