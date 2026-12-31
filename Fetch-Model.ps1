# Downloads the built-in TinyASR model (en-ru-uk.tzf) from official HuggingFace repo.
$ErrorActionPreference = 'Stop'
$destDir = Join-Path $PSScriptRoot 'app\src\main\assets\models'
$destFile = Join-Path $destDir 'en-ru-uk.tzf'
if (Test-Path -LiteralPath $destFile) {
    Write-Host "Model already exists: $destFile"
    exit 0
}
New-Item -ItemType Directory -Force -Path $destDir | Out-Null
$gzPath = "$destFile.gz"
$url = 'https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/en-ru-uk.tzf.gz'
Write-Host "Downloading $url ..."
Invoke-WebRequest -Uri $url -OutFile $gzPath -UseBasicParsing
Write-Host "Decompressing to $destFile ..."
$in = [IO.File]::OpenRead($gzPath)
$gz = New-Object IO.Compression.GZipStream($in, [IO.Compression.CompressionMode]::Decompress)
$out = [IO.File]::Create($destFile)
try {
    $gz.CopyTo($out)
} finally {
    $out.Close(); $gz.Close(); $in.Close()
    Remove-Item -LiteralPath $gzPath -Force -ErrorAction SilentlyContinue
}
Write-Host "Done: $((Get-Item -LiteralPath $destFile).Length) bytes"
