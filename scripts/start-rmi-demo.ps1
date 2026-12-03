param([string]$Server='127.0.0.1',[int]$Port=1099)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/runtime.ps1"
Invoke-CineBook 'server' 'com.cinebook.server.RmiDemo' @() @($Server,"$Port")
