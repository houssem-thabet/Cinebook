$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/processes.ps1"
$directory = Join-Path $root 'data/demo'
$manifest = Join-Path $directory 'processes.json'
if (Test-Path $manifest) { throw 'Run scripts/stop-demo.ps1 to close or clear the previous demo.' }
New-Item -ItemType Directory -Force $directory | Out-Null
$processes = [System.Collections.Generic.List[object]]::new()
try {
    $broker = Start-CineBookProcess 'server' 'com.cinebook.server.BrokerMain' @() "$directory/broker"
    $processes.Add($broker)
    Wait-CineBookReady $broker "$directory/broker.out.log" 'broker ready'
    $server = Start-CineBookProcess 'server' 'com.cinebook.server.CinemaServer' @() "$directory/server"
    $processes.Add($server)
    Wait-CineBookReady $server "$directory/server.err.log" 'CineBook listening'
    foreach ($client in @('customer-1','customer-2','admin')) {
        $main = if ($client -eq 'admin') { 'AdminMain' } else { 'CustomerMain' }
        $processes.Add((Start-CineBookProcess 'desktop' "com.cinebook.desktop.$main" @('--enable-native-access=ALL-UNNAMED') "$directory/$client" -Visible))
    }
    $processes | ForEach-Object { @{ id=$_.Id; started=$_.StartTime.ToUniversalTime().Ticks } } |
        ConvertTo-Json | Set-Content -LiteralPath $manifest
    Write-Output "CineBook demo started. Logs: $directory"
} catch {
    foreach ($process in $processes) { if (!$process.HasExited) { Stop-Process -InputObject $process } }
    throw
}
