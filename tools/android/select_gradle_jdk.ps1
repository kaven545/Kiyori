[CmdletBinding()]
param(
    [string]$EnvironmentRoot = $(if ($env:KIYORI_ENVIRONMENT_ROOT) { $env:KIYORI_ENVIRONMENT_ROOT } else { 'D:\01_Environment' }),
    [switch]$ManagedOnly
)

$ErrorActionPreference = 'Stop'

function Test-PinnedJdk([string]$JavaRoot, [string]$Version) {
    if (-not $JavaRoot) { return $false }
    if (-not (Test-Path -LiteralPath (Join-Path $JavaRoot 'bin\java.exe') -PathType Leaf) -or
        -not (Test-Path -LiteralPath (Join-Path $JavaRoot 'bin\javac.exe') -PathType Leaf)) { return $false }

    # Java writes version properties to stderr; Windows PowerShell must not treat
    # that successful output as a terminating NativeCommandError.
    $ErrorActionPreference = 'Continue'
    $properties = & (Join-Path $JavaRoot 'bin\java.exe') -XshowSettings:properties -version 2>&1 | Out-String
    return $LASTEXITCODE -eq 0 -and $properties -match "(?m)^\s*java\.runtime\.version\s*=\s*$([regex]::Escape($Version))\s*$"
}

try {
    $repositoryRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
    $contract = Get-Content -LiteralPath (Join-Path $repositoryRoot 'toolchains.json') -Raw | ConvertFrom-Json
    $version = $contract.jdk.version
    if (-not $version -or -not $contract.jdk.directory) { throw 'Missing pinned JDK contract in toolchains.json.' }
    $currentJava = $env:JAVA_HOME
    if ($currentJava) { $currentJava = $currentJava.Trim('"') }
    if (-not $ManagedOnly -and (Test-PinnedJdk $currentJava $version)) {
        [System.IO.Path]::GetFullPath($currentJava)
        exit 0
    }

    $managedJava = Join-Path $EnvironmentRoot "Toolchains\Java\$($contract.jdk.directory)"
    if (-not (Test-PinnedJdk $managedJava $version)) {
        throw "Pinned JDK $version is missing or mismatched: $managedJava. Install the exact toolchain or set JAVA_HOME to JDK $version; ambient PATH is not used."
    }
    if (-not $ManagedOnly) { [Console]::Error.WriteLine("Kiyori Gradle: selected JDK $version from $managedJava") }
    # stdout is a single path consumed by gradlew.bat; diagnostics belong on stderr.
    [System.IO.Path]::GetFullPath($managedJava)
} catch {
    [Console]::Error.WriteLine("ERROR: $($_.Exception.Message)")
    exit 1
}
