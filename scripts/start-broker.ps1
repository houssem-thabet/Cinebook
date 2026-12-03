param([string]$Endpoint='tcp://127.0.0.1:61616')
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/runtime.ps1"
Invoke-CineBook 'server' 'com.cinebook.server.BrokerMain' @("-Dcinebook.broker=$Endpoint") @()
