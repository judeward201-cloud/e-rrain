<#
.SYNOPSIS
  Parallel, background in-game testing for E-rrain. Each tester (worktree) gets a numbered slot with its
  own dedicated server (fresh world per seed, no menus) and its own viewer client that never steals the
  mouse or keyboard focus.

.EXAMPLE
  .\tools\testenv\testenv.ps1 server -Seed 8675309     # (re)start this worktree's server on a fresh world
  .\tools\testenv\testenv.ps1 client                   # build + install the jar, open the viewer, join the server
  .\tools\testenv\testenv.ps1 status                   # every slot: owner, what runs, names and ports
  .\tools\testenv\testenv.ps1 log -Errors              # end of this slot's server log (-Pattern regex, -Lines n, -Client)
  .\tools\testenv\testenv.ps1 release                  # stop both and free the slot (always do this at the end)
  .\tools\testenv\testenv.ps1 client -UiControl -MaxFps 0 -JvmArgs '-Dfoo=1'
                                                       # viewer with menu/key control on, no FPS cap, extra JVM flags

  .\tools\testenv\testenv.ps1 server -Seed 1 -AllMods  # all of moddev's mods on the server; then also: client -AllMods

  Run it from inside the worktree under test (or pass -Worktree). Slot N gives:
    server  : MCPFabric client name "srvN"  (commands, blocks, teleport; run_command runs as the console)
    viewer  : MCPFabric client name "viewN" (screenshot, get_screen, look); Prism instance moddev-tN
    player  : TesterN (offline), port 25570+N
#>
param(
    [Parameter(Position = 0)][ValidateSet('server', 'client', 'stop', 'release', 'status', 'log', 'reset-client')]
    [string]$Command = 'status',
    [long]$Seed,
    [string]$LevelType = 'earth_terrain:earth',
    [string]$Worktree,
    [switch]$Keep,                 # server: keep the existing world instead of starting fresh
    [switch]$NoC2me,               # server: leave C2ME out (to rule it out as a cause)
    [switch]$NoDH,                 # server: leave Distant Horizons out
    [string[]]$ExtraMods,          # server: more mod jars for this run (full paths, e.g. Sable from one of the user's instances)
    [switch]$AllMods,              # server and client: load all of moddev's mods, the server without client-only ones (default: no content mods, see viewer_mods.py)
    [switch]$Server, [switch]$Client,  # stop: only one of the two (default both); log: which one (default server)
    [int]$Lines = 60,              # log: how many lines to print at most
    [string]$Pattern,              # log: only lines matching this regex
    [switch]$Errors,               # log: only warnings, errors and stack traces
    [string]$ServerMem = '4G',
    [int]$ClientMemMb = 5120,
    [int]$ViewDistance = 12,
    [int]$TimeoutSec = 300,
    [int]$MaxFps = 60,             # client: viewer FPS cap; 0 = unlimited (for FPS measurements)
    [string]$JvmArgs,              # client: extra JVM flags for the viewer (e.g. '-Dearth_terrain.foliageLog=true')
    [switch]$UiControl,            # client: MCPFabric UI + menu control on (click_widget, set_text_field, keys, menu screens)
    [switch]$DevTools,             # server/client: MCPFabric dev tools on (read_log, run_script)
    [switch]$Force                 # server: start even while unit tests run in this worktree
)
$ErrorActionPreference = 'Stop'
$SeedGiven = $PSBoundParameters.ContainsKey('Seed')

$MaxSlots   = if ($env:EARTH_TEST_SLOTS) { [int]$env:EARTH_TEST_SLOTS } else { 3 }
$Root       = Join-Path $env:LOCALAPPDATA 'earth-terrain-test'
$SlotDir    = Join-Path $Root 'slots'
$Instances  = Join-Path $env:APPDATA 'PrismLauncher\instances'
$BaseInst   = Join-Path $Instances 'moddev'
$PrismExe   = Join-Path $env:LOCALAPPDATA 'Programs\PrismLauncher\prismlauncher.exe'
$TestHome   = Join-Path $Root 'home'   # user.home of every test game (MCPFabric discovery: $TestHome.mcpfabric)
$Utf8       = New-Object System.Text.UTF8Encoding $false
New-Item -ItemType Directory -Force $SlotDir, $TestHome | Out-Null

function Write-Utf8($path, $text) { [IO.File]::WriteAllText($path, $text, $Utf8) }
function Info($msg) { Write-Host "[testenv] $msg" }

function Get-Worktree {
    if ($Worktree) { return (Resolve-Path $Worktree).Path }
    $top = (& git rev-parse --show-toplevel 2>$null)
    if (-not $top) { throw 'Run this inside a worktree of the mod, or pass -Worktree.' }
    return (Resolve-Path $top).Path
}

function Get-Ports($n) {
    [pscustomobject]@{
        Slot = $n; Game = 25570 + $n; ServerBridge = 25610 + $n; ClientBridge = 25620 + $n
        ServerName = "srv$n"; ViewName = "view$n"; Player = "Tester$n"; Instance = "moddev-t$n"
        ServerDir = Join-Path $Root "server$n"; InstDir = Join-Path $Instances "moddev-t$n"
    }
}

function Get-ListenPid($port) {
    $c = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($c) { return [int]$c.OwningProcess } else { return $null }
}

function Get-ServerPids($n) {
    $pids = @(Get-CimInstance Win32_Process -Filter "name='java.exe'" |
        Where-Object { $_.CommandLine -match "earth_terrain\.testSlot=$n(\s|$)" } | ForEach-Object { [int]$_.ProcessId })
    $p = Get-ListenPid (25570 + $n); if ($p) { $pids += $p }
    return @($pids | Sort-Object -Unique)
}

function Get-ClientPids($n) {
    $pids = @(Get-CimInstance Win32_Process -Filter "name='javaw.exe' or name='java.exe'" |
        Where-Object { $_.CommandLine -match "instances[\\/]moddev-t$n[\\/]" } | ForEach-Object { [int]$_.ProcessId })
    return @($pids | Sort-Object -Unique)
}

function Read-Slot($n) {
    $f = Join-Path $SlotDir "$n.json"
    if (Test-Path $f) { return (Get-Content $f -Raw | ConvertFrom-Json) } else { return $null }
}

# The slot this worktree owns, or the first free one. A slot is free when nothing of it runs and its
# owner is gone or idle for 30 minutes.
function Get-Slot([switch]$NoAcquire) {
    $wt = Get-Worktree
    for ($n = 1; $n -le $MaxSlots; $n++) {
        $s = Read-Slot $n
        if ($s -and $s.worktree -eq $wt) { (Get-Item (Join-Path $SlotDir "$n.json")).LastWriteTime = Get-Date; return $n }
    }
    if ($NoAcquire) { throw "This worktree ($wt) has no slot. Start one with: testenv.ps1 server -Seed <seed>" }
    for ($n = 1; $n -le $MaxSlots; $n++) {
        $f = Join-Path $SlotDir "$n.json"
        if (Test-Path $f) {
            $s = Read-Slot $n
            $idle = ((Get-Date) - (Get-Item $f).LastWriteTime).TotalMinutes -gt 30
            $running = (Get-ServerPids $n).Count -gt 0 -or (Get-ClientPids $n).Count -gt 0
            if ($running -or -not ($idle -or -not (Test-Path $s.worktree))) { continue }
            Remove-Item $f -Force
        }
        try {
            $fs = [IO.File]::Open($f, 'CreateNew', 'Write')
            $bytes = $Utf8.GetBytes((@{ worktree = $wt; acquired = (Get-Date).ToString('s') } | ConvertTo-Json))
            $fs.Write($bytes, 0, $bytes.Length); $fs.Close()
            Info "Took slot $n for $wt"
            return $n
        } catch [IO.IOException] { continue }
    }
    throw "All $MaxSlots test slots are busy (see: testenv.ps1 status). Wait for one, or raise EARTH_TEST_SLOTS."
}

function Stop-Pids($pids, $what) {
    foreach ($p in $pids) {
        Info "Stopping $what (pid $p)"
        & taskkill /T /F /PID $p 2>&1 | Out-Null
    }
    # taskkill returns before a big game is really gone; until then its port still listens and Remove-Discovery would keep
    # its file (G5.4.18). Up to 30 s for all of them together.
    if ($pids) { Wait-Process -Id $pids -Timeout 30 -ErrorAction SilentlyContinue }
}

# Removes the MCPFabric discovery files of a stopped game (by its bridge port). A file left behind counts as a running game
# again once Windows gives its pid to another program, and testgame then answers "unauthorized" with the old token (G5.4.11).
function Remove-Discovery($port) {
    foreach ($f in @(Get-ChildItem "$TestHome\.mcpfabric\bridges\*.json", "$TestHome\.mcpfabric\bridge.json" -ErrorAction SilentlyContinue)) {
        try { $b = Get-Content $f.FullName -Raw | ConvertFrom-Json } catch { continue }
        if ("$($b.url)" -notmatch ":$port$") { continue }
        if ((Get-ListenPid $port) -eq $b.pid) { Info "The game on bridge port $port still runs (pid $($b.pid)): kept $($f.Name)"; continue }
        Remove-Item -Force $f.FullName -ErrorAction SilentlyContinue
    }
}

function Stop-Server($n) { Stop-Pids (Get-ServerPids $n) "slot $n server"; Remove-Discovery (Get-Ports $n).ServerBridge }
function Stop-Viewer($n) { Stop-Pids (Get-ClientPids $n) "slot $n viewer"; Remove-Discovery (Get-Ports $n).ClientBridge }

function New-McpfabricConfig($template, $port, $name, $existing) {
    $cfg = Get-Content $template -Raw | ConvertFrom-Json
    $cfg.port = $port
    $cfg.instanceName = $name
    # Keep a slot's tokens across restarts: the testgame MCP server keeps one connection per address and only drops
    # it when nothing runs there, so a viewer restarted on the same port with a new token was rejected as "unauthorized".
    # Tokens live in $Root\tokens\<name>.json, outside the instance and server folders, so reset-client, a recreated
    # instance or a wiped config keep them too. Fall back to the existing config, then to new ones.
    $tokDir = Join-Path $Root 'tokens'; New-Item -ItemType Directory -Force $tokDir | Out-Null
    $tokFile = Join-Path $tokDir "$name.json"
    $old = $null
    if (Test-Path $tokFile) { try { $old = Get-Content $tokFile -Raw | ConvertFrom-Json } catch {} }
    if (-not ($old -and $old.token) -and $existing -and (Test-Path $existing)) { try { $old = Get-Content $existing -Raw | ConvertFrom-Json } catch {} }
    $cfg.token = if ($old -and $old.token) { $old.token } else { [guid]::NewGuid().ToString('N') }
    $cfg.readToken = if ($old -and $old.readToken) { $old.readToken } else { [guid]::NewGuid().ToString('N') }
    Write-Utf8 $tokFile (@{ token = $cfg.token; readToken = $cfg.readToken; port = $port } | ConvertTo-Json)
    $cfg.writeDiscoveryFile = $true
    $cfg.enableUiControl = [bool]$UiControl
    $cfg.enableMenuUiControl = [bool]$UiControl
    $cfg.enableDevTools = [bool]$DevTools
    return ($cfg | ConvertTo-Json -Depth 5)
}

function Get-OfflineUuid($name) {
    $h = [Security.Cryptography.MD5]::Create().ComputeHash([Text.Encoding]::UTF8.GetBytes("OfflinePlayer:$name"))
    $h[6] = ($h[6] -band 0x0f) -bor 0x30; $h[8] = ($h[8] -band 0x3f) -bor 0x80
    $x = -join ($h | ForEach-Object { $_.ToString('x2') })
    return "$($x.Substring(0,8))-$($x.Substring(8,4))-$($x.Substring(12,4))-$($x.Substring(16,4))-$($x.Substring(20))"
}

function Wait-LogLine($log, $pattern, $failPattern, $procIds, $timeout, $what) {
    $deadline = (Get-Date).AddSeconds($timeout)
    while ((Get-Date) -lt $deadline) {
        if (Test-Path $log) {
            $text = Get-Content $log -Raw -ErrorAction SilentlyContinue
            if ($text -match $pattern) { return }
            if ($failPattern -and $text -match $failPattern) { throw "$what failed: '$($Matches[0])'. Log: $log" }
        }
        if ($procIds -and -not (Get-Process -Id $procIds -ErrorAction SilentlyContinue)) { throw "$what exited. Log: $log" }
        Start-Sleep -Milliseconds 1000
    }
    throw "$what did not get ready in $timeout s. Log: $log"
}

# Slots 3 and up only start a game when the computer has room for it, so a third test can't starve the others
# (or the user's own programs). Counts free RAM and free commit (RAM + page file); leaves about 2 GB spare.
# Slots 1-2 get a lower bar (the game's own heap plus ~1 GB), so a viewer fails here with a clear message
# instead of dying silently in Prism.
function Assert-Memory($n, $needGb, $what, $minGb) {
    if ($n -lt 3) { $needGb = $minGb }
    # Polls up to 30 s: a game stopped a moment ago takes a while to hand its memory back.
    for ($t = 0; $t -lt 30; $t += 3) {
        $os = Get-CimInstance Win32_OperatingSystem
        $free = [math]::Round([math]::Min($os.FreePhysicalMemory, $os.FreeVirtualMemory) / 1MB, 1)
        if ($free -ge $needGb) { return }
        Start-Sleep -Seconds 3
    }
    if ($n -lt 3) { throw "Not enough memory for the slot $n ${what}: $free GB free, needs $needGb GB. Close a viewer (testenv.ps1 stop -Client) or wait for builds; a smaller -ClientMemMb also helps." }
    if ((Get-ServerPids $n).Count -eq 0) { Remove-Item (Join-Path $SlotDir "$n.json") -Force -ErrorAction SilentlyContinue }
    throw "Not enough memory for the slot $n ${what}: $free GB free, needs $needGb GB. Wait for slot 1 or 2, or for builds to finish."
}

# Runs gradle in the worktree, showing only lines that match $show. PowerShell 5.1 turns a program's stderr (javac's
# "uses a deprecated API" note) into an error record, which with 'Stop' ended the script: only the exit code counts.
function Invoke-Gradle($dir, [string[]]$gradleArgs, $show) {
    $ErrorActionPreference = 'Continue'
    Push-Location $dir
    try {
        & .\gradlew.bat @gradleArgs -q --console=plain 2>&1 | ForEach-Object { "$_" } | Where-Object { $_ -match $show } | ForEach-Object { Write-Host $_ }
        if ($LASTEXITCODE -ne 0) { throw 'Gradle failed (see above).' }
    } finally { Pop-Location }
}

function Start-TestServer {
    if (-not $script:SeedGiven -and -not $Keep) { throw 'server needs -Seed <number> (or -Keep).' }
    $wt = Get-Worktree
    if (-not $Force) {
        # build.gradle puts -Dearth_terrain.worktree=<dir> on every test worker: tests and a server in one worktree fight over build\.
        $tests = @(Get-CimInstance Win32_Process -Filter "name='java.exe'" | Where-Object { $_.CommandLine -and $_.CommandLine.Contains("earth_terrain.worktree=$wt") })
        if ($tests.Count) { throw "Unit tests (testAll?) are running in $wt (pid $($tests[0].ProcessId)). Wait for them, or pass -Force." }
    }
    $n = Get-Slot; $p = Get-Ports $n
    Stop-Server $n
    Assert-Memory $n 7 'server' ([math]::Ceiling([int]$ServerMem.TrimEnd('G','g') + 1))

    Info "Compiling $wt and writing the server launch script..."
    Invoke-Gradle $wt @('classes', 'createTestServerLaunchScript') 'error|FAIL|warning: \['
    $script = Join-Path $wt 'build\moddev\runTestServer.cmd'
    $javaLine = (Get-Content $script | Where-Object { $_ -match 'java(\.exe)?"?\s+@' } | Select-Object -First 1)
    if (-not $javaLine) { throw "No java command in $script" }
    $javaLine = $javaLine.Replace('%%%%', '%%')
    $ix = $javaLine.IndexOf(' @'); $exe = $javaLine.Substring(0, $ix).Trim('"'); $rest = $javaLine.Substring($ix + 1)
    $mainIdx = $rest.IndexOf(' net.neoforged.devlaunch.Main')
    $jargs = $rest.Substring(0, $mainIdx) + " -Xmx$ServerMem -Dearth_terrain.testSlot=$n -Duser.home=$TestHome" + $rest.Substring($mainIdx)

    $dir = $p.ServerDir
    New-Item -ItemType Directory -Force $dir, "$dir\mods", "$dir\config", "$dir\logs" | Out-Null
    if (-not $Keep) { Remove-Item -Recurse -Force "$dir\world" -ErrorAction SilentlyContinue }
    Remove-Item -Force "$dir\logs\latest.log" -ErrorAction SilentlyContinue
    Get-ChildItem "$dir\mods" -Filter *.jar | Remove-Item -Force
    $want = @('mcpfabric-*.jar'); if (-not $NoC2me) { $want += 'c2me-*.jar' }; if (-not $NoDH) { $want += 'DistantHorizons-*.jar' }
    if ($AllMods) {
        # Sodium and the like crash a dedicated server: viewer_mods.py --server finds them by what their own files say (G5.4.32).
        $json = & python (Join-Path $PSScriptRoot 'viewer_mods.py') "$BaseInst\minecraft\mods" --server
        if ($LASTEXITCODE -ne 0 -or -not $json) { throw 'viewer_mods.py failed (see above): server not started.' }
        $clientOnly = @(($json | ConvertFrom-Json).out.PSObject.Properties | ForEach-Object { $_.Name })
        if ($clientOnly.Count) { Info "Server without $($clientOnly.Count) client-only mods: $($clientOnly -join ', ')" }
        $skip = @('earth_terrain-*'); if ($NoC2me) { $skip += 'c2me-*' }; if ($NoDH) { $skip += 'DistantHorizons-*' }
        Get-ChildItem "$BaseInst\minecraft\mods" -File -Filter *.jar | Where-Object { $f = $_.Name; $clientOnly -notcontains $f -and -not ($skip | Where-Object { $f -like $_ }) } | Copy-Item -Destination "$dir\mods\"
    } else { foreach ($w in $want) { Copy-Item (Join-Path $BaseInst "minecraft\mods\$w") "$dir\mods\" } }
    foreach ($m in $ExtraMods) { Copy-Item -LiteralPath $m "$dir\mods\" }
    Write-Utf8 "$dir\config\mcpfabric.config.json" (New-McpfabricConfig (Join-Path $BaseInst 'minecraft\config\mcpfabric.config.json') $p.ServerBridge $p.ServerName "$dir\config\mcpfabric.config.json")
    if (-not $Keep) {
        Write-Utf8 "$dir\server.properties" (@(
            "level-seed=$Seed", "level-type=$($LevelType.Replace(':', '\:'))", 'level-name=world',
            "server-port=$($p.Game)", 'server-ip=127.0.0.1', 'online-mode=false', 'enforce-secure-profile=false',
            'gamemode=creative', 'force-gamemode=true', 'difficulty=peaceful', 'spawn-protection=0', 'allow-flight=true',
            "view-distance=$ViewDistance", 'simulation-distance=6', 'max-tick-time=-1', 'sync-chunk-writes=false',
            'enable-command-block=true', "motd=E-rrain test slot $n", 'max-players=4'
        ) -join "`n")
    }
    Write-Utf8 "$dir\ops.json" (ConvertTo-Json -InputObject @(@{ uuid = (Get-OfflineUuid $p.Player); name = $p.Player; level = 4; bypassesPlayerLimit = $true }))
    Write-Utf8 "$dir\eula.txt" "eula=true`n"

    # The viewer must load the same content mods as the server: remember which kind this server is.
    Write-Utf8 (Join-Path $SlotDir "$n.json") (@{ worktree = $wt; acquired = (Read-Slot $n).acquired; allMods = [bool]$AllMods } | ConvertTo-Json)

    Info "Starting slot $n server (seed $Seed, $LevelType, port $($p.Game))..."
    $proc = Start-Process -FilePath $exe -ArgumentList $jargs -WorkingDirectory $dir -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput "$dir\logs\console.log" -RedirectStandardError "$dir\logs\console.err.log"
    Wait-LogLine "$dir\logs\latest.log" 'Done \(\d' 'Failed to start|Exception in server tick loop|Encountered an unexpected exception|Crash report saved' @($proc.Id) $TimeoutSec 'Server'
    Info "Slot $n server ready."
    Show-Slot $n
}

# Brings a stopped viewer instance's mods in step with moddev (never writes there): copies jars that are missing or differ,
# removes jars moddev no longer has, leaves earth_terrain-*.jar alone, adds config files that are missing.
# Without -AllMods, content mods are left out (viewer_mods.py decides): the slot server lacks them and refuses such a viewer.
function Sync-ClientMods($src, $dst, $serverMods) {
    $jars = { param($d) @(Get-ChildItem -LiteralPath $d -File -ErrorAction SilentlyContinue | Where-Object { $_.Extension -eq '.jar' -and $_.Name -notlike 'earth_terrain-*' }) }
    $want = @(& $jars "$src\mods"); if (-not $want.Count) { Info "No mods found in ${src}: viewer mods left as they are."; return }
    $skipped = @()
    if (-not $AllMods) {
        $keep = @('mcpfabric-*.jar', 'c2me-*.jar', 'DistantHorizons-*.jar') + @(& $jars $serverMods | ForEach-Object { $_.Name })
        $json = & python (Join-Path $PSScriptRoot 'viewer_mods.py') "$src\mods" --keep @keep
        if ($LASTEXITCODE -ne 0 -or -not $json) { throw 'viewer_mods.py failed (see above): viewer mods left as they are.' }
        $names = @(($json | ConvertFrom-Json).keep)
        $skipped = @($want | Where-Object { $names -notcontains $_.Name })
        $want = @($want | Where-Object { $names -contains $_.Name })
    }
    New-Item -ItemType Directory -Force "$dst\mods" | Out-Null
    $have = @{}; foreach ($f in @(& $jars "$dst\mods")) { $have[$f.Name] = $f }
    $added = @(); $changed = @(); $removed = @(); $configs = 0
    foreach ($f in $want) {
        $old = $have[$f.Name]; $have.Remove($f.Name)
        if ($old -and $old.Length -eq $f.Length -and (Get-FileHash -LiteralPath $old.FullName).Hash -eq (Get-FileHash -LiteralPath $f.FullName).Hash) { continue }
        Copy-Item -LiteralPath $f.FullName -Destination "$dst\mods" -Force
        if ($old) { $changed += $f.Name } else { $added += $f.Name }
    }
    foreach ($f in $have.Values) { Remove-Item -LiteralPath $f.FullName -Force; $removed += $f.Name }
    $base = (Resolve-Path -LiteralPath $src).ProviderPath
    foreach ($f in @(Get-ChildItem -LiteralPath "$base\config" -Recurse -File -ErrorAction SilentlyContinue)) {
        $rel = $f.FullName.Substring($base.Length + 1)
        if ($rel -like 'config\xaero\*' -or (Test-Path -LiteralPath "$dst\$rel")) { continue }
        New-Item -ItemType Directory -Force (Split-Path "$dst\$rel") | Out-Null
        Copy-Item -LiteralPath $f.FullName -Destination "$dst\$rel"; $configs++
    }
    $what = @(foreach ($g in @('added', $added), @('updated', $changed), @('removed', $removed)) { if ($g[1].Count) { "$($g[0]) $($g[1].Count) ($($g[1] -join ', '))" } })
    if ($configs) { $what += "$configs missing config files copied" }
    if ($skipped.Count) { Info "Viewer without $($skipped.Count) content mods of moddev (-AllMods on server and client loads them)." }
    Info "Viewer mods against moddev: $(if ($what) { $what -join '; ' } else { 'already the same' })."
}

function Initialize-ClientInstance($p, [switch]$Fresh) {
    $dst = $p.InstDir
    # moddev's JVM flags + ours + -JvmArgs. A running Prism caches instance.cfg and writes it back on launch, so a
    # changed line in place never reaches the game: when flags or memory differ, the instance is recreated instead
    # (a new instance folder is read fresh).
    $jvm = ((Get-Content "$BaseInst\instance.cfg" | Where-Object { $_ -match '^JvmArgs=' }) -replace '^JvmArgs=', '').Trim('"')  # Prism quotes the value: our flags must go inside the quotes
    $jvmLine = 'JvmArgs="{0}"' -f "$jvm -Dearth_terrain.background=true -Duser.home=$($TestHome.Replace('\', '/')) $JvmArgs".Trim()
    if ((Test-Path "$dst\instance.cfg") -and (Get-ClientPids $p.Slot).Count -eq 0) {
        $cur = Get-Content "$dst\instance.cfg"
        if (-not ($cur -contains $jvmLine -and $cur -contains "MaxMemAlloc=$ClientMemMb")) { Info "JVM flags or memory changed: recreating $($p.Instance)."; $Fresh = $true }
    }
    if ($Fresh -and (Get-ClientPids $p.Slot).Count -eq 0) { Remove-Item -Recurse -Force $dst -ErrorAction SilentlyContinue }
    if (-not (Test-Path $dst)) {
        # Built in a staging folder and moved in whole: a running Prism scans a new instance folder once,
        # the moment it appears, and ignores it for good if instance.cfg is not there yet.
        Info "Creating Prism instance $($p.Instance) from moddev (memory $ClientMemMb MB)..."
        $stage = Join-Path $Root "staging\$($p.Instance)"
        Remove-Item -Recurse -Force $stage -ErrorAction SilentlyContinue
        New-Item -ItemType Directory -Force "$stage\minecraft" | Out-Null
        Get-ChildItem $BaseInst | Where-Object { $_.Name -ne 'minecraft' -and $_.Name -notlike '*.bak*' } | Copy-Item -Destination $stage -Recurse -Force
        foreach ($d in 'config', 'resourcepacks', 'shaderpacks', 'defaultconfigs') {
            $s = Join-Path $BaseInst "minecraft\$d"; if (Test-Path $s) { Copy-Item $s "$stage\minecraft\" -Recurse -Force }
        }
        Copy-Item "$BaseInst\minecraft\options.txt" "$stage\minecraft\" -Force
        Remove-Item -Recurse -Force "$stage\minecraft\config\xaero" -ErrorAction SilentlyContinue
        $cfg = Get-Content "$stage\instance.cfg" | Where-Object { $_ -notmatch '^(name|uuid|MaxMemAlloc|MinMemAlloc|JvmArgs|OverrideWindow|LaunchMaximized|MinecraftWinWidth|MinecraftWinHeight|lastLaunchTime|totalTimePlayed|lastTimePlayed|LowMemWarning)=' }
        # Own user.home: MCPFabric writes its discovery files there, so test games never take over ~/.mcpfabric.
        # Forward slashes: Prism reads backslashes in instance.cfg as escapes (C:\Users became C:sers).
        $extra = @("name=$($p.Instance)", "MaxMemAlloc=$ClientMemMb", 'MinMemAlloc=1024',
            $jvmLine,
            'OverrideWindow=true', 'LaunchMaximized=false', 'MinecraftWinWidth=1280', 'MinecraftWinHeight=720', 'LowMemWarning=false')
        $i = [array]::IndexOf($cfg, '[General]')
        $cfg = $cfg[0..$i] + $extra + $cfg[($i + 1)..($cfg.Count - 1)]
        Write-Utf8 "$stage\instance.cfg" (($cfg -join "`r`n") + "`r`n")
        Sync-ClientMods "$BaseInst\minecraft" "$stage\minecraft" "$($p.ServerDir)\mods"
        Move-Item $stage $dst
    } elseif ((Get-ClientPids $p.Slot).Count -eq 0) { Sync-ClientMods "$BaseInst\minecraft" "$dst\minecraft" "$($p.ServerDir)\mods" }
    # Game settings rewritten on every start, so a stale or hand-edited instance is put right.

    $opts = Get-Content "$dst\minecraft\options.txt" | Where-Object { $_ -notmatch '^(pauseOnLostFocus|fullscreen|maxFps|skipMultiplayerWarning|joinedFirstServer|onboardAccessibility|tutorialStep|soundCategory_master):' }
    $fps = if ($MaxFps -le 0) { 260 } else { $MaxFps }   # 260 = "Unlimited" in vanilla
    $opts = @($opts | Where-Object { $_ -notmatch '^enableVsync:' }) + "enableVsync:$(if ($MaxFps -le 0) { 'false' } else { 'true' })"
    $opts += 'pauseOnLostFocus:false', 'fullscreen:false', "maxFps:$fps", 'skipMultiplayerWarning:true', 'joinedFirstServer:true', 'onboardAccessibility:false', 'tutorialStep:none', 'soundCategory_master:0.0'  # always muted (user, 2026-12-21)
    Write-Utf8 "$dst\minecraft\options.txt" (($opts -join "`n") + "`n")
    # No FML early loading window: it opens before the mod can hand focus back.
    $fml = "$dst\minecraft\config\fml.toml"
    if (Test-Path $fml) { Write-Utf8 $fml ((Get-Content $fml -Raw) -replace 'earlyWindowControl\s*=\s*true', 'earlyWindowControl = false') }
    Write-Utf8 "$dst\minecraft\config\mcpfabric.config.json" (New-McpfabricConfig "$BaseInst\minecraft\config\mcpfabric.config.json" $p.ClientBridge $p.ViewName "$dst\minecraft\config\mcpfabric.config.json")
}

function Start-TestClient {
    $wt = Get-Worktree; $n = Get-Slot -NoAcquire; $p = Get-Ports $n
    if (-not (Get-ListenPid $p.Game)) { throw "Slot $n has no running server. Start it first: testenv.ps1 server -Seed <seed>" }
    if ([bool]$AllMods -ne [bool](Read-Slot $n).allMods) {
        throw "The viewer can't join: the slot $n server runs $(if ($AllMods) { 'without' } else { 'with' }) -AllMods. Use -AllMods on both 'server' and 'client', or on neither."
    }
    Stop-Viewer $n
    Start-Sleep -Seconds 1
    Assert-Memory $n 10 'viewer' ([math]::Ceiling($ClientMemMb / 1024 + 1))
    Initialize-ClientInstance $p
    Info "Building the jar and installing it into $($p.Instance)..."
    Invoke-Gradle $wt @('installToPrism', "-PprismModsDir=$($p.InstDir)\minecraft\mods", '-PforceInstall') 'error|FAIL'

    $log = Join-Path $p.ServerDir 'logs\latest.log'
    $before = if (Test-Path $log) { (Get-Content $log).Count } else { 0 }
    Info "Opening the viewer $($p.Instance) as $($p.Player), joining 127.0.0.1:$($p.Game) (it stays in the background)..."
    Start-Process -FilePath $PrismExe -ArgumentList '--launch', $p.Instance, '--server', "127.0.0.1:$($p.Game)", '--offline', $p.Player | Out-Null
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $new = if (Test-Path $log) { Get-Content $log | Select-Object -Skip $before } else { @() }
        if ($new -match "$($p.Player) joined the game") {
            Start-Sleep -Seconds 1
            $mine = Get-ChildItem "$TestHome\.mcpfabric\bridges\*.json" -ErrorAction SilentlyContinue |
                Where-Object { (Get-Content $_.FullName -Raw) -match "`"name`":`"$($p.ViewName)`"" }
            if (-not $mine) {
                Stop-Viewer $n
                throw "The viewer's MCPFabric bridge is not in $TestHome\.mcpfabric: stopped it so it cannot take over the user's game connection. Check JvmArgs in $($p.InstDir)\instance.cfg (testenv.ps1 reset-client recreates the instance)."
            }
            Info "Viewer joined."; Show-Slot $n; return
        }
        if ($new -match "$($p.Player) lost connection: (.*)") { throw "Viewer was refused: $($Matches[1])" }
        Start-Sleep -Seconds 2
    }
    throw "Viewer did not join in $TimeoutSec s. Client log: $($p.InstDir)\minecraft\logs\latest.log"
}

function Show-Slot($n) {
    $p = Get-Ports $n; $s = Read-Slot $n
    $srv = (Get-ServerPids $n).Count -gt 0; $cli = (Get-ClientPids $n).Count -gt 0
    [pscustomobject]@{
        Slot = $n; Owner = if ($s) { $s.worktree } else { '(free)' }
        Server = if ($srv) { "running  client=`"$($p.ServerName)`" port $($p.Game)" } else { 'stopped' }
        Viewer = if ($cli) { "running  client=`"$($p.ViewName)`" player $($p.Player)" } else { 'stopped' }
        ServerLog = "$($p.ServerDir)\logs\latest.log"
    } | Format-List | Out-String | Write-Host
}

# MCPFabric's read_log and read_crash_report need its dev tools, which stay off in the test games: read the files here.
function Show-Log($n) {
    $p = Get-Ports $n
    $dir = if ($Client) { "$($p.InstDir)\minecraft" } else { $p.ServerDir }
    $log = "$dir\logs\latest.log"
    if (-not (Test-Path $log)) { throw "No log yet: $log" }
    $text = @(Get-Content $log -Encoding UTF8)
    if ($Errors) { $text = @($text | Where-Object { $_ -match '/(WARN|ERROR|FATAL)\]|^\s+at |^Caused by|Exception|^\s+\.\.\. \d+ more' }) }
    if ($Pattern) { $text = @($text | Where-Object { $_ -match $Pattern }) }
    Info "$log ($($text.Count) matching lines, last $([Math]::Min($Lines, $text.Count)) shown)"
    $text | Select-Object -Last $Lines
    $crash = Get-ChildItem "$dir\crash-reports\*.txt" -ErrorAction SilentlyContinue | Sort-Object LastWriteTime | Select-Object -Last 1
    if ($crash) { Info "Newest crash report ($($crash.LastWriteTime.ToString('s'))): $($crash.FullName)" }
}

switch ($Command) {
    'log' { Show-Log (Get-Slot -NoAcquire) }
    'server' { Start-TestServer }
    'client' { Start-TestClient }
    'reset-client' { $n = Get-Slot -NoAcquire; Initialize-ClientInstance (Get-Ports $n) -Fresh; Info "Instance moddev-t$n recreated." }
    'stop' {
        $n = Get-Slot -NoAcquire
        $both = -not ($Server -or $Client)
        if ($Client -or $both) { Stop-Viewer $n }
        if ($Server -or $both) { Stop-Server $n }
    }
    'release' {
        $n = Get-Slot -NoAcquire
        Stop-Viewer $n; Stop-Server $n
        Remove-Item -Force (Join-Path $SlotDir "$n.json"); Info "Slot $n is free."
    }
    'status' { for ($n = 1; $n -le $MaxSlots; $n++) { Show-Slot $n } }
}
