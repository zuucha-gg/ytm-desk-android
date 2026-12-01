param([switch]$Offline)
$ErrorActionPreference = 'Stop'
if (-not $env:JAVA_HOME) {
    $jdk = 'C:/Program Files/Eclipse Adoptium/jdk-21.0.11.10-hotspot'
    if (Test-Path -LiteralPath $jdk) { $env:JAVA_HOME = $jdk }
    elseif (-not (Get-Command java -ErrorAction SilentlyContinue)) { throw 'Install JDK 21 and set JAVA_HOME.' }
}
$sharedCache = Join-Path $PSScriptRoot '../android-webview/.gradle-user'
if (-not $env:GRADLE_USER_HOME -and (Test-Path -LiteralPath $sharedCache)) { $env:GRADLE_USER_HOME = $sharedCache }
$localProperties = Join-Path $PSScriptRoot 'local.properties'
if (-not (Test-Path -LiteralPath $localProperties)) {
    $sdk = $env:ANDROID_SDK_ROOT
    if (-not $sdk) { $sdk = $env:ANDROID_HOME }
    if (-not $sdk) { $sdk = Join-Path $PSScriptRoot '../android-webview/.android-sdk' }
    if (-not (Test-Path -LiteralPath $sdk)) { throw 'Install Android SDK platform 37 and set ANDROID_SDK_ROOT.' }
    $escapedSdk = (Resolve-Path -LiteralPath $sdk).Path.Replace('\', '/').Replace(':', '\:')
    [System.IO.File]::WriteAllText($localProperties, "sdk.dir=$escapedSdk")
}
Push-Location $PSScriptRoot
try {
    $buildArgs = @(':app:testDebugUnitTest', ':app:assembleDebug', '--console=plain', '--no-daemon')
    if ($Offline) { $buildArgs += '--offline' }
    & ./gradlew.bat @buildArgs
    if ($LASTEXITCODE -ne 0) { throw 'Android build failed.' }
} finally { Pop-Location }
