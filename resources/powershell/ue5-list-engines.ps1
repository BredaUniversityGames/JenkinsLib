# Lists the UE5 engine versions installed under UE5_ENGINE_ROOT, newest
# first, one per line. A folder counts when it has RunUAT.bat; UE_5.4 and
# UE5.4 are listed as 5.4. Prints nothing when the root doesn't exist.
# In:  UE5_ENGINE_ROOT  (a node environment variable)
$ErrorActionPreference = 'Stop'
$root = $env:UE5_ENGINE_ROOT
if (-not $root -or -not (Test-Path -LiteralPath $root -PathType Container)) { return }

Get-ChildItem -LiteralPath $root -Directory |
    Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'Engine\Build\BatchFiles\RunUAT.bat') } |
    ForEach-Object { $_.Name -replace '^UE_?(?=.)', '' } |
    Sort-Object -Descending
