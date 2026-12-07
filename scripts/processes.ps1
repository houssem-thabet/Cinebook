. "$PSScriptRoot/runtime.ps1"

function Get-CineBookJava {
    $ErrorActionPreference = 'Continue'
    $settings = & java '-XshowSettings:properties' '-version' 2>&1 | ForEach-Object { $_.ToString() }
    $line = $settings | Where-Object { $_ -match '^\s*java\.home\s*=' } | Select-Object -First 1
    if (!$line) { throw 'Could not locate the Java runtime on PATH.' }
    $exe = Join-Path (($line -split '=',2)[1].Trim()) 'bin/java.exe'
    if (!(Test-Path -LiteralPath $exe -PathType Leaf)) { throw 'Could not locate the Java executable.' }
    return $exe
}

function Start-CineBookProcess([string]$module,[string]$main,[string[]]$properties,[string]$logPath,[switch]$Visible,[string[]]$extraClassPath,[string[]]$arguments) {
    $classpath = (@($extraClassPath) + @(Get-CineBookRuntime $module) | Where-Object { $_ }) -join ';'
    $javaArgs = @($properties) + @('-cp',$classpath,$main) + @($arguments)
    # Windows PowerShell 5.1 rejects null entries from omitted optional arrays.
    $quoted = $javaArgs | Where-Object { $null -ne $_ } | ForEach-Object {
        if ($_ -eq '') { '""' }
        elseif ($_ -match '[\s"]') { '"' + $_.Replace('"','\"') + '"' }
        else { $_ }
    }
    $parameters = @{
        FilePath = (Get-CineBookJava)
        ArgumentList = $quoted
        WorkingDirectory = $root
        PassThru = $true
        RedirectStandardOutput = "$logPath.out.log"
        RedirectStandardError = "$logPath.err.log"
    }
    if (!$Visible) { $parameters.WindowStyle = 'Hidden' }
    Start-Process @parameters
}
function Wait-CineBookReady($Process,[string]$Log,[string]$Pattern) {
    $until = [datetime]::UtcNow.AddSeconds(20)
    do {
        $Process.Refresh()
        if ($Process.HasExited) { throw "Process exited. Inspect $Log." }
        if ((Get-Content -Raw -LiteralPath $Log -ErrorAction SilentlyContinue) -match $Pattern) { return }
        Start-Sleep -Milliseconds 150
    } while ([datetime]::UtcNow -lt $until)
    throw "Startup timed out. Inspect $Log."
}
