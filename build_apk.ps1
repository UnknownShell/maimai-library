# Build a signed native Android APK for the offline maimai catalog.
# Framework-only Java (no AndroidX/Gradle) -> manual aapt2/javac/d8/zipalign/apksigner.
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$tool = Join-Path $here 'toolchain'
$app  = Join-Path $here 'app'
$src  = Join-Path $app 'src\main'
$build= Join-Path $here 'build'
$outDir = Join-Path $here 'dist'

# --- locate JDK ---
$jdk = Get-ChildItem $tool -Directory -Filter 'jdk*' | Select-Object -First 1
if (-not $jdk) { throw "JDK not found under $tool" }
$jdkHome = $jdk.FullName
$env:JAVA_HOME = $jdkHome
$env:PATH = (Join-Path $jdkHome 'bin') + ';' + $env:PATH
$java = Join-Path $jdkHome 'bin\java.exe'
$javac= Join-Path $jdkHome 'bin\javac.exe'
$jar  = Join-Path $jdkHome 'bin\jar.exe'
$keytool = Join-Path $jdkHome 'bin\keytool.exe'

# --- locate SDK build-tools / platform ---
$sdk = Join-Path $tool 'sdk'
$bt = Get-ChildItem (Join-Path $sdk 'build-tools') -Directory | Sort-Object Name -Descending | Select-Object -First 1
if (-not $bt) { throw "build-tools not found" }
$btDir = $bt.FullName
$aapt2   = Join-Path $btDir 'aapt2.exe'
$d8      = Join-Path $btDir 'd8.bat'
$zipalign= Join-Path $btDir 'zipalign.exe'
$apksigner = Join-Path $btDir 'apksigner.bat'
$platforms = Get-ChildItem (Join-Path $sdk 'platforms') -Directory | Sort-Object Name -Descending
$androidJar = $null
foreach ($p in $platforms) { $c = Join-Path $p.FullName 'android.jar'; if (Test-Path $c) { $androidJar = $c; break } }
if (-not $androidJar) { throw "android.jar not found" }

Write-Host "JDK: $jdkHome"
Write-Host "build-tools: $btDir"
Write-Host "android.jar: $androidJar"

# --- clean ---
if (Test-Path $build) { Remove-Item $build -Recurse -Force }
$genDir = Join-Path $build 'gen'
New-Item -ItemType Directory -Force -Path $build, $genDir, (Join-Path $build 'classes'), (Join-Path $build 'dex'), $outDir | Out-Null

# --- 1) compile resources ---
$resDir = Join-Path $src 'res'
$compiledRes = Join-Path $build 'compiled_res.zip'
& $aapt2 compile --dir $resDir -o $compiledRes
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

# --- 2) link (manifest + assets + resources -> base.apk) ---
$manifest = Join-Path $src 'AndroidManifest.xml'
$assets = Join-Path $src 'assets'
$baseApk = Join-Path $build 'base.apk'
[xml]$mXml = Get-Content $manifest -Encoding UTF8
$nsUri = 'http://schemas.android.com/apk/res/android'
$vCode = $mXml.manifest.GetAttribute('versionCode', $nsUri)
if (-not $vCode) { $vCode = '38' }
$vName = $mXml.manifest.GetAttribute('versionName', $nsUri)
if (-not $vName) { $vName = '1.2.2-pre.1' }
& $aapt2 link -o $baseApk -I $androidJar --manifest $manifest -R $compiledRes -A $assets --java $genDir `
    --min-sdk-version 21 --target-sdk-version 34 --version-code $vCode --version-name $vName --auto-add-overlay
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

# --- 3) compile java ---
$javaFiles = @(Get-ChildItem (Join-Path $src 'java') -Recurse -Filter *.java | ForEach-Object { $_.FullName })
$javaFiles += @(Get-ChildItem $genDir -Recurse -Filter *.java | ForEach-Object { $_.FullName })
$classesDir = Join-Path $build 'classes'
& $javac -encoding UTF-8 -source 1.8 -target 1.8 -bootclasspath $androidJar -classpath $androidJar -d $classesDir $javaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

# --- 4) dex ---
$classesJar = Join-Path $build 'classes.jar'
& $jar cf $classesJar -C $classesDir .
$dexDir = Join-Path $build 'dex'
& $d8 --lib $androidJar --min-api 21 --output $dexDir $classesJar
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }
$dex = Join-Path $dexDir 'classes.dex'

# --- 5) add classes.dex into apk + recompress image assets (deflate) ---
$python = 'C:\Users\unknown\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe'
if (-not (Test-Path $python)) { $python = 'python' }
$unsigned = Join-Path $build 'unsigned.apk'
& $python (Join-Path $here 'pack_apk.py') $baseApk $dex $unsigned
if ($LASTEXITCODE -ne 0) { throw "pack_apk failed" }

# --- 6) zipalign ---
$aligned = Join-Path $build 'aligned.apk'
& $zipalign -f -p 4 $unsigned $aligned
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

# --- 7) sign ---
$ks = Join-Path $here 'debug.keystore'
if (-not (Test-Path $ks)) {
    & $keytool -genkeypair -v -keystore $ks -storepass android -keypass android `
        -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 `
        -dname "CN=Android Debug,O=Android,C=US"
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}
$final = Join-Path $outDir 'maimai-offline.apk'
if (Test-Path $final) { Remove-Item $final -Force }
& $apksigner sign --ks $ks --ks-pass pass:android --key-pass pass:android --out $final $aligned
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }
& $apksigner verify --print-certs $final
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

Write-Host ""
Write-Host ("APK built: {0}  ({1:N1} MB)" -f $final, ((Get-Item $final).Length / 1MB))
