# Sets the BuildId in the project's plugin UnrealEditor.modules files to the
# engine's, so a precompiled engine loads the plugins without rebuilding.
# In:  UE5_ENGINE_DIR   engine folder (contains Engine\)
#      UE5_PROJECT_DIR  project folder (contains the .uproject)
$ErrorActionPreference = 'Stop'
$sourceFile = Join-Path $env:UE5_ENGINE_DIR 'Engine\Plugins\Animation\LiveLink\Binaries\Win64\UnrealEditor.modules'
$sourceBuildId = (Get-Content -LiteralPath $sourceFile -Raw | ConvertFrom-Json).BuildId
Write-Output "Engine BuildId: $sourceBuildId"

$count = 0
Get-ChildItem -LiteralPath $env:UE5_PROJECT_DIR -Recurse -Filter 'UnrealEditor.modules' |
    Where-Object { ($_.FullName.Replace('\', '/')) -match '/Plugins/.*/Binaries/Win64/UnrealEditor\.modules$' } |
    ForEach-Object {
        $file = $_.FullName
        Set-ItemProperty -LiteralPath $file -Name IsReadOnly -Value $false
        $data = Get-Content -LiteralPath $file -Raw | ConvertFrom-Json
        $data.BuildId = $sourceBuildId
        $data | ConvertTo-Json -Compress | Set-Content -LiteralPath $file -NoNewline
        Write-Output "Patched: $file"
        $count++
    }

Write-Output "Patched $count .modules file(s)"
