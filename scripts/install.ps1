# Instala o Mi Box Remapper na Mi Box via ADB.
# Uso:  .\scripts\install.ps1 -Ip 192.168.101.159
param(
    [Parameter(Mandatory = $true)][string]$Ip,
    [string]$Adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
)

if (-not (Test-Path $Adb)) { $Adb = "adb" }
$apk = Join-Path $PSScriptRoot "..\app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path $apk)) { throw "APK não encontrado. Rode primeiro: .\gradlew.bat assembleDebug" }

& $Adb connect "${Ip}:5555"
& $Adb -s "${Ip}:5555" install -r $apk
& $Adb -s "${Ip}:5555" shell am start -n app.miboxremapper/.MainActivity
Write-Host "Na TV: aceite 'Permitir depuração USB?' marcando 'Sempre permitir'."
