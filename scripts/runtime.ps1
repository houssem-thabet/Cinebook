$root = Split-Path $PSScriptRoot
function Get-CineBookRuntime([string]$module) {
    $targetDir = Join-Path $root "cinebook-$module/target"
    $jar = Join-Path $targetDir "cinebook-$module-1.0.0.jar"
    if (!(Test-Path $jar) -or !(Test-Path "$targetDir/dependency/cinebook-common-1.0.0.jar")) {
        throw 'Build first with scripts/build.ps1.'
    }
    return "$jar;$targetDir/dependency/*"
}
function Invoke-CineBook([string]$module,[string]$main,[string[]]$properties,[string[]]$arguments) {
    $classpath = Get-CineBookRuntime $module
    Push-Location $root
    try {
        & java @properties -cp $classpath $main @arguments
        if ($LASTEXITCODE) { throw "CineBook $module exited with code $LASTEXITCODE." }
    } finally { Pop-Location }
}
