$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/jdk8.ps1"
$root = Split-Path $PSScriptRoot
$project = Join-Path $root 'cinebook-corba'
$generated = Join-Path $project 'target/generated'
$classes = Join-Path $project 'target/classes'
New-Item -ItemType Directory -Force $generated,$classes | Out-Null
& "$jdk/bin/idlj.exe" -fall -td $generated "$project/src/main/idl/CinemaPricing.idl"
if ($LASTEXITCODE) { throw 'IDL compilation failed.' }
$sources = @(Get-ChildItem "$project/src/main/java",$generated -Recurse -Filter '*.java' | ForEach-Object FullName)
$sources += "$root/cinebook-common/src/main/java/com/cinebook/common/Pricing.java"
& "$jdk/bin/javac.exe" -encoding UTF-8 -d $classes @sources
if ($LASTEXITCODE) { throw 'CORBA Java compilation failed.' }
