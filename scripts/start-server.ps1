param([string]$Bind='127.0.0.1',[int]$Port=5000,[int]$UdpPort=5001,[int]$RmiPort=1099,
    [string]$Advertise=$Bind,[string]$Broker='tcp://127.0.0.1:61616',[int]$HoldMillis=300000,
    [string]$Jdbc='jdbc:h2:./data/cinebook')
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/runtime.ps1"
Invoke-CineBook 'server' 'com.cinebook.server.CinemaServer' @(
    "-Dcinebook.bind=$Bind","-Dcinebook.tcp=$Port","-Dcinebook.udp=$UdpPort","-Dcinebook.rmi=$RmiPort",
    "-Dcinebook.advertise=$Advertise","-Dcinebook.broker=$Broker","-Dcinebook.holdMillis=$HoldMillis","-Dcinebook.jdbc=$Jdbc"
) @()
