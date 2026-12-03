$Goals = $args
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$maven = (Get-Command mvn -ErrorAction SilentlyContinue).Source
if (!$maven) {
    $maven = Get-ChildItem "$env:ProgramFiles\JetBrains\IntelliJ IDEA*\plugins\maven-plugin\lib\maven3\bin\mvn.cmd" |
        Sort-Object FullName -Descending | Select-Object -First 1 -ExpandProperty FullName
}
if (!$maven) { throw 'Maven unavailable. Add Maven to PATH or use IntelliJ bundled Maven.' }
Push-Location $root
try {
    & $maven "-Dmaven.repo.local=$root/.mvn-cache" @Goals
    if ($LASTEXITCODE) { throw "Maven exited with code $LASTEXITCODE" }
} finally { Pop-Location }
