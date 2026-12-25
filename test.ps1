# test.sh のWindows版。テストの一覧と各テストのJVMオプションは test.sh から読み取る
# (test.sh にテストを足せば、こちらはそのままで同じテストが走る)。
#
# 使い方 (PowerShellから):
#   .\test.ps1                         # ビルドしてから全テスト
#   .\test.ps1 -Filter App68k          # 名前に App68k を含むテストだけ
#   .\test.ps1 -NoBuild -Filter Smoke  # 本体のビルドを省く (テストは毎回コンパイルする)
#   .\test.ps1 -StopOnFailure          # test.sh と同じく最初の失敗で止める
#   .\test.ps1 -TimeoutSeconds 300     # 1テストの制限時間 (既定 600秒。超えたら失敗として打ち切る)
#
# test.sh と違い、既定では失敗しても残りのテストを続け、最後に失敗したテストの一覧を出す。
# 各テストの出力は build\test-logs\<テスト名>.log に残る。

param(
	[string]$Filter = "",
	[switch]$NoBuild,
	[switch]$StopOnFailure,
	[int]$TimeoutSeconds = 600
)

$ErrorActionPreference = "Stop"

$ProjectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
if (-not $NoBuild) { & (Join-Path $ProjectDir "build.ps1") }
. (Join-Path $ProjectDir "tools\jdk.ps1")

$ClassesDir = Join-Path $ProjectDir "build\classes"
$TestClassesDir = Join-Path $ProjectDir "build\test-classes"
$LogDir = Join-Path $ProjectDir "build\test-logs"
$ClassPath = "$ClassesDir;$TestClassesDir"

# the tests are always compiled (build\test-classes may be left from another machine, without RunTest)
if (Test-Path $TestClassesDir) { Remove-Item -Recurse -Force $TestClassesDir }
New-Item -ItemType Directory -Force $TestClassesDir | Out-Null
$TestSources = Join-Path $ProjectDir "build\test-sources.txt"
Write-ArgFile $TestSources (Get-ChildItem (Join-Path $ProjectDir "tests\*.java")).FullName
Invoke-Native $Javac @("--release", "17", "-encoding", "UTF-8", "-cp", $ClassesDir, "-d", $TestClassesDir, "@$TestSources")
New-Item -ItemType Directory -Force $LogDir | Out-Null

# --- test.sh の java 実行行をテストの一覧にする ---
# "$java_command" <JVMオプション...> <クラス名> の行と、for t in A B C; do ... "$t" ... done のループを読む。
function Split-ShellWords([string]$Line) {
	$words = New-Object System.Collections.Generic.List[string]
	foreach ($m in [regex]::Matches($Line, '"[^"]*"|[^\s"]+(?:"[^"]*"[^\s"]*)*')) { $words.Add($m.Value) }
	return $words
}
$Tests = New-Object System.Collections.Generic.List[object]
$loopNames = $null
foreach ($raw in [System.IO.File]::ReadAllLines((Join-Path $ProjectDir "test.sh"), [System.Text.Encoding]::UTF8)) {
	$line = $raw.Trim()
	if ($line -match '^for\s+t\s+in\s+(.+?);\s*do$') { $loopNames = $Matches[1] -split '\s+'; continue }
	if ($line -eq 'done') { $loopNames = $null; continue }
	if (-not $line.StartsWith('"$java_command"')) { continue }
	$words = Split-ShellWords $line.Substring('"$java_command"'.Length)
	$options = @(); $class = $null; $stateVar = $null
	for ($i = 0; $i -lt $words.Count; $i++) {
		$w = $words[$i]
		if ($w -eq '-cp') { $i++; continue } # the class path is ours
		if ($w -match '^-') {
			# -Dhz.state.dir="$launcher_state" and the like: a scratch folder made (and removed) for the run
			if ($w -match '^(-D[^=]+)="?\$(\w+)"?$') { $stateVar = $Matches[2]; $options += "$($Matches[1])=@STATE@"; continue }
			$options += $w.Replace('"', '')
			continue
		}
		$class = $w.Replace('"', '')
	}
	if ($null -eq $class) { continue }
	$names = if ($class -eq '$t' -and $loopNames) { $loopNames } else { @($class) }
	foreach ($n in $names) {
		# a class that runs several times with other options keeps each log (as in test.sh: Name, Name-2, ...)
		$count = @($Tests | Where-Object { $_.Name -eq $n }).Count
		$label = if ($count -gt 0) { "$n-$($count + 1)" } else { $n }
		$Tests.Add([pscustomobject]@{ Name = $n; Label = $label; Options = $options; State = $stateVar })
	}
}
if ($Filter) { $Tests = @($Tests | Where-Object { $_.Name -like "*$Filter*" }) }
if ($Tests.Count -eq 0) { Write-Error "no tests match '$Filter'"; exit 1 }

# --- 実行 ---
function Quote-Arg([string]$a) { if ($a -match '[\s"]') { return '"' + ($a -replace '"', '\"') + '"' } return $a }
$failed = New-Object System.Collections.Generic.List[string]
# a test that cannot run on this machine says so with a "TEST SKIPPED: <reason>" line, a part of one with "TEST PART
# SKIPPED: <reason>" (tests/TestSkip.java): listed at the end, as in test.sh
$skipped = New-Object System.Collections.Generic.List[string]
$parts = New-Object System.Collections.Generic.List[string]
$started = Get-Date
Set-Location $ProjectDir
# test.sh と同じく、すべてのJVMを一時的なホームフォルダで動かす (HyperZebraの状態・仮想System Folder・ランチャーの履歴は
# そこに作られ、利用者のホームは読み書きしない。テスト自身の -Duser.home / -Dhz.state.dir はコマンドラインの後ろにあり優先される)
$TestHome = Join-Path ([System.IO.Path]::GetTempPath()) ("hz-test-home-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force $TestHome | Out-Null
$OldJdkJavaOptions = $env:JDK_JAVA_OPTIONS
# Java Preferences (Windows: the registry) ignore user.home, so the zoom, the translation of programs' texts and the 68K
# screen depth setting are pinned to their defaults as in test.sh
$env:JDK_JAVA_OPTIONS = (Quote-Arg "-Duser.home=$TestHome") + " -Dhz.zoom=1 -Dhz68k.translate=off -Dhz68k.depthpref=32 -Dhz.ide=false -Dhz.pointerwithin=false"
foreach ($t in $Tests) {
	$state = $null
	$options = @($t.Options)
	if ($t.State) {
		$state = Join-Path ([System.IO.Path]::GetTempPath()) ("hz-test-" + [guid]::NewGuid().ToString("N"))
		New-Item -ItemType Directory -Force $state | Out-Null
		$options = $options | ForEach-Object { $_.Replace('@STATE@', $state) }
	}
	# a temp folder (java.io.tmpdir) of its own, removed after the test as in test.sh: what the test or a stopped program
	# leaves there goes with it, and no test lists a system temp folder grown by earlier runs
	$tmp = Join-Path ([System.IO.Path]::GetTempPath()) ("hz-test-tmp-" + [guid]::NewGuid().ToString("N"))
	New-Item -ItemType Directory -Force $tmp | Out-Null
	# stdout/stderr を UTF-8 で残す (-Dstdout.encoding: Java 18+、それより前の JDK は無視する)
	# RunTest: a test that throws ends the JVM (its windows would otherwise keep it running until the time limit)
	$argList = @("-Djava.io.tmpdir=$tmp", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8") + $options + @("-cp", $ClassPath, "RunTest", $t.Name)
	$log = Join-Path $LogDir "$($t.Label).log"
	$err = "$log.stderr"
	Write-Host -NoNewline ("{0,-34}" -f $t.Label)
	$sw = [System.Diagnostics.Stopwatch]::StartNew()
	$p = Start-Process -FilePath $Java -ArgumentList (($argList | ForEach-Object { Quote-Arg $_ }) -join ' ') -NoNewWindow -PassThru -RedirectStandardOutput $log -RedirectStandardError $err
	$null = $p.Handle # keeps the exit code readable after the process ends
	$timedOut = -not $p.WaitForExit($TimeoutSeconds * 1000)
	if ($timedOut) { try { $p.Kill() } catch {} ; $p.WaitForExit() }
	$code = $p.ExitCode
	if (Test-Path $err) { Add-Content -Path $log -Value (Get-Content $err -Raw -Encoding UTF8) -Encoding UTF8; Remove-Item $err }
	if ($state) { Remove-Item -Recurse -Force $state -ErrorAction SilentlyContinue }
	Remove-Item -Recurse -Force $tmp -ErrorAction SilentlyContinue
	$secs = [math]::Round($sw.Elapsed.TotalSeconds, 1)
	if ($timedOut) { Write-Host "TIMEOUT ($TimeoutSeconds s)  -> $log" -ForegroundColor Red; $failed.Add($t.Label) }
	elseif ($code -ne 0) { Write-Host "FAILED (exit $code, $secs s)  -> $log" -ForegroundColor Red; $failed.Add($t.Label) }
	else {
		$skip = Select-String -Path $log -Pattern '^TEST SKIPPED: (.*)' -Encoding UTF8 | Select-Object -First 1
		if ($skip) { Write-Host "skipped ($secs s)" -ForegroundColor Yellow; $skipped.Add("$($t.Label): $($skip.Matches[0].Groups[1].Value)") }
		else {
			Write-Host "ok ($secs s)" -ForegroundColor Green
			Select-String -Path $log -Pattern '^TEST PART SKIPPED: (.*)' -Encoding UTF8 | ForEach-Object { $_.Matches[0].Groups[1].Value } |
				Sort-Object -Unique | ForEach-Object { $parts.Add("$($t.Label): $_") }
		}
	}
	if ($failed.Count -gt 0 -and $StopOnFailure) { break }
}

$env:JDK_JAVA_OPTIONS = $OldJdkJavaOptions
Remove-Item -Recurse -Force $TestHome -ErrorAction SilentlyContinue

$total = [math]::Round(((Get-Date) - $started).TotalMinutes, 1)
if ($skipped.Count -gt 0) {
	Write-Host ""
	Write-Host "Skipped on this machine:"
	$skipped | ForEach-Object { Write-Host "  $_" }
}
$partTests = @($parts | ForEach-Object { $_.Substring(0, $_.IndexOf(':')) } | Sort-Object -Unique).Count
if ($parts.Count -gt 0) {
	Write-Host ""
	Write-Host "Passed with parts not checked on this machine:"
	$parts | ForEach-Object { Write-Host "  $_" }
}
$note = ""
if ($skipped.Count -gt 0) { $note = ", $($skipped.Count) skipped" }
if ($partTests -gt 0) { $note += ", $partTests partly checked" }
if ($failed.Count -gt 0) {
	Write-Host ""
	Write-Host "$($failed.Count) of $($Tests.Count) test(s) failed$note ($total min):" -ForegroundColor Red
	$failed | ForEach-Object { Write-Host "  $_" }
	exit 1
}
Write-Host ""
if ($skipped.Count -gt 0) { Write-Host "All $($Tests.Count - $skipped.Count) test(s) that ran passed$note, of $($Tests.Count) ($total min)." -ForegroundColor Green }
else { Write-Host "All $($Tests.Count) test(s) passed$note ($total min)." -ForegroundColor Green }
