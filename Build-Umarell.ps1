# Windows / PowerShell. Keep signing material outside the source and build folders.
param([string]$Tools='D:\Projects\Android-Tools', [switch]$RebuildNative)
$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
$env:JAVA_HOME=(Get-ChildItem -LiteralPath "$Tools\jdk" -Directory -Filter 'jdk-17*' | Select-Object -First 1).FullName
$env:ANDROID_HOME="$Tools\sdk"
$env:GRADLE_USER_HOME="$Tools\gradle-home"
$env:Path="$env:JAVA_HOME\bin;$env:Path"
$bin="$env:ANDROID_HOME\build-tools\34.0.0"
if($RebuildNative) {
    $env:RUSTUP_HOME="$Tools\rustup"
    $env:CARGO_HOME="$Tools\cargo"
    $env:CARGO_TARGET_DIR="$PSScriptRoot\work\cargo-target"
    $previousFlags=$env:RUSTFLAGS
    try {
        $targets=@{'aarch64-linux-android'='arm64-v8a'; 'armv7-linux-androideabi'='armeabi-v7a'}
        foreach($arch in $targets.Keys) {
            $env:RUSTFLAGS=if($arch -like 'armv7*'){'-C target-feature=+neon'}else{''}
            & "$env:CARGO_HOME\bin\cargo.exe" build --manifest-path third_party/tinyasr/Cargo.toml --release --features c-api --target $arch
            if($LASTEXITCODE){throw 'Rust build failed'}
            $dir="app\src\main\cpp\prebuilt\$($targets[$arch])"
            New-Item -ItemType Directory -Force -Path $dir | Out-Null
            Copy-Item -LiteralPath "$env:CARGO_TARGET_DIR\$arch\release\libtinyasr.a" -Destination $dir
        }
    }finally{$env:RUSTFLAGS=$previousFlags}
}
& .\gradlew.bat --console=plain --max-workers=3 assembleRelease
if($LASTEXITCODE){throw 'Gradle build failed'}
$keys="$Tools\signing\Umarell"
New-Item -ItemType Directory -Force -Path $keys,'dist' | Out-Null
$keystore="$keys\umarell.p12"
$pwfile="$keys\password.dpapi"
if(!(Test-Path -LiteralPath $pwfile)){
    if(Test-Path -LiteralPath $keystore){throw 'Existing key without password file. Restore backup.'}
    $bytes=New-Object byte[] 32
    $rng=[Security.Cryptography.RandomNumberGenerator]::Create()
    $rng.GetBytes($bytes)
    $rng.Dispose()
    ConvertTo-SecureString -String ([Convert]::ToBase64String($bytes)) -AsPlainText -Force | ConvertFrom-SecureString | Set-Content -LiteralPath $pwfile -Encoding ASCII
}
$secure=Get-Content -LiteralPath $pwfile | ConvertTo-SecureString
$env:UMARELL_SIGN_PASSWORD=[Net.NetworkCredential]::new('', $secure).Password
try {
    if(!(Test-Path -LiteralPath $keystore)){
        if(Test-Path -LiteralPath "$keys\initialized"){throw 'Missing signing key. Restore backup.'}
        & "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -keystore $keystore -alias umarell -storetype PKCS12 -keyalg RSA -keysize 3072 -validity 12000 -dname 'CN=Umarell' -storepass:env UMARELL_SIGN_PASSWORD
        if($LASTEXITCODE){throw 'Signing key generation failed'}
        New-Item -ItemType File -Path "$keys\initialized" | Out-Null
    }
    $version=(Get-Content 'app/build/outputs/apk/release/output-metadata.json' -Raw | ConvertFrom-Json).elements[0].versionName
    $dest="dist\Umarell-$version.apk"
    & "$bin\apksigner.bat" sign --ks $keystore --ks-key-alias umarell --ks-pass env:UMARELL_SIGN_PASSWORD --v4-signing-enabled false --out $dest 'app/build/outputs/apk/release/app-release-unsigned.apk'
    if($LASTEXITCODE){throw 'APK signing failed'}
    & "$bin\apksigner.bat" verify --verbose $dest
    if($LASTEXITCODE){throw 'APK verification failed'}
    Get-FileHash -LiteralPath $dest
} finally {
    Remove-Item Env:\UMARELL_SIGN_PASSWORD -ErrorAction SilentlyContinue
}
