# build.sh のWindows版: build\classes にコンパイルして build\HyperZebra.jar を作る。
#
# 使い方 (PowerShellから):
#   .\build.ps1
# (実行ポリシーで止められたら: powershell -ExecutionPolicy Bypass -File .\build.ps1)

param([switch]$RequireVideoHelper)

$ErrorActionPreference = "Stop"

$ProjectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
. (Join-Path $ProjectDir "tools\jdk.ps1")

$ClassesDir = Join-Path $ProjectDir "build\classes"
$JarFile = Join-Path $ProjectDir "build\HyperZebra.jar"

if (Test-Path $ClassesDir) { Remove-Item -Recurse -Force $ClassesDir }
New-Item -ItemType Directory -Force $ClassesDir | Out-Null

# ソースの一覧は引数ファイルで渡す (コマンドラインの長さ制限を避け、日本語のパスもUTF-8で読ませる)
$Sources = Join-Path $ProjectDir "build\sources.txt"
# ソースは src\ の下に分野ごとのフォルダで置く (src\README.md)。src\ffm だけはJava 22用なので後で別にコンパイルする
$FfmDir = Join-Path $ProjectDir "src\ffm"
Write-ArgFile $Sources (Get-ChildItem (Join-Path $ProjectDir "src") -Recurse -Filter "*.java" | Where-Object { -not $_.FullName.StartsWith($FfmDir + [System.IO.Path]::DirectorySeparatorChar) }).FullName
Invoke-Native $Javac @("--release", "17", "-encoding", "UTF-8", "-d", $ClassesDir, "@$Sources")

# Optional helpers that need the Foreign Function API (Java 22+): loaded by reflection, skipped on older JDKs
# (compiled against the main classes: the controller sources implement GamepadHost.Source).
$FfmSources = Join-Path $ProjectDir "build\ffm-sources.txt"
Write-ArgFile $FfmSources (Get-ChildItem (Join-Path $FfmDir "*.java")).FullName
$ffmOk = Invoke-Native $Javac @("--release", "22", "-encoding", "UTF-8", "-cp", $ClassesDir, "-d", $ClassesDir, "@$FfmSources") -Quiet -NoThrow
if (-not $ffmOk) { Write-Host "FFM helpers (src/ffm/) skipped: javac does not support --release 22" }
# The layers of src/ (src/layers.txt): a class may not use a class of a layer above its own. The references already against
# the order are a work list (tools/layers/baseline.txt); a new one stops the build here.
Push-Location $ProjectDir
try { Invoke-Native $Java @("tools/layers/LayerCheck.java", $ClassesDir) } finally { Pop-Location }

# The user interface languages (International): the lang\*.po catalogs go into the jar as lang/<tag>.po
$LangDir = Join-Path $ClassesDir "lang"
New-Item -ItemType Directory -Force -Path $LangDir | Out-Null
Copy-Item (Join-Path $ProjectDir "lang\*.po") $LangDir
# The official extensions' modules (Extensions.java): Box2D as WebAssembly (native/box2d/build-wasm.sh), run by WasmVm
$ExtDir = Join-Path $ClassesDir "extensions"
New-Item -ItemType Directory -Force -Path $ExtDir | Out-Null
Copy-Item (Join-Path $ProjectDir "native\box2d\box2d.wasm") $ExtDir
# The Godot runtime (GodotRuntime, GODOT-INTEROP-SPEC-ja.md §8): godot\addon\hyperzebra into the jar as godot/hyperzebra/, with
# index.txt, the list of its files (an exported Godot project gets a copy)
$GodotDir = Join-Path $ClassesDir "godot"
if (Test-Path $GodotDir) { Remove-Item -Recurse -Force $GodotDir }
New-Item -ItemType Directory -Force -Path $GodotDir | Out-Null
Copy-Item -Recurse (Join-Path $ProjectDir "godot\addon\hyperzebra") $GodotDir
$GodotRuntime = Join-Path $GodotDir "hyperzebra"
$GodotFiles = Get-ChildItem -Recurse -File $GodotRuntime | Where-Object { $_.Name -ne "index.txt" -and -not $_.Name.StartsWith(".") } |
	ForEach-Object { $_.FullName.Substring($GodotRuntime.Length + 1).Replace('\', '/') } | Sort-Object -CaseSensitive
[System.IO.File]::WriteAllText((Join-Path $GodotRuntime "index.txt"), (($GodotFiles -join "`n") + "`n"))

# Enable-Native-Access lets the FFM helpers call libc without the "restricted method" warning (Java 22+ honours it in the manifest).
# Add-Exports lets MidiHost68k open the JDK synthesizer (com.sun.media.sound) with a short latency for MIDI played live.
$Manifest = Join-Path $ProjectDir "build\manifest.txt"
[System.IO.File]::WriteAllText($Manifest, "Enable-Native-Access: ALL-UNNAMED`nAdd-Exports: java.desktop/com.sun.media.sound`n")
Invoke-Native $Jar @("--create", "--file", $JarFile, "--main-class", "HyperZebra", "--manifest", $Manifest, "-C", $ClassesDir, ".")
# The archive expanders (MacArchives.java): Peeler.jar and jLHA.jar, programs of their own loaded from build\expanders here
# and from Expanders\ beside the program in a release (expanders\build.ps1)
& (Join-Path $ProjectDir "expanders\build.ps1") (Join-Path $ProjectDir "build\expanders")

$VideoBuild = Join-Path $ProjectDir 'native/video/build-windows.ps1'
if (Test-Path $VideoBuild) { & $VideoBuild -Required:$RequireVideoHelper }
Write-Host "Built $JarFile"
