# Deletes Trackhop Desktop's data on Windows: syncs, sign-ins, settings, files, log (%APPDATA%\Trackhop).
# Quit Trackhop first. It touches that ONE folder (printed before it asks) and the "start with the
# computer" entry, and wants the word DELETE typed. The program is removed the usual way (Settings >
# Apps > Trackhop > Uninstall, or choco uninstall trackhop): docs/guide/desktop.md, "Remove it".
#   powershell -ExecutionPolicy Bypass -File remove-trackhop-data.ps1            # asks, then deletes
#   powershell -ExecutionPolicy Bypass -File remove-trackhop-data.ps1 -DryRun    # only says what it would delete
param([switch]$DryRun)
$ErrorActionPreference = 'Stop'

if ($env:SONGPORT_DATA) { Write-Host "SONGPORT_DATA is set ($env:SONGPORT_DATA): delete that folder by hand."; exit 1 }
if (-not $env:APPDATA) { Write-Error 'APPDATA is not set: nothing deleted.'; exit 1 }
$dir = Join-Path $env:APPDATA 'Trackhop'
if (-not (Test-Path -LiteralPath $dir -PathType Container)) { Write-Host "Nothing to delete: $dir does not exist."; exit 0 }
if ((Get-Item -LiteralPath $dir -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) { Write-Error "$dir is a link: delete it by hand if you mean it. Nothing deleted."; exit 1 }
if ((Split-Path -Leaf $dir) -ne 'Trackhop' -or -not ((@('store.json','tokens.json','cli.json','songport.log')) | Where-Object { Test-Path -LiteralPath (Join-Path $dir $_) })) {
  Write-Error "$dir does not look like Trackhop's data (no store.json): nothing deleted."; exit 1
}

Write-Host "This deletes, for good: $dir"
Write-Host '(your syncs and history, settings, every sign-in and key, saved matches, files, the log).'
Write-Host 'Not touched: your playlists on the services, any backup folder you chose, the program.'
if ($DryRun) { Write-Host 'Dry run: nothing deleted.'; exit 0 }
if ((Read-Host 'Type DELETE to go on') -cne 'DELETE') { Write-Host 'Nothing deleted.'; exit 1 }
Remove-Item -LiteralPath $dir -Recurse -Force
Remove-ItemProperty -Path 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run' -Name 'Trackhop' -ErrorAction SilentlyContinue
Write-Host "Deleted $dir"
