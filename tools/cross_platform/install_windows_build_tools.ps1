[CmdletBinding()]
param([switch]$Install)

$ErrorActionPreference = 'Stop'
$bootstrap = 'D:\01_Environment\Installers\Kiyori-20261009\vs_BuildTools-18.10.3.exe'
$target = 'D:\01_Environment\Microsoft Visual Studio\18\BuildTools-18.10.3'
$arguments = @('--quiet', '--wait', '--norestart', '--installPath', ('"' + $target + '"'),
    '--add', 'Microsoft.VisualStudio.Workload.VCTools', '--includeRecommended')
if (-not $Install) {
    [pscustomobject]@{ installer = $bootstrap; path = $target; arguments = $arguments; executesInstaller = $false }
    return
}
if (Test-Path -LiteralPath $target) { throw 'Target already exists; inspect it before resuming installation.' }
if (-not (Test-Path -LiteralPath $bootstrap -PathType Leaf)) { throw 'Verified installer is missing.' }
if ((Get-FileHash -LiteralPath $bootstrap -Algorithm SHA256).Hash -ne '283d526008bf3ac56ec2c6aeb3102b8ca68b9af75643c8f5d0ee58060a1886bb') {
    throw 'Installer hash mismatch.'
}
$signature = Get-AuthenticodeSignature -LiteralPath $bootstrap
if ($signature.Status -ne 'Valid' -or $signature.SignerCertificate.Subject -notmatch 'Microsoft Corporation') {
    throw 'Installer signature invalid.'
}
# 用户已授权此旁装；当前执行平台拦截了安装器。此入口供用户本机显式运行，不由 Agent 换路线重试。
$setup = Start-Process -FilePath $bootstrap -ArgumentList $arguments -WindowStyle Hidden -PassThru -Wait
[pscustomobject]@{ exitCode = $setup.ExitCode; path = $target; rebootRequested = ($setup.ExitCode -eq 3010) }
if ($setup.ExitCode -notin @(0, 3010)) { throw "Build Tools installation failed: $($setup.ExitCode)" }
