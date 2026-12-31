# Stops the Trackhop.exe that runs from the folder $Root (or one below it) when it did not close by itself after
# /quit: one on a port of its own (SONGPORT_PORT) is not reached there, and one that hangs never answers.
# A sync at work is waited for, up to $SyncSeconds. Found by its own path, never by its name alone: another program
# called Trackhop, or a copy in another folder, is left alone.
# The same function is in packaging/scoop/trackhop.json (scripts/tests/test_stop_trackhop.py compares them).
function Test-TrackhopSyncing([string]$Cli) {
  try {
    $info = New-Object System.Diagnostics.ProcessStartInfo -ArgumentList $Cli, 'status'
    $info.UseShellExecute = $false; $info.CreateNoWindow = $true; $info.RedirectStandardOutput = $true
    $ask = [System.Diagnostics.Process]::Start($info)
    $said = $ask.StandardOutput.ReadToEndAsync()
    if (-not $ask.WaitForExit(20000)) { $ask.Kill(); return $false }
    return $said.Result -match ', [1-9]\d* running,'
  } catch { return $false }
}
function Stop-Trackhop([string]$Root, [int]$CloseSeconds = 15, [int]$SyncSeconds = 600) {
  $under = $Root.TrimEnd('\', '/') + [IO.Path]::DirectorySeparatorChar
  $find = { @(Get-Process -ErrorAction SilentlyContinue | Where-Object { $_.Path -and $_.Path.StartsWith($under, 'OrdinalIgnoreCase') -and (Split-Path -Leaf $_.Path) -eq 'Trackhop.exe' }) }
  $start = Get-Date
  while (($left = & $find).Count -and ((Get-Date) - $start).TotalSeconds -lt $CloseSeconds) { Start-Sleep -Milliseconds 500 }
  if (-not $left.Count) { return }
  $cli = Join-Path (Split-Path $left[0].Path) 'trackhop-cli.exe'
  $said = $false
  while (((Get-Date) - $start).TotalSeconds -lt $SyncSeconds -and (Test-TrackhopSyncing $cli)) {
    if (-not $said) { Write-Host "Trackhop is syncing: waiting for it to end, $([math]::Ceiling($SyncSeconds / 60)) minutes at most."; $said = $true }
    Start-Sleep -Seconds 5
  }
  $left = & $find
  if (-not $left.Count) { return }
  Write-Host 'Trackhop did not close when asked: stopping it. Its syncs and sign-ins stay.'
  $left | Stop-Process -Force -ErrorAction SilentlyContinue
  $left | Wait-Process -Timeout 15 -ErrorAction SilentlyContinue
}
