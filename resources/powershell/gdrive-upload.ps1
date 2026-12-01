# Uploads a file to Google Drive with a service account. Used by GDrive.groovy.
# Runs on the agent, so the key and the access token never reach the
# controller or the script text. Works on Windows PowerShell 5.1.
#
# In:  GDRIVE_SECRET     path to the service-account JSON key (withCredentials file)
#      GDRIVE_FILE       file to upload
#      GDRIVE_FILE_NAME  name in Drive
#      GDRIVE_FOLDER_ID  parent folder ID
$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12

$ChunkSize = 4MB   # a multiple of 256 KB, as the resumable upload API requires

function ConvertTo-Base64Url([byte[]] $Bytes) {
    [Convert]::ToBase64String($Bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}

# A signed JWT (RS256) asking for Drive access, from the service-account key
function New-GoogleJwt($Key) {
    $now = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
    $header = ConvertTo-Base64Url ([Text.Encoding]::UTF8.GetBytes('{"alg":"RS256","typ":"JWT"}'))
    $claims = @{
        iss   = $Key.client_email
        scope = 'https://www.googleapis.com/auth/drive'
        aud   = 'https://oauth2.googleapis.com/token'
        iat   = $now
        exp   = $now + 3600
    } | ConvertTo-Json -Compress
    $signingInput = $header + '.' + (ConvertTo-Base64Url ([Text.Encoding]::UTF8.GetBytes($claims)))

    $pem = $Key.private_key -replace '-----(BEGIN|END) PRIVATE KEY-----', '' -replace '\s', ''
    $cngKey = [Security.Cryptography.CngKey]::Import([Convert]::FromBase64String($pem),
        [Security.Cryptography.CngKeyBlobFormat]::Pkcs8PrivateBlob)
    $rsa = New-Object Security.Cryptography.RSACng($cngKey)
    try {
        $signature = $rsa.SignData([Text.Encoding]::UTF8.GetBytes($signingInput),
            [Security.Cryptography.HashAlgorithmName]::SHA256,
            [Security.Cryptography.RSASignaturePadding]::Pkcs1)
    } finally {
        $rsa.Dispose()
        $cngKey.Dispose()
    }
    return $signingInput + '.' + (ConvertTo-Base64Url $signature)
}

function Get-AccessToken($Key) {
    $body = @{
        grant_type = 'urn:ietf:params:oauth:grant-type:jwt-bearer'
        assertion  = New-GoogleJwt $Key
    }
    $response = Invoke-RestMethod -Method Post -Uri 'https://oauth2.googleapis.com/token' -Body $body -UseBasicParsing
    return $response.access_token
}

function Start-ResumableUpload($Token, $FileName, $FolderId) {
    $metadata = @{ name = $FileName; parents = @($FolderId) } | ConvertTo-Json -Compress
    $response = Invoke-WebRequest -Method Post -UseBasicParsing `
        -Uri 'https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&supportsAllDrives=true' `
        -Headers @{ Authorization = "Bearer $Token" } `
        -ContentType 'application/json; charset=UTF-8' `
        -Body ([Text.Encoding]::UTF8.GetBytes($metadata))
    $location = $response.Headers['Location']
    if (-not $location) { throw 'Resumable upload init did not return a Location header' }
    return $location
}

function Send-Chunks($UploadUrl, $FilePath, $Token) {
    $fs = [IO.File]::OpenRead($FilePath)
    $fileSize = $fs.Length
    Write-Output "Uploading $FilePath ($([Math]::Round($fileSize / 1MB, 1)) MB)"

    try {
        [long]$offset = 0
        $buffer = New-Object byte[] $ChunkSize

        while ($offset -lt $fileSize) {
            $currentChunkSize = [int][Math]::Min([long]$ChunkSize, [long]($fileSize - $offset))
            $fs.Position = $offset
            [void]$fs.Read($buffer, 0, $currentChunkSize)
            $endByte = $offset + $currentChunkSize - 1

            $request = [Net.HttpWebRequest]::Create($UploadUrl)
            $request.Method = 'PUT'
            $request.AllowAutoRedirect = $false
            $request.Headers.Add('Authorization', "Bearer $Token")
            $request.ContentLength = $currentChunkSize
            $request.Headers.Add('Content-Range', "bytes $offset-$endByte/$fileSize")
            $request.Timeout = 300000

            $reqStream = $request.GetRequestStream()
            $reqStream.Write($buffer, 0, $currentChunkSize)
            $reqStream.Close()

            $progress = [Math]::Round(($endByte + 1) / $fileSize * 1000) / 10

            $statusCode = 0
            $response = $null
            try {
                $response = $request.GetResponse()
                $statusCode = [int]$response.StatusCode
            } catch [Net.WebException] {
                $response = $_.Exception.Response
                if ($response) {
                    $statusCode = [int]$response.StatusCode
                } else {
                    throw "Upload failed at ${progress}%: $($_.Exception.Message)"
                }
            }

            Write-Output "Progress: ${progress}%"

            if ($statusCode -eq 200 -or $statusCode -eq 201) {
                $response.Close()
                Write-Output 'Upload complete.'
                return
            } elseif ($statusCode -eq 308) {
                $range = $response.Headers['Range']
                $response.Close()
                if ($range) {
                    $offset = [long]$range.Split('-')[1] + 1
                } else {
                    $offset += $currentChunkSize
                }
            } else {
                $reader = New-Object IO.StreamReader($response.GetResponseStream())
                $errorBody = $reader.ReadToEnd()
                $reader.Close()
                $response.Close()
                throw "Upload failed at ${progress}% (HTTP ${statusCode}): $errorBody"
            }
        }
    } finally {
        $fs.Close()
    }
}

$key = Get-Content -LiteralPath $env:GDRIVE_SECRET -Raw | ConvertFrom-Json
$token = Get-AccessToken $key
$uploadUrl = Start-ResumableUpload $token $env:GDRIVE_FILE_NAME $env:GDRIVE_FOLDER_ID
Send-Chunks $uploadUrl $env:GDRIVE_FILE $token
