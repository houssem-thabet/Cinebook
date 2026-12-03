param([int]$Port=900)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/jdk8.ps1"
$root = Split-Path $PSScriptRoot
$classes = Join-Path $root 'cinebook-corba/target/classes'
if (!(Test-Path "$classes/com/cinebook/corba/PricingServer.class")) { & "$PSScriptRoot/build-corba.ps1" }
& "$jdk/bin/java.exe" -cp $classes com.cinebook.corba.PricingServer $Port
if ($LASTEXITCODE) { throw 'CORBA server failed.' }
