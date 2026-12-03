$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/processes.ps1"
. "$PSScriptRoot/jdk8.ps1"
& "$PSScriptRoot/build-corba.ps1"
$project = Join-Path $root 'cinebook-corba/target'
$classes = Join-Path $project 'classes'
$listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0)
try { $listener.Start(); $port = $listener.LocalEndpoint.Port } finally { $listener.Stop() }
$server = Start-Process "$jdk/bin/java.exe" -ArgumentList @(
    '-cp',('"{0}"' -f $classes),'com.cinebook.corba.PricingServer',"$port"
) -WindowStyle Hidden -PassThru -RedirectStandardOutput "$project/server.out.log" -RedirectStandardError "$project/server.err.log"
try {
    Wait-CineBookReady $server "$project/server.out.log" 'CinemaPricing ready'
    Get-Content "$project/server.out.log"
    & "$PSScriptRoot/start-corba-client.ps1" -Port $port
} finally { if (!$server.HasExited) { Stop-Process -InputObject $server } }
