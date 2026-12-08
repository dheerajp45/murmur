$ErrorActionPreference = "Stop"
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$root = Split-Path -Parent $here
$jdk = (Get-ChildItem "$root\tools\jdk" -Directory | Select-Object -First 1).FullName
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$bt = "$sdk\build-tools\36.0.0"
$platform = "$sdk\platforms\android-36\android.jar"

$env:JAVA_HOME = $jdk
$env:PATH = "$jdk\bin;" + $env:PATH

$build = "$here\build"
Remove-Item -Recurse -Force $build -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path "$build\res", "$build\gen", "$build\classes", "$build\dex" | Out-Null

Write-Host "[1/6] compiling resources"
& "$bt\aapt2.exe" compile --dir "$here\res" -o "$build\res\compiled.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "[2/6] linking resources"
& "$bt\aapt2.exe" link -o "$build\base.apk" -I "$platform" --manifest "$here\AndroidManifest.xml" --java "$build\gen" "$build\res\compiled.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/6] compiling java"
$sources = @(Get-ChildItem -Recurse -Filter *.java "$here\java", "$build\gen" | ForEach-Object FullName)
& "$jdk\bin\javac.exe" -source 8 -target 8 -Xlint:-options -classpath "$platform" -d "$build\classes" $sources
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[4/6] dexing"
$classes = @(Get-ChildItem -Recurse -Filter *.class "$build\classes" | ForEach-Object FullName)
& "$bt\d8.bat" --release --lib "$platform" --output "$build\dex" $classes
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[5/6] packaging"
Copy-Item "$build\base.apk" "$build\unsigned.apk"
Push-Location "$build\dex"
& "$jdk\bin\jar.exe" --update --file "$build\unsigned.apk" classes.dex
Pop-Location
& "$bt\zipalign.exe" -f -p 4 "$build\unsigned.apk" "$build\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "[6/6] signing"
& "$bt\apksigner.bat" sign --ks "$here\murmur.keystore" --ks-pass "pass:murmur123" --key-pass "pass:murmur123" --ks-key-alias murmur --out "$build\murmur.apk" "$build\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

Write-Host ""
Write-Host "APK ready: $build\murmur.apk"
