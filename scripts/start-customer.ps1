param([string]$Server='127.0.0.1',[int]$Port=5000,[int]$UdpPort=5001,[string]$Broker="tcp://${Server}:61616")
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/runtime.ps1"
Invoke-CineBook 'desktop' 'com.cinebook.desktop.CustomerMain' @(
    '--enable-native-access=ALL-UNNAMED',"-Dcinebook.host=$Server","-Dcinebook.tcp=$Port","-Dcinebook.udp=$UdpPort",
    "-Dcinebook.clientBroker=$Broker"
) @()
