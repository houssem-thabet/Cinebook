$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$manifest = Join-Path $root 'data/demo/processes.json'
if (!(Test-Path -LiteralPath $manifest)) { Write-Output 'No managed CineBook demo is running.'; return }
$entries = Get-Content -Raw -LiteralPath $manifest | ConvertFrom-Json
[array]::Reverse($entries)
foreach ($entry in $entries) {
    $process = Get-Process -Id $entry.id -ErrorAction SilentlyContinue
    if ($process -and $process.ProcessName -eq 'java' -and $process.StartTime.ToUniversalTime().Ticks -eq $entry.started) {
        if ($process.CloseMainWindow()) { [void]$process.WaitForExit(3000) }
        if (!$process.HasExited) { Stop-Process -InputObject $process }
    }
}
Remove-Item -LiteralPath $manifest
Write-Output 'CineBook demo processes closed.'
