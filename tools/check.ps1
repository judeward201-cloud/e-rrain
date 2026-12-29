<#
.SYNOPSIS
  Runs the headless checks for one or more scopes in one call and prints a short summary.
  Everything runs through the PC's shared queue (tools\testq.py): it waits its turn by itself, never start a second one for that.
  Full output goes to build\check\<step>.log; read a log only when its step failed.

.EXAMPLE
  .\tools\check.ps1 -Scope auto                       # scopes from tools\testscope.ps1 (this branch vs main)
  .\tools\check.ps1 -Scope core -Seed 42 -Layers height,flow -Crop 0,0,4000,4000
  .\tools\check.ps1 -Scope chunk -Seed 8675309 -Areas '100,200,300,400,bend','-500,0,-300,200,mouth'
  powershell -File tools\check.ps1 -Scope chunk -Areas ";-500,0,-300,200,mouth;100,200,300,400,bend"   # from Bash
  .\tools\check.ps1 -Scope all                        # testAll: every unit test

  Scopes: core, chunk, weather, weather-game, client, data, build, all, auto.
  -NoTools runs only the unit tests. -Rx/-Rz pick the GenTool region.
  RiverScan runs for -Areas with the chunk or core scope, without G1.9.7 small relief (-Relief scans with it), on regions
  kept between runs (new ones whenever region code or flags change; SCAN_REGIONS=fresh for fresh ones). The standard areas: tools\riverscan.py.
#>
param(
    [string[]]$Scope = @('auto'),
    [string]$Seed = '8675309',
    [string[]]$Layers = @(),
    [string[]]$Crop = @(),
    [int]$MaxPx = 512,
    [int]$Rx = 0,
    [int]$Rz = 0,
    [string[]]$Areas = @(),
    [int]$Days = 2,
    [string]$Base = 'main',
    [switch]$NoTools,
    [switch]$Relief
)
$ErrorActionPreference = 'Continue'
# One string may hold several areas. Started with "powershell -File", a list arrives as one string anyway, and an area
# that starts with a minus must not come first there (it is read as a parameter): put a ';' before it.
$Areas = @(($Areas -join ';') -split "[;\s]+" | ForEach-Object { $_.Trim("'", '"', ',') } | Where-Object { $_ })
$root = (git rev-parse --show-toplevel) -replace '/', '\'
Set-Location $root
$logDir = Join-Path $root 'build\check'
New-Item -ItemType Directory -Force $logDir | Out-Null
$queue = Join-Path $PSScriptRoot 'testq.py'

$scopes = @()
foreach ($s in $Scope) { $scopes += ($s -split ',') }
if ($scopes -contains 'auto') {
    $scopes = @(& (Join-Path $PSScriptRoot 'testscope.ps1') -Base $Base -PassThru)
    if ($scopes.Count -eq 0) { "No code changed against ${Base}: nothing to check."; exit 0 }
    "Scopes from the diff: $($scopes -join ', ')"
}

$unitFor = @{ core = 'test'; chunk = 'testChunk'; weather = 'testWeather'; 'weather-game' = 'testWeather'; build = 'testAll'; all = 'testAll' }
$tasks = @($scopes | ForEach-Object { $unitFor[$_] } | Where-Object { $_ } | Sort-Object -Unique)
if ($tasks -contains 'testAll') { $tasks = @('testAll') }
$failed = $false

# A step is one job in the queue. A tool's own output goes to <name>.log, what the queue says about it to <name>.queue.log.
function Invoke-Step([string]$name, [string[]]$jobArgs) {
    $log = Join-Path $logDir "$name.log"
    $said = $log
    if ($jobArgs[0] -eq 'tool') { $said = Join-Path $logDir "$name.queue.log"; $jobArgs += @('--log', $log); Remove-Item $log -ErrorAction SilentlyContinue }
    $t = [Diagnostics.Stopwatch]::StartNew()
    & python $queue @jobArgs *> $said
    $code = $LASTEXITCODE
    if (-not (Test-Path $log)) { Copy-Item $said $log }   # it never started: the queue says why
    if ($code -ge 2 -or $code -lt 0) { Get-Content $said | Select-String -Pattern 'RESULT|testq:|error:' | Select-Object -First 10 | ForEach-Object { "    $($_.Line.Trim())" } | Out-Host }
    [pscustomobject]@{ Ok = ($code -eq 0); Log = $log; Secs = [int]$t.Elapsed.TotalSeconds }
}

# 1. Unit tests: one job for all scoped tasks.
if ($tasks.Count -gt 0) {
    $began = Get-Date
    $r = Invoke-Step 'unit' (@('test') + $tasks)
    $pass = 0; $fail = @()
    foreach ($task in $tasks) {
        Get-ChildItem (Join-Path $root "build\test-results\$task\*.xml") -ErrorAction SilentlyContinue | Where-Object { $_.LastWriteTime -gt $began } | ForEach-Object {   # not those of an earlier run
            $x = [xml](Get-Content $_.FullName -Raw)
            foreach ($tc in $x.testsuite.testcase) {
                if ($tc.failure -or $tc.error) {
                    $msg = if ($tc.failure) { $tc.failure.message } else { $tc.error.message }
                    $fail += "  FAIL $($tc.classname.Split('.')[-1]).$($tc.name): $(($msg -split "`n")[0])"
                } else { $pass++ }
            }
        }
    }
    "UNIT $($tasks -join ' ') : $pass passed, $($fail.Count) failed ($($r.Secs) s)"
    $fail | Select-Object -First 15
    if (-not $r.Ok) {
        $failed = $true
        if ($fail.Count -eq 0) { "  the tests did not run or did not end well, see $($r.Log)" }
    }
}

# 2. Headless tools, one call each, summary lines only.
if (-not $NoTools) {
    if ($scopes -contains 'core') {
        $out = "build/check/maps"
        $a = "--seed $Seed --out $out --rx $Rx --rz $Rz --maxPx $MaxPx"
        if ($Layers) { $a += " --layers " + ($Layers -join ',') } else { $a += " --layers height,flow,biomes" }
        if ($Crop) { $a += " --crop " + ($Crop -join ',') }
        $r = Invoke-Step 'gentool' @('tool', 'runGenTool', "--args=$a")
        "GENTOOL seed $Seed region ($Rx,$Rz): $(if ($r.Ok) { 'ok' } else { 'FAILED' }) ($($r.Secs) s)"
        Get-Content $r.Log | Select-String -Pattern '^(seed |land |sources |determinism|region file|seam |wrote |unknown layer|crop )' | ForEach-Object { "  $($_.Line)" }
        if (-not $r.Ok) { $failed = $true }
    }
    $scan = ($scopes -contains 'chunk') -or (($scopes -contains 'core') -and $Areas.Count -gt 0)
    if ($Areas.Count -gt 0 -and -not $scan) { "RIVERSCAN not run: -Areas given, but the scopes ($($scopes -join ', ')) have neither chunk nor core." }
    elseif ($scan -and $Areas.Count -eq 0) { "RIVERSCAN skipped: pass -Areas 'x0,z0,x1,z1,name',... from the test plan (all in one call), or run tools\riverscan.py for the standard areas." }
    elseif ($scan) {
        $regions = if ($env:SCAN_REGIONS) { $env:SCAN_REGIONS } else { Join-Path $env:LOCALAPPDATA 'earth-terrain-test\region-cache' }
        $a = "--seed $Seed --out build/check/scan"
        if ($regions -ne 'fresh') { $a += " --regions " + (($regions -replace '\\', '/') + "/$Seed") }
        if (-not $Relief) { $a += " --norelief" }
        $a += " " + ($Areas -join ' ')
        $r = Invoke-Step 'riverscan' @('tool', 'runRiverScan', "--args=$a")
        "RIVERSCAN seed $Seed, $($Areas.Count) areas$(if (-not $Relief) { ', no small relief' }): $(if ($r.Ok) { 'ok' } else { 'FAILED' }) ($($r.Secs) s)"
        Get-Content $r.Log | Select-String -Pattern '^RiverScan error' | ForEach-Object { "  $($_.Line)" }
        Get-Content $r.Log | Where-Object { $_ -notmatch '^(RiverScan error|> Task|\*\*\*| REUSE|Total runtime|BUILD|\d+ actionable|$)' -and $_ -notmatch 'Configuration cache|deprecat|Calculating task graph|Incubating|For more on this|Deprecated Gradle|--warning-mode' } | Select-Object -Last 25 | ForEach-Object { "  $_" }
        if (-not $r.Ok) { $failed = $true }
    }
    if ($scopes -contains 'weather') {
        $a = "--seed $Seed --days $Days --out build/check/weather"
        $r = Invoke-Step 'weathertool' @('tool', 'runWeatherTool', "--args=$a")
        "WEATHERTOOL seed $Seed, $Days days: $(if ($r.Ok) { 'ok' } else { 'FAILED' }) ($($r.Secs) s)"
        Get-Content $r.Log | Select-String -Pattern '^(day |Climate loaded|Step:)' | ForEach-Object { "  $($_.Line)" }
        if (-not $r.Ok) { $failed = $true }
    }
}

$game = @{ chunk = 'server: blocks/biomes/log at the plan''s points'; 'weather-game' = 'server + viewer'; client = 'viewer: look at models/textures'; data = 'server: data loads, locate'; build = 'server starts, read_log' }
$needGame = @($scopes | Where-Object { $game[$_] } | ForEach-Object { "$_ -> $($game[$_])" })
if ($needGame.Count) { "IN GAME still needed: $($needGame -join '; ')" } else { "IN GAME: not needed for these scopes." }
"Logs: $logDir"
if ($failed) { "RESULT: FAILED"; exit 1 } else { "RESULT: ok"; exit 0 }
