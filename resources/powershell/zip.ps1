# Zips a directory. Used by Zip.groovy.
# In:  ZIP_SOURCE  directory to zip (relative to the workspace or absolute)
#      ZIP_DEST    archive to create (replaced if it exists)
$ErrorActionPreference = 'Stop'
Add-Type -Assembly 'System.IO.Compression.FileSystem'

$src  = (Resolve-Path -LiteralPath $env:ZIP_SOURCE).Path
$dest = [System.IO.Path]::GetFullPath($env:ZIP_DEST)
if (Test-Path -LiteralPath $dest) { Remove-Item -LiteralPath $dest -Force }
[System.IO.Compression.ZipFile]::CreateFromDirectory($src, $dest)
Write-Output "Created $dest"
