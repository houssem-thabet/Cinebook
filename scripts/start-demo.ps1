$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/processes.ps1"
$directory = Join-Path $root 'data/demo'
$manifest = Join-Path $directory 'processes.json'
New-Item -ItemType Directory -Force $directory | Out-Null
$processes = [System.Collections.Generic.List[object]]::new()
$started = [System.Collections.Generic.List[object]]::new()
$entries = @()
if (Test-Path -LiteralPath $manifest) {
    $entries = Get-Content -Raw -LiteralPath $manifest | ConvertFrom-Json
    if ($entries.Count -ne 5) { throw 'Run scripts/stop-demo.ps1 to clear the invalid demo record.' }
}
$live = @{}
for ($i = 0; $i -lt $entries.Count; $i++) {
    $entry = $entries[$i]
    $process = Get-Process -Id $entry.id -ErrorAction SilentlyContinue
    if ($process -and $process.ProcessName -eq 'java' -and $process.StartTime.ToUniversalTime().Ticks -eq $entry.started) {
        $live[$i] = $process
    }
}
if ($live.Count -gt 0 -and (!$live.ContainsKey(0) -or !$live.ContainsKey(1))) {
    throw 'The demo broker or server stopped unexpectedly. Run scripts/stop-demo.ps1, then start the demo again.'
}
try {
    if ($live.Count -eq 0) {
        $broker = Start-CineBookProcess 'server' 'com.cinebook.server.BrokerMain' @() "$directory/broker"
        $started.Add($broker)
        Wait-CineBookReady $broker "$directory/broker.out.log" 'broker ready'
        $server = Start-CineBookProcess 'server' 'com.cinebook.server.CinemaServer' @() "$directory/server"
        $started.Add($server)
        Wait-CineBookReady $server "$directory/server.err.log" 'CineBook listening'
        $processes.Add($broker)
        $processes.Add($server)
    } else {
        $processes.Add($live[0])
        $processes.Add($live[1])
    }
    foreach ($client in @('customer-1','customer-2','admin')) {
        if ($live.ContainsKey($processes.Count)) {
            $processes.Add($live[$processes.Count])
            continue
        }
        $main = if ($client -eq 'admin') { 'AdminMain' } else { 'CustomerMain' }
        $process = Start-CineBookProcess 'desktop' "com.cinebook.desktop.$main" @('--enable-native-access=ALL-UNNAMED') "$directory/$client" -Visible
        $started.Add($process)
        $processes.Add($process)
    }
    $processes | ForEach-Object { @{ id=$_.Id; started=$_.StartTime.ToUniversalTime().Ticks } } |
        ConvertTo-Json | Set-Content -LiteralPath $manifest
    Write-Output "CineBook demo is running. Logs: $directory"
} catch {
    foreach ($process in $started) { if (!$process.HasExited) { Stop-Process -InputObject $process } }
    throw
}
