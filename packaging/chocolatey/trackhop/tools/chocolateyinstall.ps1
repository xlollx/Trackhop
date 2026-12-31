# Installs Trackhop Desktop from its MSI on GitHub (release server-v<version>), checked against its
# SHA-256. The MSI is per user and needs no administrator; it replaces an older Trackhop in place.
$ErrorActionPreference = 'Stop'

$packageArgs = @{
  packageName    = $env:ChocolateyPackageName
  fileType       = 'msi'
  url64bit       = 'https://github.com/xlollx/Trackhop/releases/download/server-v0.5.1/Trackhop-Desktop-v0.5.1-windows.msi'
  checksum64     = 'e78a04dcd69713c5342b01794a8854d3a558a6a7b2c514adf312fa81936604c9'
  checksumType64 = 'sha256'
  softwareName   = 'Trackhop'
  silentArgs     = "/qn /norestart /l*v `"$($env:TEMP)\$($env:ChocolateyPackageName).$($env:ChocolateyPackageVersion).MsiInstall.log`""
  validExitCodes = @(0, 3010, 1641)
}

# A Trackhop running in the tray (it may start with the computer) holds its files: asked to quit
# first, so they are replaced now and not at the next restart, and stopped if it stays. Nothing running: nothing to do.
try {
  Invoke-WebRequest -UseBasicParsing -Method Post -Uri 'http://127.0.0.1:8642/quit' -Headers @{ Origin = 'http://127.0.0.1:8642' } -TimeoutSec 5 | Out-Null
} catch { }
. (Join-Path $PSScriptRoot 'stop-trackhop.ps1')
Stop-Trackhop -Root (Join-Path $env:LOCALAPPDATA 'Trackhop')

Install-ChocolateyPackage @packageArgs

# The command line (trackhop-cli.exe, next to Trackhop.exe) as `trackhop` on the PATH.
$cli = Join-Path $env:LOCALAPPDATA 'Trackhop\trackhop-cli.exe'
if (Test-Path $cli) { Install-BinFile -Name 'trackhop' -Path $cli }
