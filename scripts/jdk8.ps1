$jdk = $env:CINEBOOK_JDK8
if (!$jdk) {
    $jdk = Get-ChildItem "$env:USERPROFILE/.jdks" -Directory -ErrorAction SilentlyContinue |
        Where-Object { Test-Path (Join-Path $_.FullName 'bin/idlj.exe') } |
        Sort-Object FullName -Descending | Select-Object -First 1 -ExpandProperty FullName
}
if (!$jdk -or !(Test-Path "$jdk/bin/idlj.exe")) { throw 'Set CINEBOOK_JDK8 to an existing JDK 8 containing idlj.' }
