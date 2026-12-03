$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$database = Join-Path $root 'data/cinebook.mv.db'
if (!(Test-Path -LiteralPath $database -PathType Leaf)) { Write-Output 'No demo database to reset.'; return }
$resolved = (Resolve-Path -LiteralPath $database).Path
if ($resolved -ne $database) { throw 'Unexpected database path.' }
$backup = Join-Path $root ("data/cinebook-backup-{0}.mv.db" -f (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
Move-Item -LiteralPath $database -Destination $backup
Write-Output "Demo database moved to $backup. The server creates a fresh database on startup."
