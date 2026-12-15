$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$tool = Join-Path $here 'toolchain'
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Unzip($zip, $dest) {
    if (Test-Path $dest) { Remove-Item $dest -Recurse -Force }
    New-Item -ItemType Directory -Force -Path $dest | Out-Null
    [System.IO.Compression.ZipFile]::ExtractToDirectory($zip, $dest)
}

# --- JDK ---
$jdkZip = Join-Path $tool 'jdk17.zip'
$jdkExtract = Join-Path $tool '_jdk_extract'
if (-not (Get-ChildItem $tool -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue)) {
    Write-Host "Extracting JDK..."
    Unzip $jdkZip $jdkExtract
    $inner = Get-ChildItem $jdkExtract -Directory | Select-Object -First 1
    Move-Item $inner.FullName (Join-Path $tool 'jdk') -Force
    Remove-Item $jdkExtract -Recurse -Force -ErrorAction SilentlyContinue
}
$jdkHome = (Get-ChildItem $tool -Directory -Filter 'jdk*' | Select-Object -First 1).FullName
$env:JAVA_HOME = $jdkHome
Write-Host "JAVA_HOME=$jdkHome"
& (Join-Path $jdkHome 'bin\java.exe') -version

# --- cmdline-tools ---
$ctZip = Join-Path $tool 'cmdline-tools.zip'
$sdk = Join-Path $tool 'sdk'
$ctLatest = Join-Path $sdk 'cmdline-tools\latest'
if (-not (Test-Path (Join-Path $ctLatest 'bin\sdkmanager.bat'))) {
    Write-Host "Extracting cmdline-tools..."
    $ctExtract = Join-Path $tool '_ct_extract'
    Unzip $ctZip $ctExtract
    New-Item -ItemType Directory -Force -Path (Split-Path $ctLatest) | Out-Null
    # extracted layout: _ct_extract\cmdline-tools\...
    Move-Item (Join-Path $ctExtract 'cmdline-tools') $ctLatest -Force
    Remove-Item $ctExtract -Recurse -Force -ErrorAction SilentlyContinue
}
$sdkmanager = Join-Path $ctLatest 'bin\sdkmanager.bat'
Write-Host "sdkmanager=$sdkmanager"

# --- install packages (pipe y for license prompts) ---
$yes = ("y`r`n" * 60)
Write-Host "Installing SDK packages..."
$yes | & $sdkmanager --sdk_root=$sdk 'platforms;android-34' 'build-tools;34.0.0' 'platform-tools' 2>&1 | ForEach-Object { $_ }

Write-Host "--- installed ---"
Get-ChildItem (Join-Path $sdk 'platforms') -Directory | ForEach-Object { "platform: " + $_.Name }
Get-ChildItem (Join-Path $sdk 'build-tools') -Directory | ForEach-Object { "build-tools: " + $_.Name }
