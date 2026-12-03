param([string]$Output)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/processes.ps1"
if (!$Output) { $Output = Join-Path $root 'screenshots' }
$directory = Join-Path $root "cinebook-desktop/target/smoke-$([guid]::NewGuid())"
New-Item -ItemType Directory -Force $directory,$Output | Out-Null
function Get-FreeTcpPort {
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0)
    try { $listener.Start(); return $listener.LocalEndpoint.Port } finally { $listener.Stop() }
}
$tcp = Get-FreeTcpPort
$brokerPort = Get-FreeTcpPort
$udp = [Net.Sockets.UdpClient]::new(0)
$udpPort = $udp.Client.LocalEndPoint.Port
$udp.Dispose()
$endpoint = "tcp://127.0.0.1:$brokerPort"
$broker = $null
$server = $null
$observer = $null
try {
    $broker = Start-CineBookProcess 'server' 'com.cinebook.server.BrokerMain' @("-Dcinebook.broker=$endpoint") "$directory/broker"
    Wait-CineBookReady $broker "$directory/broker.out.log" 'broker ready'
    $server = Start-CineBookProcess 'server' 'com.cinebook.server.CinemaServer' @(
        "-Dcinebook.tcp=$tcp", "-Dcinebook.udp=$udpPort", '-Dcinebook.rmi=0',
        "-Dcinebook.broker=$endpoint", "-Dcinebook.jdbc=jdbc:h2:$directory/cinebook"
    ) "$directory/server"
    Wait-CineBookReady $server "$directory/server.err.log" 'CineBook listening'
    $testClasses = Join-Path $root 'cinebook-desktop/target/test-classes'
    $observer = Start-CineBookProcess 'desktop' 'com.cinebook.desktop.DesktopSmoke' @(
        '--enable-native-access=ALL-UNNAMED',"-Dcinebook.tcp=$tcp","-Dcinebook.udp=$udpPort",
        "-Dcinebook.clientBroker=$endpoint"
    ) "$directory/observer" -Visible -extraClassPath @($testClasses) -arguments @('observer',$Output)
    Wait-CineBookReady $observer "$directory/observer.out.log" 'Observer ready'
    foreach ($role in 'customer','admin') {
        $client = Start-CineBookProcess 'desktop' 'com.cinebook.desktop.DesktopSmoke' @(
            '--enable-native-access=ALL-UNNAMED',"-Dcinebook.tcp=$tcp","-Dcinebook.udp=$udpPort",
            "-Dcinebook.clientBroker=$endpoint"
        ) "$directory/$role" -Visible -extraClassPath @($testClasses) -arguments @($role,$Output)
        if (!$client.WaitForExit(65000)) { Stop-Process -InputObject $client; throw "$role smoke test timed out." }
        Get-Content "$directory/$role.out.log"
        if ($client.ExitCode) { Get-Content "$directory/$role.err.log"; throw "$role smoke test failed." }
    }
    if (!$observer.WaitForExit(30000)) { throw 'Observer smoke test timed out.' }
    Get-Content "$directory/observer.out.log"
    if ($observer.ExitCode) { Get-Content "$directory/observer.err.log"; throw 'Observer smoke test failed.' }
    Write-Output "Desktop smoke checks passed. Screenshots: $Output"
} finally {
    foreach ($process in @($observer,$server,$broker)) { if ($process -and !$process.HasExited) { Stop-Process -InputObject $process } }
}
