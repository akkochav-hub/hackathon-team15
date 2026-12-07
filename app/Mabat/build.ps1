param([Parameter(Mandatory)][string]$RuntimeZip, [string]$Sdk=$env:ANDROID_HOME)
$ErrorActionPreference="Stop"
$RuntimeZip=(Resolve-Path $RuntimeZip).Path
if ((Get-FileHash $RuntimeZip).Hash -ne "6B24FA37C00A0B4D38B6C8A23351EA07AB817382A1E464D37A2D18B5EB821607") {throw "Wrong runtime archive"}
if (!$Sdk -or !$env:JAVA_HOME) {throw "Set ANDROID_HOME and JAVA_HOME (JDK 17)"}
$bt=(Get-ChildItem "$Sdk/build-tools" -Directory | Where-Object Name -like '35.*' | Sort-Object Name -Descending | Select-Object -First 1).FullName
$android="$Sdk/platforms/android-35/android.jar"
if (!$bt -or !(Test-Path $android)){throw "Install Android platform 35 and build tools 35.x"}
$env:Path="$env:JAVA_HOME/bin;$bt;$env:Path"
function runTool { $program,$params=$args; & $program @params; if($LASTEXITCODE){throw "$program failed"} }
Set-Location $PSScriptRoot
$dir="build/"+[guid]::NewGuid().ToString()
New-Item -ItemType Directory -Path "$dir/classes","$dir/dex" | Out-Null
Expand-Archive $RuntimeZip "$dir/assets"
Copy-Item assets/* "$dir/assets"
runTool javac -encoding UTF-8 -source 8 -target 8 -classpath $android -d "$dir/classes" Main.java CaneLink.java
runTool jar cf "$dir/app.jar" -C "$dir/classes" .
runTool d8.bat --min-api 26 --lib $android --output "$dir/dex" "$dir/app.jar"
runTool aapt package -f -M AndroidManifest.xml -I $android -A "$dir/assets" -F "$dir/base.apk"
runTool jar uf "$dir/base.apk" -C "$dir/dex" classes.dex
runTool zipalign -f 4 "$dir/base.apk" "$dir/aligned.apk"
if (!(Test-Path build/debug.jks)) {
 runTool keytool -genkeypair -keystore build/debug.jks -alias androiddebugkey -keyalg RSA -validity 3650 -storepass android -keypass android -dname "CN=Android Debug"
}
runTool apksigner.bat sign --ks build/debug.jks --ks-pass pass:android --out "$dir/Mabat-debug.apk" "$dir/aligned.apk"
runTool apksigner.bat verify --verbose "$dir/Mabat-debug.apk"
Write-Host "$PSScriptRoot/$dir/Mabat-debug.apk"
