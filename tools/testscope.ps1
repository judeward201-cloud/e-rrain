<#
.SYNOPSIS
  Says which tests a branch needs, from the files it changed (git diff <Base>...HEAD plus uncommitted changes).

.EXAMPLE
  .\tools\testscope.ps1             # this worktree's branch against main
  .\tools\testscope.ps1 -Base 53ac2ea^ -Head 6213a24

  Prints one line per scope, then the commands. tools\check.ps1 runs them for you (check.ps1 -Scope auto).
  Returns the scope names (core, chunk, weather, weather-game, client, data, build) when called with -PassThru.
#>
param(
    [string]$Base = 'main',
    [string]$Head = 'HEAD',
    [switch]$PassThru
)
$ErrorActionPreference = 'Stop'

# What each scope runs. Unit = gradle task; Tool = headless check; Game = what to do in a test slot.
$Scopes = [ordered]@{
    'core'         = @{ Unit = 'test';        Tool = 'runGenTool (only the touched layers: --layers ... --crop ... --maxPx 512)'; Game = 'none, unless the hand-off says the terrain looks different' }
    'chunk'        = @{ Unit = 'testChunk';   Tool = 'runRiverScan (all areas in one call)'; Game = 'server only: get_blocks_region / locate / read_log at the plan''s points; screenshots only if the plan asks' }
    'weather'      = @{ Unit = 'testWeather'; Tool = 'runWeatherTool'; Game = 'none' }
    'weather-game' = @{ Unit = 'testWeather'; Tool = ''; Game = 'server + viewer: blocks, instruments, client weather' }
    'client'       = @{ Unit = '';            Tool = ''; Game = 'viewer: look at the new model/texture/rendering up close (few screenshots)' }
    'data'         = @{ Unit = '';            Tool = ''; Game = 'server: worldgen data loads (read_log), locate biome / feature' }
    'build'        = @{ Unit = 'testAll';     Tool = ''; Game = 'server starts and a chunk generates (read_log)' }
}

function Get-Scope([string]$p) {
    $p = $p -replace '\\', '/'
    switch -Regex ($p) {
        '^src/(main|test)/java/com/earthterrain/gen/(core|region)/' { return 'core' }
        '^src/(main|test)/java/com/earthterrain/gen/chunk/'         { return 'chunk' }
        '^src/(main|test)/java/com/earthterrain/weather/core/'      { return 'weather' }
        '^src/(main|test)/java/com/earthterrain/weather/'           { return 'weather-game' }
        '^src/main/java/com/earthterrain/client/'                   { return 'client' }
        '^src/main/resources/assets/'                               { return 'client' }
        '^tools/textures/'                                          { return 'client' }
        '^src/main/resources/data/'                                 { return 'data' }
        '^src/main/(java|resources|templates)/'                     { return 'build' }
        '^(build\.gradle|settings\.gradle|gradle\.properties|gradle/)' { return 'build' }
        default                                                     { return $null }  # docs, vault, agents, tools: no tests
    }
}

$ErrorActionPreference = 'Continue'   # git prints CRLF warnings on stderr
$files = @(git -c core.safecrlf=false diff --name-only "$Base...$Head" 2>$null)
if ($Head -eq 'HEAD') {   # uncommitted work counts too
    $files += @(git -c core.safecrlf=false diff --name-only HEAD 2>$null) + @(git ls-files --others --exclude-standard 2>$null)
}
$files = @($files | Where-Object { $_ } | Sort-Object -Unique)
$found = [ordered]@{}
foreach ($f in $files) {
    $s = Get-Scope $f
    if ($s) { if (-not $found.Contains($s)) { $found[$s] = @() }; $found[$s] += $f }
}

if ($PassThru) { return @($found.Keys) }

"$($files.Count) changed files against $Base."
if ($found.Count -eq 0) { "No code changed: no tests needed (docs/vault/tools only)."; return }
foreach ($s in $found.Keys) {
    $d = $Scopes[$s]
    "[$s] $($found[$s].Count) files, e.g. $(($found[$s] | Select-Object -First 3) -join ', ')"
    if ($d.Unit) { "    unit:  python tools\testq.py test $($d.Unit)" }
    if ($d.Tool) { "    tool:  $($d.Tool)" }
    "    game:  $($d.Game)"
}
"Run it: .\tools\check.ps1 -Scope auto"

# Before the merge (CLAUDE.md, "Tests before a merge"): everything, or only the one area this change is in.
$areaOf = @{ core = 'terrain'; chunk = 'terrain'; weather = 'weather'; 'weather-game' = 'weather'; client = 'client'; data = 'data'; build = 'build' }
$areas = @($found.Keys | ForEach-Object { $areaOf[$_] } | Sort-Object -Unique)
$why = $null
if ($areas -contains 'terrain') { $why = 'terrain, once per batch' }
elseif ($areas -contains 'build') { $why = 'build files or other main code' }
elseif ($areas.Count -gt 1) { $why = "several areas: $($areas -join ', ')" }
else {
    foreach ($f in $files) {   # weather code that the terrain uses
        if ($f -notmatch '^src/main/java/(com/earthterrain/weather/.+)\.java$') { continue }
        $class = $Matches[1] -replace '/', '.'
        $users = @(git grep -lF "import $class;" -- src/main/java/com/earthterrain/gen src/test/java/com/earthterrain/gen)
        if ($users.Count) { $why = "$($class.Split('.')[-1]) is used by the terrain code"; break }
    }
}
if ($why) { "Before the merge: python tools\testq.py test testAll   ($why)" }
elseif ($areas[0] -eq 'weather') { 'Before the merge: python tools\testq.py test test testWeather   (one area; testAll if you are not sure)' }
elseif ($files -match '^src/.*\.java$' -or $areas[0] -eq 'data') { 'Before the merge: python tools\testq.py test test   (one area; testAll if you are not sure)' }
else { 'Before the merge: no unit tests (only textures or models)' }
