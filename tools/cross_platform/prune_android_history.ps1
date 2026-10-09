[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Manifest,
    [string]$Repository = (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)),
    [switch]$Apply
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repositoryPath = (Get-Item -LiteralPath $Repository).FullName
$historyPath = Join-Path $repositoryPath 'work\cross_platform'
$plan = Get-Content -LiteralPath $Manifest -Raw | ConvertFrom-Json
if ($plan.schemaVersion -ne 1 -or $plan.repository -ne $repositoryPath) {
    throw 'Retention manifest does not match this repository.'
}
$targets = @()
$seen = [System.Collections.Generic.HashSet[string]]::new([System.StringComparer]::OrdinalIgnoreCase)
foreach ($entry in $plan.entries) {
    # 只处理已逐文件审阅的历史 APK；不递归枚举或删除缓存、输入、导出目录及链接。
    if ($entry.path -notmatch '^work/cross_platform/[^/\\]+\.apk$' -or
        $entry.path.Contains('..') -or $entry.sha256 -notmatch '^[a-f0-9]{64}$' -or
        $entry.action -notin @('keep', 'delete') -or [string]::IsNullOrWhiteSpace($entry.reason)) {
        throw 'Invalid retention entry.'
    }
    $targetPath = [System.IO.Path]::GetFullPath((Join-Path $repositoryPath $entry.path))
    if ((Split-Path -Parent $targetPath) -ne $historyPath -or -not $seen.Add($targetPath)) {
        throw "Target is out of scope or duplicated: $targetPath"
    }
    foreach ($ancestor in @($repositoryPath, (Join-Path $repositoryPath 'work'), $historyPath)) {
        if ((Get-Item -LiteralPath $ancestor).Attributes -band [System.IO.FileAttributes]::ReparsePoint) {
            throw "Linked history directory is forbidden: $ancestor"
        }
    }
    if (-not (Test-Path -LiteralPath $targetPath)) {
        if ($entry.action -eq 'delete') { continue }
        throw "Protected baseline is missing: $targetPath"
    }
    $item = Get-Item -LiteralPath $targetPath
    if ($item.PSIsContainer -or ($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -or
        $item.Length -ne $entry.bytes -or (Get-FileHash -LiteralPath $targetPath -Algorithm SHA256).Hash.ToLowerInvariant() -ne $entry.sha256) {
        throw "Retention target changed or is linked: $targetPath"
    }
    $targets += [pscustomobject]@{ Path = $targetPath; Bytes = $item.Length; Action = $entry.action; Sha256 = $entry.sha256 }
}
# 完整预检后才执行任何删除；保护文件缺失/损坏时不能留下部分清理结果。
$removed = @()
foreach ($target in $targets) {
    if ($target.Action -eq 'delete' -and $Apply) {
        $item = Get-Item -LiteralPath $target.Path
        if (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -or
            $item.Length -ne $target.Bytes -or (Get-FileHash -LiteralPath $target.Path -Algorithm SHA256).Hash.ToLowerInvariant() -ne $target.Sha256) {
            throw "Retention target changed after preflight: $($target.Path)"
        }
        Remove-Item -LiteralPath $target.Path
        if (Test-Path -LiteralPath $target.Path) { throw "Deletion did not complete: $($target.Path)" }
        $removed += $target
    }
}
$deletedBytes = 0L
foreach ($target in $removed) { $deletedBytes += $target.Bytes }
[pscustomobject]@{
    Applied = [bool]$Apply
    RemovedCount = $removed.Count
    RemovedBytes = $deletedBytes
    Removed = $removed
    Present = $targets
} | ConvertTo-Json -Depth 5
