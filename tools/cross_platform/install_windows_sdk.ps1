[CmdletBinding()]
param([switch]$Install)

$ErrorActionPreference = 'Stop'
$installer = 'D:\01_Environment\Installers\Kiyori-20261009\winsdksetup-10.0.28000.2957.exe'
$target = 'D:\Windows Kits\10'
# DesktopCPPx64 的依赖由微软安装器解析，只增加本轮 Windows x64 C++ 构建所需 SDK。
$logPath = Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) 'work\cross_platform\windows_sdk_install.log'
$arguments = @('/quiet', '/norestart', '/ceip', 'off', '/installpath', ('"' + $target + '"'), '/features', 'OptionId.DesktopCPPx64', '/log', ('"' + $logPath + '"'))
if (-not $Install) {
    [pscustomobject]@{installer=$installer;path=$target;arguments=$arguments;executesInstaller=$false;registration='Adds Windows SDK registration; retains older files and PATH'}
    return
}
if (Test-Path -LiteralPath (Join-Path $target 'Include\10.0.28000.0')) { throw 'This SDK platform already exists; inspect its servicing version before resuming.' }
if (-not (Test-Path -LiteralPath (Join-Path $target 'Include\10.0.26100.0'))) { throw 'Previously selected SDK root changed; inspect before installation.' }
if ((Get-FileHash -LiteralPath $installer -Algorithm SHA256).Hash -ne 'E8E264ACA8BC34ABDF592352BF09F986A85CDB96DB0EFBA405CA9E149181FE61') { throw 'Installer hash mismatch.' }
$signature = Get-AuthenticodeSignature -LiteralPath $installer
if ($signature.Status -ne 'Valid' -or $signature.SignerCertificate.Subject -notmatch 'Microsoft Corporation') { throw 'Installer signature invalid.' }
# 微软安装器强制复用既有 SDK 根目录；此修正位置须获得明确授权。旧 SDK 与 VS 不删除，系统不重启。
$setup = Start-Process -FilePath $installer -ArgumentList $arguments -WindowStyle Hidden -PassThru -Wait
[pscustomobject]@{exitCode=$setup.ExitCode;path=$target;rebootRequested=($setup.ExitCode -eq 3010)}
if ($setup.ExitCode -notin @(0,3010)) { throw "Windows SDK installation failed: $($setup.ExitCode)" }
