# Windows version of expanders/build.sh: builds Peeler.jar and jLHA.jar in build\expanders (the expanders MacArchives.java loads).
#   .\expanders\build.ps1 [output folder]
# Called by build.ps1; uses $Javac / $Jar / Invoke-Native / Write-ArgFile from tools\jdk.ps1.

param([string]$OutDir)

$ErrorActionPreference = "Stop"
$ExpandersDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectDir = Split-Path -Parent $ExpandersDir
if (-not (Get-Command Invoke-Native -ErrorAction SilentlyContinue)) { . (Join-Path $ProjectDir "tools\jdk.ps1") }
if ([string]::IsNullOrEmpty($OutDir)) { $OutDir = Join-Path $ProjectDir "build\expanders" }

$Work = Join-Path $OutDir ".work"
if (Test-Path $Work) { Remove-Item -Recurse -Force $Work }
New-Item -ItemType Directory -Force $Work | Out-Null

function Build-Expander([string]$Name, [string]$Main, [string]$Classes) {
	$Manifest = Join-Path $Work "$Name.mf"
	[System.IO.File]::WriteAllText($Manifest, "HyperZebra-Expander: $Main`nImplementation-Title: $Name`n")
	Invoke-Native $Jar @("--create", "--file", (Join-Path $OutDir "$Name.jar"), "--main-class", $Main, "--manifest", $Manifest, "-C", $Classes, ".")
}
function Java-Files([string[]]$Dirs) { ($Dirs | ForEach-Object { Get-ChildItem $_ -Recurse -Filter "*.java" }).FullName }

$Common = Join-Path $ExpandersDir "common\src"

# Peeler: StuffIt, Compact Pro, BinHex, MacBinary (UTF-8)
$PeelerClasses = Join-Path $Work "Peeler"
New-Item -ItemType Directory -Force $PeelerClasses | Out-Null
$Args1 = Join-Path $Work "peeler-sources.txt"
Write-ArgFile $Args1 (Java-Files @($Common, (Join-Path $ExpandersDir "peeler\src")))
Invoke-Native $Javac @("--release", "17", "-nowarn", "-Xlint:none", "-encoding", "UTF-8", "-d", $PeelerClasses, "@$Args1") -Quiet
Build-Expander "Peeler" "peeler.Peeler" $PeelerClasses

# jLHA: the library's own sources are Shift_JIS, the front end UTF-8; lha.properties goes into the jar
$JlhaClasses = Join-Path $Work "jLHA"
New-Item -ItemType Directory -Force $JlhaClasses | Out-Null
$JlhaSrc = Join-Path $ExpandersDir "jlha\src"
$Args2 = Join-Path $Work "jlha-library.txt"
Write-ArgFile $Args2 (Java-Files @((Join-Path $JlhaSrc "jp")))
Invoke-Native $Javac @("--release", "17", "-nowarn", "-Xlint:none", "-encoding", "Shift_JIS", "-d", $JlhaClasses, "@$Args2") -Quiet
$Args3 = Join-Path $Work "jlha-front.txt"
Write-ArgFile $Args3 (Java-Files @($Common, (Join-Path $JlhaSrc "jlha")))
Invoke-Native $Javac @("--release", "17", "-nowarn", "-Xlint:none", "-encoding", "UTF-8", "-cp", $JlhaClasses, "-d", $JlhaClasses, "@$Args3") -Quiet
Get-ChildItem (Join-Path $JlhaSrc "jp") -Recurse -File | Where-Object { $_.Extension -ne ".java" } | ForEach-Object {
	$Relative = $_.FullName.Substring($JlhaSrc.Length + 1)
	$Target = Join-Path $JlhaClasses $Relative
	New-Item -ItemType Directory -Force (Split-Path $Target) | Out-Null
	Copy-Item $_.FullName $Target
}
Build-Expander "jLHA" "jlha.JLha" $JlhaClasses

Copy-Item (Join-Path $ExpandersDir "peeler\LICENSE") (Join-Path $OutDir "LICENSE-Peeler.txt") -Force
Copy-Item (Join-Path $ExpandersDir "jlha\LICENSE") (Join-Path $OutDir "LICENSE-jLHA.txt") -Force
Copy-Item (Join-Path $ExpandersDir "README-release.txt") (Join-Path $OutDir "README.txt") -Force
Remove-Item -Recurse -Force $Work
Write-Host "Built $OutDir\Peeler.jar and $OutDir\jLHA.jar"
