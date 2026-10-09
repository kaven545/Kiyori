[CmdletBinding()]
param(
    [string]$EnvironmentRoot = $(if ($env:KIYORI_ENVIRONMENT_ROOT) { $env:KIYORI_ENVIRONMENT_ROOT } else { 'D:\01_Environment' }),
    [ValidateSet('Shared', 'Android', 'Windows')][string]$Platform = 'Shared'
)

$ErrorActionPreference = 'Stop'
$repositoryRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$contract = Get-Content -LiteralPath (Join-Path $repositoryRoot 'toolchains.json') -Raw | ConvertFrom-Json
$policyPath = Join-Path $EnvironmentRoot 'Maintenance\EnvPolicy.psm1'
if (-not (Test-Path -LiteralPath $policyPath -PathType Leaf)) {
    throw "Managed environment policy not found: $policyPath"
}

# Shared homes/cache/proxy policy has one authority; only tool selection is project-specific.
Import-Module $policyPath -Force
$policy = Import-EnvPolicy -Root $EnvironmentRoot
Set-ProcessEnvFromPolicy -Policy $policy
$flutterRoot = Join-Path $EnvironmentRoot "Toolchains\Flutter\$($contract.flutter.version)\flutter"
$rustBin = Join-Path $EnvironmentRoot 'Toolchains\Rust\cargo\bin'
$frbBin = Join-Path $EnvironmentRoot "Tools\FlutterRustBridge\$($contract.flutterRustBridge.version)\bin"
$selectedDirectories = @((Join-Path $flutterRoot 'bin'), $rustBin, $frbBin)
$requiredFiles = @((Join-Path $flutterRoot 'bin\flutter.bat'), (Join-Path $rustBin 'rustup.exe'), (Join-Path $frbBin 'flutter_rust_bridge_codegen.exe'))
$cmakeRoot = Join-Path $EnvironmentRoot "Toolchains\CMake\$($contract.cmake.version)\cmake-$($contract.cmake.version)-windows-x86_64"
$env:KIYORI_CMAKE = Join-Path $cmakeRoot 'bin\cmake.exe'
$selectedDirectories += Join-Path $cmakeRoot 'bin'
$requiredFiles += $env:KIYORI_CMAKE

if ($Platform -eq 'Android') {
    $javaRoot = & (Join-Path $PSScriptRoot 'select_gradle_jdk.ps1') -EnvironmentRoot $EnvironmentRoot -ManagedOnly
    if ($LASTEXITCODE -ne 0 -or -not $javaRoot) { throw 'Pinned Android JDK selection failed.' }
    $commandLineBin = Join-Path $env:ANDROID_HOME "cmdline-tools\$($contract.android.commandLineTools)\bin"
    $nodeRoot = Join-Path $EnvironmentRoot "Toolchains\NodeJS\node-v$($contract.node.version)-win-x64"
    $goRoot = Join-Path $EnvironmentRoot "Toolchains\Go\go$($contract.go.version)\go"
    $selectedDirectories += @((Join-Path $javaRoot 'bin'), (Join-Path $cmakeRoot 'bin'), $commandLineBin, $nodeRoot, (Join-Path $goRoot 'bin'))
    $requiredFiles += @((Join-Path $javaRoot 'bin\java.exe'), (Join-Path $cmakeRoot 'bin\cmake.exe'), (Join-Path $commandLineBin 'sdkmanager.bat'), (Join-Path $nodeRoot 'node.exe'), (Join-Path $goRoot 'bin\go.exe'))
}
if ($Platform -eq 'Windows') {
    $vswhere = 'C:\Program Files (x86)\Microsoft Visual Studio\Installer\vswhere.exe'
    $installations = & $vswhere -products '*' -latest -requires Microsoft.VisualStudio.Workload.VCTools Microsoft.VisualStudio.Component.VC.Tools.x86.x64 Microsoft.VisualStudio.Component.VC.CMake.Project -format json | ConvertFrom-Json
    $selectedVs = @($installations)[0]
    if ($null -eq $selectedVs -or $selectedVs.catalog.productDisplayVersion -ne $contract.windows.visualStudioVersion -or $selectedVs.isPrerelease -or $selectedVs.channelId -ne $contract.windows.visualStudioChannel) {
        throw 'Pinned stable Windows C++ toolchain is not ready.'
    }
    Import-Module (Join-Path $selectedVs.installationPath 'Common7\Tools\Microsoft.VisualStudio.DevShell.dll')
    $sdkRoot = $contract.windows.sdkRoot
    if (-not (Test-Path -LiteralPath (Join-Path $sdkRoot "Include\$($contract.windows.sdkPlatformVersion)\um\Windows.h"))) {
        throw 'Pinned Windows SDK is missing.'
    }
    Enter-VsDevShell -VsInstallPath $selectedVs.installationPath -SkipAutomaticLocation -DevCmdArguments "-arch=x64 -host_arch=x64 -winsdk=$($contract.windows.sdkPlatformVersion)" | Out-Null
    $env:CMAKE_WINDOWS_KITS_10_DIR = $sdkRoot
    $msvcVersion = (Get-Content -LiteralPath (Join-Path $env:VSINSTALLDIR 'VC\Auxiliary\Build\Microsoft.VCToolsVersion.default.txt') -Raw).Trim()
    if ($msvcVersion -ne $contract.windows.msvcVersion -or $env:WindowsSDKVersion.TrimEnd('\') -ne $contract.windows.sdkPlatformVersion) { throw 'Selected compiler or Windows SDK differs from the pinned contract.' }
    $env:VCToolsInstallDir = Join-Path $env:VSINSTALLDIR "VC\Tools\MSVC\$msvcVersion"
    $msvcBin = Join-Path $env:VCToolsInstallDir 'bin\Hostx64\x64'
    $env:CARGO_TARGET_X86_64_PC_WINDOWS_MSVC_LINKER = Join-Path $msvcBin 'link.exe'
    $selectedDirectories += $msvcBin
    $requiredFiles += $env:CARGO_TARGET_X86_64_PC_WINDOWS_MSVC_LINKER
}
$ninjaRoot = Join-Path $EnvironmentRoot "Tools\Ninja\$($contract.ninja.version)"
$selectedDirectories += $ninjaRoot
$requiredFiles += Join-Path $ninjaRoot 'ninja.exe'
foreach ($required in $requiredFiles) {
    if (-not (Test-Path -LiteralPath $required -PathType Leaf)) { throw "Pinned tool is missing: $required" }
}

$env:FLUTTER_ROOT = $flutterRoot
$env:RUSTUP_TOOLCHAIN = $contract.rust.version
if ($Platform -eq 'Android') {
    $env:JAVA_HOME = $javaRoot
    $env:ANDROID_NDK_HOME = Join-Path $env:ANDROID_HOME "ndk\$($contract.android.ndk)"
    $env:GOROOT = $goRoot
}
$env:Path = Join-EnvPathList -Entries ($selectedDirectories + ($env:Path -split ';'))
Write-Host "Kiyori $Platform tools selected for this process: Flutter $($contract.flutter.version), Rust $($contract.rust.version)."
Write-Host 'No registry, global current junction, project data or device state changed.'
