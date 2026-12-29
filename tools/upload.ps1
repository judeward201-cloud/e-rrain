<#
Uploads everything to GitHub: main plus every feat/* and check/* branch, then checks that it arrived.
Never force-pushes or deletes. If a branch was rewritten since its last upload, it goes up under a dated name.
Lists worktrees with uncommitted changes: those are NOT uploaded until someone commits them.

  .\tools\upload.ps1           upload
  .\tools\upload.ps1 -DryRun   only show what would happen

Exit code 0 = everything is on GitHub, 1 = something is missing (see the output).
#>
param([switch]$DryRun)
$ErrorActionPreference = 'Continue'
$env:GIT_TERMINAL_PROMPT = '0'
$problems = @()

git fetch --quiet origin
if ($LASTEXITCODE -ne 0) { Write-Output 'FAILED: cannot reach GitHub (network, Avast or sign-in).'; exit 1 }

$branches = @('main') + @(git for-each-ref '--format=%(refname:short)' refs/heads/feat refs/heads/check)
$uploaded = 0; $current = 0
foreach ($b in $branches) {
    $sha = git rev-parse "refs/heads/$b"
    $target = $b
    git show-ref --verify --quiet "refs/remotes/origin/$b"
    if ($LASTEXITCODE -eq 0) {
        if ((git rev-parse "refs/remotes/origin/$b") -eq $sha) { $current++; continue }
        git merge-base --is-ancestor "refs/remotes/origin/$b" $sha
        if ($LASTEXITCODE -ne 0) {
            if ($b -eq 'main') { $problems += 'main: GitHub has commits we do not. Merge origin/main into main, then run this again.'; continue }
            $target = "$b-$(Get-Date -Format yyyyMMdd)-$($sha.Substring(0, 7))"
        }
    }
    if ($DryRun) { Write-Output "would upload $b -> $target"; continue }
    git push --quiet origin "${sha}:refs/heads/$target"
    $remote = (git ls-remote origin "refs/heads/$target") -split '\s+' | Select-Object -First 1
    if ($remote -eq $sha) { $uploaded++; Write-Output "uploaded $b -> $target" } else { $problems += "${b}: push failed" }
}

foreach ($line in @(git worktree list --porcelain | Where-Object { $_ -like 'worktree *' })) {
    $path = $line.Substring(9)
    if (-not (Test-Path $path)) { continue }
    $changed = @(git -C $path status --porcelain).Count
    if ($changed -gt 0) { $problems += "${path}: $changed uncommitted file(s)" }
}

Write-Output "$uploaded uploaded, $current already up to date."
if ($problems.Count -gt 0) { Write-Output 'NOT FULLY UPLOADED:'; $problems | ForEach-Object { Write-Output "  $_" }; exit 1 }
if (-not $DryRun) { Write-Output 'Everything is on GitHub.' }
exit 0
