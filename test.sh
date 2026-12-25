#!/usr/bin/env bash
set -euo pipefail

# ./test.sh [options] [name...]     builds, then runs the tests side by side and lists the failures at the end
#   name...          only the tests whose class name contains one of these (./test.sh Paint App68kDialog)
#   -j N, --jobs N   tests at a time (default: this machine's performance cores; HZ_TEST_JOBS); 1 runs them one by one
#   --no-build       use the classes already in build/classes (the tests are still compiled)
#   --timeout S      a test still running after S seconds is stopped and counts as failed (default 600; HZ_TEST_TIMEOUT)
# A test's output goes to build/test-logs/<test>.log.

project_dir="$(cd "$(dirname "$0")" && pwd)"
test_classes_dir="$project_dir/build/test-classes"
test_log_dir="$project_dir/build/test-logs"

test_jobs="${HZ_TEST_JOBS:-}"
test_timeout="${HZ_TEST_TIMEOUT:-600}"
test_build=1
test_filters=""
while (( $# )); do
	case "$1" in
		-j|--jobs) test_jobs="$2"; shift ;;
		-j*) test_jobs="${1#-j}" ;;
		--timeout) test_timeout="$2"; shift ;;
		--no-build) test_build=0 ;;
		-*) echo "usage: test.sh [-j jobs] [--no-build] [--timeout seconds] [name...]" >&2; exit 2 ;;
		*) test_filters="$test_filters $1" ;;
	esac
	shift
done
if [[ -z "$test_jobs" ]]; then
	test_jobs="$(sysctl -n hw.perflevel0.logicalcpu 2>/dev/null || nproc 2>/dev/null || echo 4)"
fi

if (( test_build )); then "$project_dir/build.sh"; fi

if [[ -n "${JAVA_HOME:-}" ]]; then
	javac_command="$JAVA_HOME/bin/javac"
	java_command="$JAVA_HOME/bin/java"
elif [[ -x "/opt/homebrew/opt/openjdk/bin/javac" ]]; then
	javac_command="/opt/homebrew/opt/openjdk/bin/javac"
	java_command="/opt/homebrew/opt/openjdk/bin/java"
elif [[ -x "/usr/local/opt/openjdk/bin/javac" ]]; then
	javac_command="/usr/local/opt/openjdk/bin/javac"
	java_command="/usr/local/opt/openjdk/bin/java"
else
	javac_command="$(command -v javac)"
	java_command="$(command -v java)"
fi

# The tests are self-contained: their fixtures are made in code or kept in tests/data (found from this folder), and every
# JVM runs with a scratch home folder of its own, so HyperZebra's state, the virtual System Folder with its extensions and
# fonts and the launcher's history are made there - nothing is read from or left in the user's own, and no test sees what
# another left (JDK_JAVA_OPTIONS reaches each java run; a test's own -Duser.home or -Dhz.state.dir comes later on its command
# line and wins)
cd "$project_dir"
# one scratch folder for the whole run, removed at exit (also after a failure or Ctrl-C): each JVM's scratch home and temp
# folder and the tests' state folders go in it, so nothing is left in the system temp folder
test_scratch="$(mktemp -d)"
trap 'rm -rf "$test_scratch"' EXIT
stop_tests() { trap - INT TERM; kill $(jobs -p) 2>/dev/null || true; wait 2>/dev/null || true; }
trap 'stop_tests; exit 130' INT
trap 'stop_tests; exit 143' TERM
rm -rf "$test_log_dir"
mkdir -p "$test_log_dir"
# macOS Java Preferences ignore user.home (RunTest keeps them in memory; a JVM a test starts itself still sees the user's), so
# the display zoom is pinned (actual size), translation of programs' texts is off for the tests (App68kTranslationTest turns
# it on itself) and the 68K screen depth setting is the default full colour (a 16-bit choice made colour-exact tests fail;
# unlike -Dhz68k.depth this leaves the automatic depth choices such as a compact Mac's 1-bit screen on); a game controller
# connected to this Mac is not read (its stick posts arrow keys, which moved the cards of window tests such as NavigationTest)
# -Dhz.theme=light: the machine's dark mode does not restyle the windows the tests look at (IdeTest turns it on).
# -Dhz.ide=false: the tests of the classic windows (info window, palettes) choose tools as the user does; IdeTest turns the IDE on
# -Dhz.pointerwithin=false: the screen's pointer resting over a test's card window sends no mouseWithin (PointerUI): it kept
# the message queue busy, and the tests' waits for it to empty ran out (NavigationTest took 10 minutes and failed)
test_java_options="-Dhz.zoom=1 -Dhz68k.translate=off -Dhz68k.depthpref=32 -Dhz.gamepad=false -Dhz.ide=false -Dhz.theme=light -Dhz.pointerwithin=false"

# Every test JVM runs as `java RunTest <TestClass>` in a scratch folder of its own, removed when it ends: what a test or a
# killed 68K program leaves there goes with it, and no test lists a system temp folder grown by earlier runs (a test's own
# -Djava.io.tmpdir comes later on its command line and wins). RunTest ends the JVM with exit code 1 when the test's main
# throws - its windows' AWT threads and a VM's threads would otherwise keep the JVM, and this script, waiting.
# The lines below stay "$java_command" <options> <TestClass>: test.ps1 reads them as its list of tests. Here $java_command
# only queues the test; the pool below runs it. A line that needs a folder for its test leaves it to the end of the run.
real_java_command="$java_command"
mkfifo "$test_scratch/slots"
exec 3<>"$test_scratch/slots"
for (( slot = 0; slot < test_jobs; slot++ )); do echo "$slot" >&3; done
test_started="$(date +%s)"
test_seen=" "
test_solo=()

# Stops the test (a process id) when the time limit is over; ends quietly when told to, sleep included
test_watchdog() {
	local sleeper=""
	trap '[[ -z "$sleeper" ]] || kill "$sleeper" 2>/dev/null; exit 0' TERM
	sleep "$test_timeout" & sleeper=$!
	wait "$sleeper"
	: >"$2/timed-out"
	kill -9 "$1" 2>/dev/null
}

# run_test_job <label> <java arguments...>: one test, one line of output and one line in the results
run_test_job() {
	local label="$1" dir pid watchdog="" status=0 started result
	shift
	dir="$(mktemp -d "$test_scratch/test.XXXXXX")"
	mkdir "$dir/home" "$dir/tmp"
	started="$(date +%s)"
	JDK_JAVA_OPTIONS="-Duser.home=$dir/home $test_java_options" \
		"$real_java_command" "-Djava.io.tmpdir=$dir/tmp" "$@" >"$test_log_dir/$label.log" 2>&1 </dev/null &
	pid=$!
	trap 'kill -9 "$pid" 2>/dev/null; [[ -z "$watchdog" ]] || kill "$watchdog" 2>/dev/null; exit 143' TERM
	test_watchdog "$pid" "$dir" >/dev/null 2>&1 &
	watchdog=$!
	wait "$pid" || status=$?
	kill "$watchdog" 2>/dev/null || true
	wait "$watchdog" 2>/dev/null || true
	started=$(( $(date +%s) - started ))
	# a test that cannot run on this machine says so with a "TEST SKIPPED: <reason>" line (tests/TestSkip.java)
	if [[ -e "$dir/timed-out" ]]; then result="TIMEOUT"
	elif (( status )); then result="FAILED"
	elif grep -q '^TEST SKIPPED: ' "$test_log_dir/$label.log"; then result="skipped"
	else result="ok"; fi
	rm -rf "$dir"
	printf '%-8s %4d s  %s\n' "$result" "$started" "$label"
	printf '%s\t%s\t%s\n' "$started" "$result" "$label" >>"$test_scratch/results"
}

run_test_java() {
	local name="" label skip=0 a filter wanted=1 slot
	local args=()
	for a in "$@"; do
		if (( skip )); then skip=0
		elif [[ -z "$name" ]]; then
			case "$a" in
				-cp|-classpath|--class-path) skip=1 ;;
				-*) ;;
				*) args+=(RunTest); name="$a" ;;
			esac
		fi
		args+=("$a")
	done
	if [[ -n "$test_filters" ]]; then
		wanted=0
		for filter in $test_filters; do [[ "$name" == *"$filter"* ]] && wanted=1; done
		(( wanted )) || return 0
	fi
	# a class that runs twice with other options keeps both logs
	label="$name"; slot=2
	while [[ "$test_seen" == *" $label "* ]]; do label="$name-$slot"; slot=$(( slot + 1 )); done
	test_seen="$test_seen$label "
	if [[ " $solo_tests " == *" $name "* ]] || (( test_jobs == 1 )); then
		test_solo+=("$label $(printf '%q ' "${args[@]}")")
		return 0
	fi
	read -r slot <&3
	( run_test_job "$label" "${args[@]}"; echo "$slot" >&3 ) &
}
java_command=run_test_java

# The tests that cannot share the machine run alone, after the others: they go by the keyboard focus or by real time on a
# script or 68K thread, or lay windows over the menu bar, and fail now and then when other tests load the machine
# (PaintDriveTest: the Patterns pop-up its bucket double-click shows closes when another test's window takes the activation)
solo_tests="NavigationTest HcShortcutKeysTest HcScriptEditorKeysTest CardRecordingSwingTest ScriptDialogAbortTest StackGuardLiveTest CardOverlayFocusTest MediaDocumentDropTest App68kOnScreenTest App68kStandardFileTest PaintDriveTest"

rm -rf "$test_classes_dir"
mkdir -p "$test_classes_dir"
"$javac_command" --release 17 -encoding UTF-8 \
	-cp "$project_dir/build/classes" \
	-d "$test_classes_dir" "$project_dir"/tests/*.java "$project_dir/tools/wasm-core/PlayerSim.java" "$project_dir/tools/wasm-core/Java2DGfx.java"
# HyperZebra HD is one folder on every platform (the VM's startup disk = the launcher's Open HyperZebra HD); 3.0.2's Windows/Linux one moves over
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" AppPathsBootVolumeTest
# The permission gate for files, the network, host programs and the microphone (the other suites run with
# -Dhz.sandbox=allow: they open temp files and local sockets that no user chose)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" SandboxTest
# What keeps a stack's virus out: Home and the settings in the gate, the known virus, the record of Home's code, safe XML parsers
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" StackGuardTest
# スタック個別設定(拡大表示・Command/Option/Controlのキー・フォルダ外へのアクセスの方針と許可した場所)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" StackSettingsTest
# HyperZebra's working files in one folder per run (<tmpdir>/HyperZebra/<pid>-<start>): removed at exit, a killed run's swept
# at the next start by its owner's pid and start time; nothing else in the temp folder touched
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" TempFilesTest
# old Deleted Files and assistants' old copies of stacks go to the Trash, nothing else
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" KeptFilesTest
# the launcher's Show in Finder on Windows: Explorer's /select with a space or a comma in the stack's path
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ExplorerSelectTest

# 表示言語: lang/*.po のカタログの形式、ファイルだけで足せる言語、地域の言語の代わり、以前の設定("Japanese")。
# lang/HyperZebra.pot(翻訳のテンプレート)が今のソースと日本語のカタログから作り直したものと同じか(違えば tools/i18n/i18n.sh pot)
"$javac_command" --release 17 -encoding UTF-8 -cp "$project_dir/build/classes" -d "$test_classes_dir" "$project_dir/tools/i18n/I18nTool.java"
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" I18nTest
# P1: the headless core's own text code against the JDK's: Unicode normalization, scripts and digests (NormCheck),
# the Mac OS charsets and Shift_JIS (CharsetCheck), the XML parser and writer (XmlCheck: the writers on random documents)
"$javac_command" --release 17 -nowarn -encoding UTF-8 -cp "$project_dir/build/classes" -d "$test_classes_dir" "$project_dir/tools/wasm-core/NormCheck.java" "$project_dir/tools/wasm-core/CharsetCheck.java" "$project_dir/tools/wasm-core/XmlCheck.java" "$project_dir/tools/wasm-core/MathCheck.java" "$project_dir/tools/wasm-core/FormatCheck.java" "$project_dir/tools/wasm-core/CoreMain.java"
"$java_command" -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" NormCheck
"$java_command" -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CharsetCheck
"$java_command" -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" XmlCheck
# the core's rint, ulp, fmod, IEEEremainder (HzMath: TeaVM's own differ) against the JDK's, bit for bit
"$java_command" -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" MathCheck
# the core's Double.toString and numberFormat rounding (HzNumbers: TeaVM's own differ) against the JDK's, text for text
"$java_command" -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" FormatCheck
# the web build's stand-ins for String methods (hzawt.HzFast, WasmRewrite points the core's calls there) against the JDK's
"$javac_command" --release 17 -nowarn -encoding UTF-8 -d "$test_classes_dir" "$project_dir/tools/wasm-core/classlib/hzawt/HzFast.java" "$project_dir/tools/wasm-core/FastCheck.java"
"$java_command" -Djava.awt.headless=true -cp "$test_classes_dir" FastCheck

"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HyperZebraRegressionTest
"$java_command" -ea -cp "$project_dir/build/classes:$test_classes_dir" WebJsonTest
# post … to URL …, get URL … with headers … (WebRequest): the data's bytes and type, the headers, redirects, a server's errors, refusals
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" WebRequestTest
# start task "fetchURL" / cancel task (ScriptTasks): a local server holding answers back, clicks and card changes meanwhile,
# each end once, cards/stacks left, the desktop's threads and the browser player's protocol (PlayerNet) giving the same messages
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ScriptTasksTest
# start task function (TaskFunction): a function of numbers as a task, the module (TalkWasmJvm) = the interpreter = the browser
# player's Worker protocol; refused functions with their line, cancel while computing, the module's speed
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ScriptTaskFunctionTest
# create closure / invoke closure (TalkClosure): values, captured values, diagnostics and their lines the same in the interpreter,
# the JIT and the code compiled ahead of time; the browser player's core with the fetch example (desktop tasks and the page's),
# expiry when the script is set again, the object deleted, the stack closed; unheld closures let go
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ClosureTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -Dclosuretest.aot=true -cp "$project_dir/build/classes:$test_classes_dir" ClosureTest
"$java_command" -ea -Djava.awt.headless=true -Dclosuretest.player=true -cp "$project_dir/build/classes:$test_classes_dir" ClosureTest
# Deep handler calls on small stacks (the browser): a new stack each few levels, or too much recursion before it overflows
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HandlerStackTest
# 正規表現関数 matchText / matchChunk / replaceText (TalkRegex)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" TalkRegexTest
# バイナリデータ(TalkBinary、LiveCode の構文): byte チャンク、binaryEncode/Decode、base64、compress、ダイジェスト、textEncode、
# open file … for binary read|write|update|append、URL "binfile:"、imageToArray/arrayToImage、その場で書き換える配列(LiveNode)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" TalkBinaryTest
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" UrlAddressTest
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" OpenXTalkSyntaxTest
# HyperTalk's log2, ln1, exp1, annuity and compound: the digits a small argument keeps, the special values (tests/hts/math-functions.test.hts)
"$java_command" -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HzCli test "$project_dir/tests/hts/math-functions.test.hts" --stack "$project_dir/tests/data/stacktext/Sample.hzb"
# A handler's arguments with array and dictionary literals: cut outside their brackets (tests/hts/collection-args.test.hts)
"$java_command" -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HzCli test "$project_dir/tests/hts/collection-args.test.hts" --stack "$project_dir/tests/data/stacktext/Sample.hzb"
# JSON both ways: ArrayToJSON, JSONToArray, the [minified|prettified] JSON of (TalkJson; tests/hts/json.test.hts)
"$java_command" -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HzCli test "$project_dir/tests/hts/json.test.hts" --stack "$project_dir/tests/data/stacktext/Sample.hzb"
# What runs the script: the [name of the] interpreter, the version of the interpreter, xionName/xionVersion (tests/hts/interpreter.test.hts)
"$java_command" -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HzCli test "$project_dir/tests/hts/interpreter.test.hts" --stack "$project_dir/tests/data/stacktext/Sample.hzb"
# Table chunks: cell, column, row, the columnDelimiter/rowDelimiter, split/combine by row|column (TalkTable; tests/hts/table-chunks.test.hts)
"$java_command" -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HzCli test "$project_dir/tests/hts/table-chunks.test.hts" --stack "$project_dir/tests/data/stacktext/Sample.hzb"
# delete other (a variable holding a sprite's long id, spriteHit's other) deletes that sprite; the platform of cell c,r of
# tileLayer2D … is the tile's property, also joined with && to other cells (tests/hts/sprite-tile-words.test.hts)
"$java_command" -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HzCli test "$project_dir/tests/hts/sprite-tile-words.test.hts" --stack "$project_dir/tests/data/HyperTalk Probe.hzb"
# a text shape set to new text, size or style takes its glyphs' size in the core (hz run, the player, the browser) as on the
# desktop, not 0.6 em a letter (tests/hts/text-shape-size.test.hts, on Prism Isles' title)
"$java_command" -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HzCli test "$project_dir/tests/hts/text-shape-size.test.hts"
# the number of card panels / card buttons / card shapes counts them also when a card is named "Panels", "Buttons" or "Shapes"
# (it was that card's number) (tests/hts/plural-count-card-name.test.hts)
"$java_command" -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HzCli test "$project_dir/tests/hts/plural-count-card-name.test.hts" --stack "$project_dir/tests/data/stacktext/Sample.hzb"
# OpenXTalk's last control, last group, group 2, control i of a long id in a variable, exists(), negative chunks in delete,
# delete file / folder in a stack from OpenXTalk; the same words in a HyperCard stack (tests/hts/oxt-words*.test.hts)
"$java_command" -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HzCli test "$project_dir/tests/hts/oxt-words.test.hts" --stack "$project_dir/tests/data/oxt/OxtWords.hzb"
"$java_command" -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HzCli test "$project_dir/tests/hts/oxt-words-hypercard.test.hts"
# operands left to right as in HyperCard J-2.3: a variable, element, chunk or random draw before a call is read before it,
# after it after it (any item of … && random(…) after set the randomSeed) (tests/hts/eval-order.test.hts)
"$java_command" -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HzCli test "$project_dir/tests/hts/eval-order.test.hts"
"$java_command" -ea -Djava.awt.headless=true -Dhz.zoom=1 -cp "$project_dir/build/classes:$test_classes_dir" PixelOverlayTest
# スタック保護: HyperCardのパスワードハッシュ、Private Accessの暗号化(読み込み・書き出し)、封印した_stack.xml、ユーザーレベル
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" StackProtectionTest
# スタックの保存の失敗: 書けるまで変更フラグを消さない、理由の表示、閉じるときの再試行・別の場所に保存・閉じるのをやめる
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" StackSavingTest
# 1ファイル形式のスタック(.hzb の ZIP、StackBundle): 作る・開く・書き戻す・止まった後の作業フォルダの復元・不正なエントリの拒否
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" StackBundleTest
# A stack in the text form for git opened by HyperZebra (StackBundle): put together into a working folder, written back as
# only the files that changed, git's files kept, a pull read again, unsaved changes recovered, passwords and conflicts refused
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" StackTextBundleTest
# スタックファイルのFinderアイコン(macOS): 変換元のカスタムアイコン(-16455)/icon.pngを'icns'にしてリソースフォーク+kHasCustomIconへ
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" StackFileIconTest
# File > Save a Copy…: pending edits written first, the whole .hzb copied (sealed files stay sealed), the stack keeps its file;
# runs the permission gate with scripted answers (no -Dhz.sandbox=allow)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" SaveACopyTest
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" PanelTest
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" BehaviorTest
# the script lint's warning for word -1 of x (HyperCard's ordinal code, not a count from the end) outside OpenXTalk stacks
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" NegativeChunkLintTest
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" NoEffectLintTest
# the Script Editor's checks never call what runs an error (exit to top, global (x), if … then repeat, 1to, if(, notes outside
# handlers, a built-in command a handler on the path keeps) and still find the real mistakes beside them
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ScriptLintFalsePositiveTest
# a chunk number that is not whole (char 2.7 of x) is HyperCard's "Expected integer here"; 2.0 and 4 / 2 are 2; OpenXTalk stacks as before
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" FractionalChunkNumberTest
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" PanelTemplateTest
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" ShapeTest
# SVGのアニメーション(SMILのanimate/animateTransform/animateMotion/set、CSSの@keyframes)をカードのタイムラインの動きにする
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" SvgAnimationTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ShapeHyperTalkTest
"$java_command" -Dhz.launcher=false -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" VisualEffectsTest
# 視覚効果(go)のコマのボタンと文字が、前後のカードウインドウと同じ見た目か(標準・デフォルト・ポップアップは画面のルック&フィールで描く)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" EffectFrameLookTest
# HyperTalkのJIT(TalkJit): ランダムなハンドラをインタプリタとコンパイルの両方で実行して同じ結果か、ハンドラの横取りやスクリプトの変更、中断
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" TalkJitTest
# 同じ比較を「Web用に書き出す」の事前コンパイル(TalkJitAot)で: 書き出し時にコンパイルしたコードだけで動かす
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -Dtalkjit.aot=true -Dtalkjit.cases=2000 -cp "$project_dir/build/classes:$test_classes_dir" TalkJitTest
# An expression ending in & or && (the rest a comment): the operator's error, the same every time, no Java text
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" ConcatEndTest
# そのコンパイラーを後からダウンロードする(WebAotBuild.install): ローカルのサーバーから、チェックサム違いは入れない
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" WebCompilerDownloadTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" TalkWasmTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" TalkWasmStatementsTest
# ブラウザのプレーヤーのカードは、worker が描いた画素をそのままの数で見せる(ページの大きさと worker のキャンバスの丸めが同じ): 行が1本抜けると文字が欠ける
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CardFitTest
# 同じ比較をデスクトップの変換(TalkWasmJvm: 同じWasmモジュールをJVMのクラスに)で。Node不要、すべてのモジュールが変換できること
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -Dtalkwasm.jvm=true -Dtalkwasm.jvmstrict=true -cp "$project_dir/build/classes:$test_classes_dir" TalkWasmTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -Dtalkwasm.jvm=true -Dtalkwasm.jvmstrict=true -cp "$project_dir/build/classes:$test_classes_dir" TalkWasmStatementsTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -Dtalkwasm.jvm=true -Dtalkwasm.jvmstrict=true -cp "$project_dir/build/classes:$test_classes_dir" TalkWasmLoopsTest
# デスクトップの画像ピクセルのループ: TalkJitがコンパイルしたハンドラーからTalkWasmLoopsのモジュールへ。インタープリターだけと同じ結果
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" TalkWasmJvmTest
# 数の配列(TalkNumbers): 要素の文字列(numberFormatの6桁)を数から作るのがインタープリターと同じ、要素の変更・行の入れ替え
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" TalkNumbersTest
# 配列の復号キャッシュ、the milliseconds、ミリ秒単位のwait
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ScriptSpeedTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ShapeInfoTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ShapeToolTest
# 情報ウインドウ: 左の部品一覧(重なり順・非表示・背景)と右の共通欄、一覧とカードの選択の連動、部品のクリックでツールを切り替える設定
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PartInfoNavigatorTest
# パネル内の部品のドラッグ(LiveCode の group と同じ): パネル全体、Select Parts in Panels なら部品だけ、Option-ドラッグは複製だけ
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PanelDragTest
# シングルウインドウIDE: 利用者のツール選択だけで切り替わる、スクリプトから見えるカードウインドウ、部品ツリーとインスペクタ、ペイント、タブ、ブラウズ(IDE で遊ぶ)と編集モード
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" IdeTest
# 編集画面: キーの値の欄は打ったキーだけに付く、IDEのタブでも削除・Delete・b/nがキーに効く(タイムライン)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" TimelineKeyFieldsTest
# 編集画面: スプライトの名前・値は、打ってから別のスプライトを選んでも打った方に付く
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" SpriteFieldsTest
# 編集画面: カード・バックグラウンド・スタックの情報の変更が保存され、取り消し・やり直しできる
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" InfoWindowSaveTest
# 編集画面: 適用していない編集は確認なしに消えない(閉じる・別のものを選ぶ・スタックを閉じる)、シェーダとペイントのレイヤーの削除の取り消し
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" UnappliedEditsTest
# 編集画面: 開いて閉じるだけでは値が変わらない(シェイプ情報、フォント、パネルのデータ、変数ウォッチャー)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" OpenCloseKeepsTest
# 編集画面: Option-ドラッグの複製がすべての設定を持つ、部品のない所のOption-クリックは何も作らない
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PartCopyTest
# 編集画面: メニュー・情報ウインドウ・フィルター・描画モードがどの言語でも同じ命令になる
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" MenuLanguagesTest
# 編集画面: ペイントのレイヤー一覧で選んだ行が描くレイヤーになる、色の変換は1度だけ掛かり閉じれば元のまま、エンボスの設定がどれも絵に効く
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PaintWindowsTest
# 編集画面: タイル・アクション・ピクセル効果・粒子の欄に打ったものは打った相手に付き、使われている名前は断る、タイムラインの軌道の設定は今の軌道で開く
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" EditorFormsTest
# 編集画面: アイコンの空のID・使われているIDを断る、文字列は名前だけ変えても本文のバイトが変わらない、長い音の波形
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ResourceEditorsTest
# 編集画面: スタック情報で変えた名前がファイル名になり開き直しても残る(履歴・ドック・設定・スクリプトの履歴も続く、取り消し)、大きすぎるカードサイズを断る
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" StackNameTest
# 編集画面: スプライトの新規・削除・名前・値・テンプレートを取り消し・やり直しできる(走っているカードが作ったものはそのまま)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" SpriteUndoTest
# 編集画面: 小さな窓(サイズ・ホットスポット・拡大縮小・文字コードなど)が開いた編集画面の上に出る、キャンセルの訳、Escと閉じるボタン、ありえない大きさ、失われる文字を先に知らせる
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" SmallWindowsTest
# 編集画面: 2つ開いた窓がそれぞれの取り消しを持つ、変数の打ちかけの値と列幅が残る、一覧がスタックに追従、ボタンのメディアの窓、位置の1つだけの変更、シェーダの打鍵の取り消し、ピクセル効果の改名
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" EditorWindowsTest
# 編集画面: レイヤーの設定・空間表示の取り消し、サウンドの「適用」は音階も、矩形の選択範囲の逆転
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" EditorUndoTest
# タイルマップエディタ: IDE のタイルの道具、パレット・層・性質の欄、ペン・四角・塗りつぶし・消しゴム・スポイト・範囲、取り消し、地形、鍵、見え方
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" TileEditorTest
# シェイプのスクリプト: the script、保存、ブラウズツールのマウスメッセージ(描いている部分への当たり判定・メッセージパス)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ShapeScriptTest
# The desktop's sprite layer: one view among the card's parts, drawn, the mouse only on sprites, spriteLayer (SpriteView)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" SpriteSwingTest
# シェイプとボタン・フィールドの共通の重なり順(表示、Bring Closer/Send Farther、削除、保存、Undo)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ShapeLayerTest
# シャドウのフィールド: 枠と影の形がHyperCardと同じ(実機で計測)、影の欠けた角は描かない、影は黒
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ShadowFieldTest
# Chicago/Charcoal/Osaka の $11-$14 (⌘ ✓ ◆ アップルロゴ) をボタン名・フィールドで描く。ロゴのないホストフォントでは図形で描く
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ChicagoAppleGlyphTest
# アクセシビリティ: ボタン・フィールドの名前(名前→ツールチップ→内容→「カードボタン N」)、説明、役割。Swing部品のAccessibleContextも同じ
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" PartAccessTest
# 表のフィールド(tableStyle):タブ区切りテキスト=表、プロパティ、選択、並べ替え・セル編集がテキストへ書き戻ること、保存
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" FieldTableTest
# アウトラインのフィールド(outlineStyle): JSON・タブ字下げのテキスト=木、開いた項目の保持、選択(selectedLine/selectedPath)、見出しの編集、保存
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" FieldOutlineTest
# スタック個別設定の速度制限: 保存した速さ、文と再描画の当時のHyperCard相当の時間、XCMDの68K VMの速さ、TTalkのフック
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" StackSpeedTest

# カード移動・別スタックへの go / go home / push / pop / lock messages / find / select (画面が必要)
# (-Dhz.launcher=false: ランチャーを出さず、一時スタックをユーザの履歴に残さない)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" NavigationTest
# the keys of the HyperCard User's Guide (1988) ch. 7 in the card window: menu keys, browsing, text keys, paint keys (screen)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" HcShortcutKeysTest
# HyperCard's keys in the script editor and its debugger (HC 2.4's script editor menus): Find Selection, Check Syntax, Enter,
# Option-Return, Tab; Command-S/I/T/G/A as Step, Step Into, Trace Into, Go, Abort while the debugger has a script (screen)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" HcScriptEditorKeysTest
# warnings while scripts run (TalkWarnings): kept by line and counted, the JIT's loops the same, the Script Editor's marks,
# forgotten after an edit above them; hz run --warnings (screen)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" TalkWarningsTest
# P1 S6: the headless core's menus (PlainMenus, StandardMenuTable) answer a menu script as the card window's real menus do
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" CoreMenusTest
# P1 S5: the headless core's click at (the part found on the model) sends what the desktop's does
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" CorePointerTest
# P1 S10: the headless core (CoreMain, what the browser build runs) runs the Probe stack: the same log with its own
# platform and the JDK's, from the .hzb folder and from the packed file
"$java_command" -ea -cp "$project_dir/build/classes:$test_classes_dir" CoreHeadlessTest
# The command line (hz run, hz test: src/cli) as CI runs it: exit codes, output, failure places, JUnit/TAP, time limit,
# fresh stack per test, the stack file never written
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzCliTest
# hz mcp (HzMcp): the MCP server for AI assistants, as a client runs it: structure, scripts read/changed with problems, runs,
# clicks, screenshots, reset, saving only the scripts (history kept) or the whole copy, a packed .hzb
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpTest
# hz mcp save_stack mode all on a single-file .hzb: one stored mimetype entry first (not "duplicate entry: mimetype"), opens again
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpPackedSaveTest
# hz mcp's new_stack and authoring tools (new_card, delete_card, new_part, delete_part, set_properties): parts made with
# properties and scripts, per-card background text, run-made objects refused, reset keeps the changes, save_stack "changes"
# writes the tools' changes and not what runs did, Stack Backups copy before an existing stack's cards are first written
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpAuthoringTest
# parts and shapes made in a run or by hz mcp: each over those before it; a textFont not in the font table kept by a save
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" NewPartFontLayerTest
# hz mcp's 3D tools kept as changes: models, an emitter and a moved node written by save_stack and done again by reset_stack
# with the node ids (and a shop sign's button id) the tools gave, after runs took ids first; a change to a run-made node not kept
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcp3DSaveTest
# hz mcp's new_part/delete_part for shapes, panels, sprites, tile and picture layers, 2D emitters and tilesets, kept with
# their ids after a run took ids first
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcp2DSaveTest
# hz mcp's import_media kinds (cursor, font, GIF and movie on a button, 3D model with its licence), import_package (list, a
# folder, one file of a ZIP into the background, no licence refused) kept by save_stack with their keys; export_stack as a
# HyperCard stack, for the web and as the Apple app's project; export_movie of a card timeline as a GIF (needs FFmpeg)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpImportExportTest
# hz mcp's debug_run (breakpoints at a line and a handler's start with a condition, calls, variables, watch, trace, an
# error's variables, stopAtHit) and profile (handlers, lines); copy_part, copy_card, move_card, set_layer, set_timeline,
# set_behavior, set_menus and paint kept by save_stack "changes" and after reset_stack
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpDebugAuthoringTest
# hz mcp's media tools (list_media with what uses each, delete_media refused while used, rename_media with the parts
# following, export_media) and text and card tools (get_text, set_text_style, replace_text, sort_cards, mark_cards), kept by
# save_stack "changes" and after reset_stack
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpMediaTextTest
# hz mcp's translations (get_translations' missing texts, set_translations editing Languages/<tag>.po, screenshot in a language),
# Individual Stack Settings (read as the app wrote them; changed only through the app) and extensions (official and installed
# ones added, carried and removed; installing only through the app), kept by save_stack "changes" and after reset_stack
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpLanguagesTest
# hz mcp's script history (get_script_history: kept under the stack file as the app keeps it; restore_script: a version, a whole
# save) and touch (tap, swipe, pinch, long press, fingers apart, the first finger as the mouse, the touch controls held)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpHistoryTouchTest
# hz mcp's file maintenance (unpack_stack, pack_stack, get_stack_text, check_stack, migrate_stacks: never over the open stack)
# and extension making (make_extension checked, packed unsigned, used; add_extension {file} only for one made here;
# update_extensions to the newest installed in range), kept by save_stack "changes" and after reset_stack
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpFilesExtTest
# several stacks in hz run, hz test and hz mcp: a stack left keeps its changes for the session (go back too), the stacks
# the scripts reach are found beside the stack and read from copies (nothing written beside the user's stacks); hz mcp
# follows a run to another stack (looks and runs there, changes and saves wait until it is back)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMultiStackTest
# hz mcp's list_changes/undo_change (a script, a shader, a card left out), save data (get/set/delete_save_data: the scripts
# read it at once), check_access (unnamed, sameName, lowContrast, small) and a recording (read_recording, resume_recording)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpChangesSavesTest
# hz mcp's play with inputs at times (a key held, pressed, a click), hover (mouseEnter/Within/Leave; the pointer stays and
# goes to what click clicks), film (a sheet, frames, a GIF written beside the stack) and the sounds a run made heard
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpPlayInputTest
# hz mcp's debugger that pauses (debug_start/step/evaluate/stop), rename_symbol, search_stacks, make_recording and check_web
# (when a Chrome and the web player are here)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpDebugRenameTest
# hz mcp's protocol additions (a ping during a run, cancel, progress, resources, prompts) and run_tests, search_reference,
# godot_check/export/import, type_text/press_keys/drag/double_click, convert_hypercard (a HyperCard stack HomeStackTest makes)
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpMoreToolsTest
# hz mcp's shaders (SHADER-SPEC-ja.md §5.4, H2's finish): a pulsing red rim made from text, its mistake's line, seen in a
# screenshot, changed to blue, kept over a reset, saved with the scripts, given up
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpShaderTest
# hz mcp with sprites, panels and 3D nodes' scripts (listed, read, changed, saved), play (stepFrame ticks, keys held, a send in
# time), save data kept out of the player's folder, stacks with a password (Private Access: its password; saved sealed again)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpGameTest
# bugs found by using hz mcp as an assistant does: cards named "Back Cover" or not there, a part of another card clicked, equal
# changes taken back one at a time, save_stack after the scripts went to another stack and back, save_stack "all" in the history
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzMcpFixesTest
# hz mcp --attach on the stack open in the app (LiveLink, LIVE-LINK-SPEC-ja.md): off until Script Editor > File > Allow AI
# Assistant Connections, the connection file the user's alone, HTTP and a wrong token turned away, asked once per assistant;
# set_script in the open tab, in the history and written by the autosave, the user's unsaved edit kept; go_card, screenshot
"$java_command" -ea -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" LiveLinkTest
# The text form of a stack for git (StackText): split into .xml/.hts/.txt files and put together into the same XML, which
# reads as the same stack; edited files reach the XML, defaults and counts left out, paths out of the stack refused
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" StackTextTest
# The stack file format's versions (FORMAT-VERSIONING-SPEC-ja.md): a later HyperZebra's elements kept and written back at
# every level; a higher format or an unknown need opens read-only and is never written
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" FormatCompatTest
# hz migrate: old stacks (a folder and a stack file) converted in place with copies kept first; current and newer ones untouched
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HzMigrateTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" StackText3DTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" ModelErrorTextTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Script3DSyntaxTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" MapTexture3DTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" PackedStackFiles3DTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Physics3DTest
# the pairs a step tries (sweep and prune): those every pair tried found, in the same order (the motion stays the same)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" Physics3DPairsTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Physics3DMoreTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Soft3DTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" MeshoptTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Physics3DSceneTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Sound3DTest
# 音のチャンネル (SOUND-MIXER-SPEC-ja.md): 重なり、looping の入れ替えと with fade、volume・muted・tween、待つ語、16 個と 30 ミリ秒、3D の音、
# 番号の列、別のカード・pause game・閉じる、エラー、HyperCard のスタック。デスクトップのミキサーと動画の波形(段・落ち込み・同じ大きさ)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" SoundChannelTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" SoundMemoryTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" SoundFxTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" SoundToolsTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Panorama3DTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" ApmpVideoTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" SpatialMediaTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" CameraTrackTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Scene3DReadBackTest
# hz unpack / pack / cat / check: the text form on the command line, and what check finds after a merge
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzStackTextTest
# Stacks as Godot projects and back (GodotExport, GodotReturn, GodotScriptCompiler, hz godot); with a Godot (HZ_GODOT) also opened in it
# (its steps in parts of about the same length, side by side: GodotInteropTest.STEPS says which step is in which part)
"$java_command" -ea -Djava.awt.headless=true -Dhz.godot.part=0 -cp "$project_dir/build/classes:$test_classes_dir" GodotInteropTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.godot.part=1 -cp "$project_dir/build/classes:$test_classes_dir" GodotInteropTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.godot.part=2 -cp "$project_dir/build/classes:$test_classes_dir" GodotInteropTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.godot.part=3 -cp "$project_dir/build/classes:$test_classes_dir" GodotInteropTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.godot.part=4 -cp "$project_dir/build/classes:$test_classes_dir" GodotInteropTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.godot.part=5 -cp "$project_dir/build/classes:$test_classes_dir" GodotInteropTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.godot.part=6 -cp "$project_dir/build/classes:$test_classes_dir" GodotInteropTest
# P2: the browser player's loop (PlayerLoop through PlayerSim): real clicks send what click at does, typing, wait, answer/ask,
# input while a handler runs, Command-period, idle every 1/60 s
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerTest
# 家計簿 in the player vs HyperCard J-2.3: Japanese dates (no leading zeros, abbr date, no 31 November, empty = 0 seconds), held
# mouseStillDown with wait 5 (tick-aligned waits), set scroll to 32000 stops at the text's end, Return in an autoTab field
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" KakeiboPlayerTest
# Year Calendar 2.1: the selection after select word … of a locked field (a clicked day), go home with no Home stays
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" YearCalendarPlayerTest
# HyperWrite: select <handler function>() (its menus' select peekGlobal()), doMenu "Bold" toggles the selected text's style,
# domenu "copy text" / "paste text"
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HyperWritePlayerTest
# DiskLibrary: a locked list field's selection drawn, click at into an unlocked field puts the insertion point there, typing
# never changes a locked field that select gave the selection; the 68K File Manager's "/" is Macintosh HD, a volume inside
# another is not one of its folders, the player's _unpacked copy of a stack stays out of folder walks
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" DiskLibraryPlayerTest
# ask file / answer file in the player: names in the stack's folder, Replace?, the files listed by type, Upload…, keepFile
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" PlayerFileDialogsTest
# Import/Export Tools: the 68K player's relative files and answer file's list are beside the packed .hzb, not in _unpacked
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" PlayerUnpackedFilesTest
# print card / field / expression as pages for the browser's print dialog, open printing as one job, doMenu "Quit HyperCard"
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" PlayerPrintTest
# speak and its voices through the page's speech, stop speech, the speech, beep, dial's tones
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" PlayerSpeechTest
# create stack, New Stack… and Open Stack… in the player, the watchers' properties, selectedButton of a family without "the"
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" PlayerNewStackTest
# the player keeps the decoded pictures of the cards shown lately only (a stack of 800 picture cards filled 600 MB)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" RecentPicturesTest
# P4-3: a stack's 68K externals in the player with the browser's parts of the 68K VM (keys, button, events while it runs)
"$java_command" -ea -Djava.awt.headless=true -Dhz.portable68k=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayer68kTest
# SFPutFile, SFGetFile and the Printing Manager of 68K externals in the player: the page's dialogs, Save to Computer…, two pages
"$java_command" -ea -Djava.awt.headless=true -Dhz.portable68k=true -cp "$project_dir/build/classes:$test_classes_dir" PlayerExternalFiles68kTest
# the card's 3D composed by the page in that player too, with and without an external's drawing over the card
"$java_command" -ea -Djava.awt.headless=true -Dhz.portable68k=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerCompose68kTest
# the Web export of a classic application (step 1): HelloApp run alone by ClassicPlayer with the browser's parts of the 68K VM:
# its window and menu bar on the player's screen, File > Quit from the menu drawn there, 'q' typed while it waits in WaitNextEvent
"$java_command" -ea -Djava.awt.headless=true -Dhz.portable68k=true -cp "$project_dir/build/classes:$test_classes_dir" ClassicPlayerTest
# step 2: two windows (front/back, title-bar drag, close boxes), a modal dialog, direct screen writes under a window, a program
# that never waits (SndPlay heard, screen memory written outside any window, Button() gets the click)
"$java_command" -ea -Djava.awt.headless=true -Dhz.portable68k=true -cp "$project_dir/build/classes:$test_classes_dir" ClassicPlayerAppsTest
# the JPEG, GIF and PNG files of the browser's 68K parts (no ImageIO there) against the JDK's
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" BrowserPictureCodecsTest
# step 4: the menus the player draws (drag, click, submenu, keys, pop-up), zoom and size box, GetColor, cursor, beep, accented
# letters, a hidden menu bar; _Launch beside the launcher and in its place; a compact Mac's program on 512 x 342 at 1 bit
"$java_command" -ea -Djava.awt.headless=true -Dhz.portable68k=true -cp "$project_dir/build/classes:$test_classes_dir" ClassicPlayerUiTest
# the Communications Toolbox there: a program that walks the serial ports until NIL, as HyperCard 2.4 does at its start, and a VM without one
"$java_command" -ea -Djava.awt.headless=true -Dhz.portable68k=true -cp "$project_dir/build/classes:$test_classes_dir" ClassicPlayerCommToolboxTest
# QuickTime's components there: a tune and notes on the player's small synthesizer, the graphics importers' PNG and GIF
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz.portable68k=true -Dhz.appledouble=true -cp "$project_dir/build/classes:$test_classes_dir" ClassicPlayerQuickTimeTest
# a program that moves the pointer itself (mouse look): the page's pointer lock, the edges, the hand's movement
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz.portable68k=true -Dhz.appledouble=true -cp "$project_dir/build/classes:$test_classes_dir" ClassicPlayerMouseLookTest
# a palette animation there: no window's pixels change, the page is painted again
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz.portable68k=true -Dhz.appledouble=true -cp "$project_dir/build/classes:$test_classes_dir" ClassicPlayerPaletteTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.portable68k=true -Dhz.appledouble=true -cp "$project_dir/build/classes:$test_classes_dir" ClassicPlayerFilesTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.portable68k=true -Dhz.appledouble=true -cp "$project_dir/build/classes:$test_classes_dir" ClassicAppWebExportTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.portable68k=true -cp "$project_dir/build/classes:$test_classes_dir" ClassicPlayerPpcTest
# its busy variant with its code compiled ahead of time as the web export does (PpcAot regions placed where the CFM loads it)
"$java_command" -ea -Djava.awt.headless=true -Dhz.portable68k=true -cp "$project_dir/build/classes:$test_classes_dir" ClassicPlayerAotTest
# CarbonLib in the browser: the Carbon tests' bodies as Carbon programs in ClassicPlayer with the browser's parts
"$java_command" -ea -Djava.awt.headless=true -Dhz.portable68k=true -Dhz.appledouble=true -cp "$project_dir/build/classes:$test_classes_dir" ClassicPlayerCarbonTest
# Colorizing HyperCard in the player: ColorizeHC's CopyBits patch draws at unlock screen, at the end of a handler that left the
# screen locked and at a go while locked (the locked picture is no bare card); GetColor's colour dialog, PopUpMenuSelect's list
"$java_command" -ea -Djava.awt.headless=true -Dhz.portable68k=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerColorizing68kTest
# palette "Navigator" (HyperCard's own), show groups underlines group text, Geneva bold button names smeared, a word across a
# style change wraps whole
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerColorizingTest
# a field's lines kept while nothing they are made of changes (CardRenderer.fittedLayout): text, size, style runs, width, a second
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerLayoutKeepTest
# HyperCard 2.4's built-in Movie XCMD in the browser 68K player (MovieWindows, MoviePlayer68k): open movie, movie N, play/pause/
# currTime/loop on the player's clock, clicks, close, a sound-only movie through the mixer
"$java_command" -ea -Djava.awt.headless=true -Dhz.portable68k=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerMovieTest
# HyperCard's Picture and Palette windows in the player: open, show/hide, loc/rect, clicks, buttons, drag, close
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerPictureTest
# Clicks in fields in the player: clickLine/clickChunk/clickText, select the clickLine, a list field's line
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerClickTextTest
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerCursorTest
# 3DCar: frames at most every 16 ms while a button is held (mouseStillDown at every turn), the card's own colour inside a 68K
# external's drawing is drawing (no outlines of the card's parts through it)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerFramePaceTest
# A stack's speed limit in the player (Export for Web's data-mips): paced loops, card changes and redraws, idle 40 a second
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerSpeedTest
# Earth 〜魔法の水晶〜: a key typed ahead goes to the card shown when it is taken; a pop-up's press is no mouseClick
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerTypeAheadTest
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerTickClickTest
# The Extension Kit sample's finds: the click that leaves a field with a closeField handler, a click while idle runs, a pop-up's
# menu in the stack's language, URL "file:…" and "binfile:…"
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerFieldClickTest
# Sedit3.1: textArrows in the player's open field move the insertion point (Shift extends; up/down a line), not the card
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerTextArrowsTest
# Palettes floating over the web page (outside the card), pictures on the card
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerFloatingPaletteTest
# drag with the button/field tool in the player: Command-drag makes a part, a drag moves one
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerToolDragTest
# the player's Tool menu (paint menu bar, items it lacks off) and the button/field tools by the mouse (HzAuthTool)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerToolMenuTest
# HyperCard's paint tools in the player (HzPaint): tools, Paint menu, clipboard picture, mouse painting, kept as PNG
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerPaintTest
# import paint in the player (HzPaint.importPicture): from an array of pixels, arrayToImage's data, PNG over the picture,
# the selection with a paint tool; each frame of a computed animation shown
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerImportPaintTest
# DoodlePaint 1.0's buttons in the player: painting while the mouse is down (brush with pattern 12, rubber-band square by
# drag/Select/Clear Picture), another card and back, Select All + Cut Picture
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerDoodlePaintTest
# KStealKeyX in the player (HzKStealKeyX, the desktop's rules): the keys the page holds, as Mosslight RPG Engine reads them
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerKeysTest
# A button's scale icon (keep aspect ratio) in the player's CardRenderer, as the desktop draws it (Mosslight RPG Engine's maps)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CoreScaledIconTest
# File icons: staging, format conversion, portable storage and rendering after Web export
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" MediaImportTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" MediaLinkTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" BehaviorPlayerTest
# Panel templates in the player core: a stepper inserted twice and on the background, clicked independently, saved, reopened,
# missing references diagnosed with nothing left, exported for the Web and run there
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" PanelTemplatePlayerTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" GifAnimationTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" TimelineTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" TimelineSoundPathTest
# The built-in official extensions (Timelines, Pixel Editing): their words, declaration on use, refused undeclared in the web
# player, players that do nothing, the web player's WebExtensionSet
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" BuiltInExtensionsTest
# Third-party extensions: ranges, declaration and lock, carried and stored packages, words, module, signatures and pinning,
# a registry, the Sandbox cap of an extension's permissions
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" ThirdPartyExtensionsTest
# hz keeps an extension to its permissions too: open file, URL "file:…", delete file, the script of the stack
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HzExtensionPermissionTest
# 2D physics (Physics2D, box2d.wasm in WasmVm): falls, collide2D, card leave/return, old words, declaration, Export for Web
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" Box2DTest
# 2D physics' words beyond falling: joints, triggers, groups, walls, pushes, forces, queries, blast, grab, the character
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" Physics2DTest
# The Box2D world on a card the game loop runs: its ticks step it, pause game and editing hold it (SPRITE-GAMELOOP-SPEC-ja.md §5.2)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" Box2DLoopTest
# The 3D drawing base: arithmetic, primitives, the software renderer, and the same pictures on the graphics card (wgpu:
# Metal / Vulkan) when there is one (3D-BASIC-SPEC-ja.md)
"$java_command" -ea -Djava.awt.headless=true --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Render3DTest
# the 3D picture's bloom: the faster one (dark pixels and faint glow skipped, on all cores) gives the plain one's pixels
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" Post3DBloomTest
# a blendingMode drawn by Java2D (BlendComposite, its premultiplying from tables): the plain way's pixels
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" BlendCompositeTest
# a see-through button (blendingMode blend) in the card window: whole over the card as the card renderer draws it, every style
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ButtonBlendSwingTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -Dhz.zoom=2 -cp "$project_dir/build/classes:$test_classes_dir" ButtonBlendSwingTest
# outlined text from its kept picture: an opaque colour's pixels as drawn on the card, a see-through one's within 3
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" OutlineTextPicturesTest
# The 3D scene part: create scene3D and its nodes, properties, clicks as rays to the model under the pointer (the door and the
# key), the 3D functions, delete, the picture, saved and opened again
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Scene3DTest
# Nodes found by name, number and id through the part's lookup index, as a search from the first node finds them
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Scene3DLookupTest
# Hit tests made cheaper (bounding-sphere shortcut, pickable lookup, last hit kept): the same hits as every triangle tested
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Pick3DFastTest
# The graphics card's copies kept between frames: shared primitive geometry, bind groups by texture set, the sweep
"$java_command" -ea -Djava.awt.headless=true --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Gpu3DCacheTest
# A 3D scene's shape picture in the player copied from the scene's picture: the same pixels as drawn and read back
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" ScenePixelsTest
# glTF import: the reader on files made in the test (transforms, strips, sparse, textures, refusals, .gltf packed into .glb),
# create model3D … from file, the stack's assets/3d copy, material3D slots, saved and opened again
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" GltfTest
# glTF animation: node clips (linear, step, cubic), skins and morph targets posed on a mesh of the model's own; play animation …
# [looping], stop animation, the clip time on the player's clock, animationEnd3D, clicks on the moved model, saved and opened again
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" GltfAnimationTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Walk3DTest
# A camera3D that follows (FOLLOW-CAMERA-3D-SPEC-ja.md): the sums alone (the same path at 20 to 144 steps a second, behind it,
# bounds, deadzone, look ahead), then the follow… properties, set aside by a script and taken up again, a point, no shake in the
# picture whatever moves what it follows and whatever the screen's rate, saved and read again
"$java_command" -ea -cp "$project_dir/build/classes:$test_classes_dir" FollowView3DTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Follow3DTest
# stage 2 (§3.3, §4.2): walls and what counts as one, the hero hidden too near, the stick and a drag turning it (no mouseUp
# after a drag), back behind, cameraVector3D, turnToWalk, saved
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Follow3DWallsTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Follow3DSwitchTest
# stage 4 (§8): a SpringArm3D's camera and Phantom Cameras from Godot as cameras that follow, Cinemachine from Unity said
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Follow3DImportTest
# the 3D editor's guides for a camera that follows: the point it looks at, the arm, the followBounds box and its handles
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Follow3DEditTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" CooldownTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Battle3DTest
# Meshes a script builds: vertices, triangles, slots, normals and UVs, the .glb they are saved as; create model3D … from mesh,
# add vertex / add triangle, the vertices and triangles properties, clicks, saved and opened again
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" ScriptMeshTest
# Textures and specular from scripts: checker, picture files and image data kept under assets/3d, textureFromImageData3D,
# smooth and repeat, a material3D slot's texture over a file's, specular; saved and opened again
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Texture3DTest
# A background's 3D scene: on every card of the background, each card's own position, rotation, scale and visible, the
# shared material and script, editing the background, sharedProperties, cardValues, clicks and pictures per card, saving
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Scene3DBackgroundTest
# 3D part templates: template3D made from a model, models made from it, one shared script (me the model), the template
# property, delete only when unused, saved and opened again
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Template3DTest
# stepFrame: 60 a second on the player's clock to scenes and to nodes (and template models) that handle it, stepRate,
# catching up at most four at once, none when no scene is shown
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Scene3DStepTest
# The game loop on a 2D card (SPRITE-GAMELOOP-SPEC-ja.md §5): none without a stepRate, the stepRate's ticks with the screen
# locked, saved, the frameCount and gameTime, keys and mouse taken once a tick, pause game / resume game, tools, other cards
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" GameLoopTest
# Sprites (SPRITE-GAMELOOP-SPEC-ja.md §3): made, set, drawn, clicked, stepped and moved, found, counted, saved (needs sprites);
# sprite stays a variable in a HyperCard stack
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" SpriteTest
# Tile layers (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3): tilesets and layers made, cells, tile properties, drawn (chunks,
# animated tiles, scroll), tileAt…, tileCollide sprites stopped by solid/platform tiles, spriteHitTile, saved (needs tiles)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" TileLayerTest
# 2D カメラ: 追いかけの遅れ・遊び・先読み・ピクセルに丸める、パララックス(タイル層・絵の層)、stageLoc/cardLoc、揺れ、保存
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Camera2DTest
# パーティクル: 見本ごとに粒が出る、性質、emit・上限、出す速さと寿命、duration・deleteWhenDone、attachTo、同じ種で同じ粒、
# 一時停止で止まる、描く(normal・add)、ゲームモニターの数、delete spawned、保存(置いた物だけ、needs particles)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" ParticleTest
# 3D particles (PARTICLE-3D-SPEC-ja.md stages 1-3): emitter3D nodes from presets (groups: campfire, portal), their properties and words (emit, start, stop,
# spawn at/on, duplicate), the steps after physics, emitterDone3D and deleteWhenDone, world and local space, the same seed,
# drawn in the card's 3D space, saved with needs particles3D and read back; stage 2.5: "tone down flashy effects", the
# export's clock, the capture's centre (360°/VR180), the headset's GLSL; stage 3: collide ground/physics, collideBounce,
# collideLife, subEmitter, the splash preset
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Particle3DTest
# 3D particles from game engines (stage 4): Godot 4 GPUParticles3D / CPUParticles3D, Godot 3 Particles, Unity ParticleSystem
# (shape, curves' ends, colour over life, collision, the collision sub-emitter, renderer and material) as emitter3D, near values reported
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Particle3DImportTest
# ルビ: 一覧の決まり、青空文庫式とHTMLの行き来、textRuby・rubyText・htmlText、編集で動く・消える、描く(読みは親字の上、
# 行が高くなる、入らない親字は丸ごと次の行)、保存して読み戻す
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" RubyTest
# デスクトップのフィールドのルビ: 読みは親字の上、行が下がる、文字送りで見せる文字だけ・親字が出てから読み、広げた親字、読み上げの説明
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" RubySwingTest
# 文字の縁取り(textOutlineWidth・textOutlineColor): 語、プレイヤーとデスクトップで描く(文字の周りに縁取りの色、文字はその上、
# 幅ほど広がる、0 で無し)、ある時だけ保存(needs なし)、展開形式の往復、読み戻す
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" TextOutlineTest
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" TextOutlineSwingTest
# タイプライター: reveal の速さ・句読点の待ち・revealDone・from・shownChars・描く文字・ルビは親字が出てから・文字が変わる/
# 別のカードで終わる・文字をすぐに出す・wait until・エラー・保存
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" RevealTest
# トゥイーン (TWEEN-SPEC-ja.md): 曲線、tween の to・by・from・after・looping・back and forth・as、普通のカードとゲームループのカード、
# 色・3Dの向き・値だけの形、tweenDone・tweenStep、set・stop tween・別のカード・pause game・wait until、保存の印、エラー、名前の重なり
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" TweenTest
# 状態機械 (STATE-MACHINE-SPEC-ja.md): exitState・enterState の順と値、入り直し、ハンドラの中の変更は待つ、100 回で止める、
# lock messages、状態の一覧、stateTime(ゲームの時計・pause game・編集・別のカード・背景・スタック・20/60/144 で dt の和)、
# spawn、保存と文字の形、同じ名前の独自の性質、HyperCard のスタック
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" StatesTest
# 状態の道具 (STATE-MACHINE-SPEC-ja.md 段階 2): Starwell の番人のスクリプトから 15 の状態と 26 の矢印の図、今の状態とそこへ来た矢印の色、
# 矢印の行、ゲームモニターの状態の欄と最近の移り変わり(変えた行)、検査(一覧に無い名前・毎コマの設定・どこでも設定しない名前)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" StateGraphTest
# 状態機械を Godot・Unity から (STATE-MACHINE-SPEC-ja.md 段階 3): Godot State Charts の StateChart の状態を親の物の states と state に
# (入れ子は原子状態の一覧、並列はカードのものにして報告)、移り方・LimboAI・AnimationTree と Unity の Animator の状態は報告に
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -Dhz.root="$project_dir" -cp "$project_dir/build/classes:$test_classes_dir" StateImportTest
# 会話 (DIALOGUE-SPEC-ja.md): 台本の行の読み方、窓・選択肢・操作・! の行・メッセージ・カードの移動・翻訳・エラー。
# DialogueEditorTest は字下げ・色・検査・補完と、hz run から 1 行ずつ進めること、Godot への報告
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" DialogueTest
# 段階 2: [once]・[voice]・[cancel]・Face・dialogueAuto・dialogueSkip・dialogueLog と、読んだ印の保存
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" DialogueNovelTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" DialogueFlowTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" DialogueEditorTest
# トゥイーンを OpenXTalk の hzTween に書き直す (TweenExport)。OpenXTalk で動かす確認は tools/oxt-export/tween-check.sh
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" TweenExportTest
# Dialogues for OpenXTalk as handlers that wait with messages (DialogueExport, DIALOGUE-SPEC-ja.md §9), and what HyperCard's
# export counts; OpenXTalk itself: tools/oxt-export/dialogue-check.sh
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" DialogueExportTest
# walk2D and cellPath made ready for OpenXTalk (PATHFINDING-2D-SPEC-ja.md §8), and what HyperCard's export says of them
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" WalkExportTest
# Sound channels for OpenXTalk (SoundExport): the play lines without their words, the channels' lines comments
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" SoundExportTest
# cameras that follow for OpenXTalk (FOLLOW-CAMERA-3D-SPEC-ja.md §8): their lines made comments, what is asked of them, HyperCard's count
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" FollowExportTest
# state machines for OpenXTalk (STATE-MACHINE-SPEC-ja.md §7): set the state of … → hzStateSet, what is asked hzStateGet and
# hzStateTime, the handlers in the stack script, the saved states, HyperCard's count; OpenXTalk itself: tools/oxt-export/states-check.sh
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" StateExportTest
# the same on the desktop (a card window, the script thread, real time) and at the command line (tests/hts/tween.test.hts)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" TweenDesktopTest
"$java_command" -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HzCli test "$project_dir/tests/hts/tween.test.hts" --stack "$project_dir/tests/data/HyperTalk Probe.hzb"
# 2D の道探し (PATHFINDING-2D-SPEC-ja.md): 計算だけ(乱数の盤を素朴な探索と比べる、2マスの箱、角、向きの数、重さ、platform、同じ道)。
# 速さは -Dpathgrid.bench=true
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" PathGrid2DTest
# 歩かせる: walk2D の形、着く時刻、walkEnd2D・walkStep2D、追いかけ、扉・タイルの書き換え、set・velocity・tween・pause・別のカード、
# walkPath2D・walkPoint2D・cellPath・cellReach、保存、エラー、200匹が追う1コマ
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Walk2DTest
# 本物のカードの窓・スクリプトのスレッド・時計で: タイルの盤のクリックで壁をよけて歩く、wait の間、wait の無い繰り返し
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Walk2DDesktopTest
# cellPath・cellReach と、サンプルが手で書いた searchRoute・bPath の歩数を比べる (tests/hts/cell-path.test.hts)
"$java_command" -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HzCli test "$project_dir/tests/hts/cell-path.test.hts" --stack "$project_dir/tests/data/HyperTalk Probe.hzb"
# the typewriter over a stack's own translation (Languages/<tag>.po): as far through it as through the field's own text
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" RevealTranslatedTest
# Spawning (SPRITE-GAMELOOP-SPEC-ja.md §4): template2D, spawn sprite/model3D, not saved, gone with the card, ids, limit,
# delete spawned / of group, offscreen delete, hitGroups' spriteHit and spriteHitEnd
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" SpawnTest
# Action names (INPUT-TOUCH-PWA-SPEC-ja.md §3): standard ones, held/pressed/released in the tick, axes and vectors, the
# controller and its dead zone, the actionDevice, own lines, errors, saved without the standard lines
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" ActionsTest
# HyperCard's key moves and the game's actions (INPUT-TOUCH-PWA-SPEC-ja.md §3.7): Esc / the arrows bound to actions the running
# game reads send keyDown and arrowKey but no go back / go next; as before with no game or the loop stopped
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" GameKeyDefaultsTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" PointerHeldPressTest
# Touch (INPUT-TOUCH-PWA-SPEC-ja.md §4): the touches, touchStart/Move/End, the touch controls (auto, a list, none) and their
# buttons and stick read as actions, touchControls saved
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" TouchTest
# Space styles (REALITYKIT-SPEC-ja.md §3): spaceStyles3D/defaultSpaceStyle3D/volumeSize3D checked, saved, told to the host;
# the spaceStyle3D's result where it can't be, asked of the Apple app, spaceStyleChanged3D
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" SpaceStyleTest
# Save data apart from the stack (SAVE-INSPECT-SPEC-ja.md §3): values, slots, saveId, arrays, versions, a broken write,
# keepChanges false
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" SaveDataTest
# the Game Monitor's counts (SAVE-INSPECT-SPEC-ja.md §4): phases and handlers of the game loop, showStats, one step while paused
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" GameStatsTest
# Sprites made buttons for OpenXTalk, with a loop script that moves them and sends stepFrame (SpriteExport, tools/oxt-export)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" SpriteExportTest
# Triggers: a ball its own stepFrame rolls through a hidden trigger box, enterTrigger3D / exitTrigger3D both ways, occupants,
# a camera, a hidden model, saved
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Scene3DTriggerTest
# The 3D system messages with no handler end quietly: stepFrames queued when the handler is taken away, enterTrigger3D /
# exitTrigger3D to parts with no script, animationEnd3D; a script's own unknown message is still an error
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Scene3DUnhandledTest
# A stack's 3D files: unused ones removed at a later session's save, used ones and other files kept, Copy/Paste Card into
# another stack brings them, node ids never given again
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Scene3DAssetsTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" GltfLightsTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Scene3DWorldTest
# 3D modeler, version 1 (3D-MODELER-SPEC-ja.md): recipes, presets and their parts, made textures, material presets, sky3D, height3D
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Modeler3DTest
# 3D modeler, version 2: decor, buildings, vehicles, roads, place3D/scatter3D, pathFrom3D, spin, build3D, variations
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Modeler3DV2Test
# 3D modeler, the rest: fog from the sky, triplanar, moving water, roughness maps, dungeon, street network, district, shop sign button, drawing a path
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Modeler3DRestTest
# 3D modeler, version 3: people and animals (figures: bones, motions, expressions, hand poses, attach3D, toon outline)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Modeler3DV3Test
# a toon outline follows a posed mesh in place (Scene3DFigures.reposeOutline): the same arrays refilled, not a new mesh a frame
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" OutlineReposeTest
# an outline follows its materials: a material3D at alpha 0 loses its part of the outline and has it again at 1, at rest and posed
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" OutlineMaterialTest
# 3D modeler, version 4: the author's shapes (lathe, extrude, height map from shapes and pictures; bake3D, merge3D, own presets)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Modeler3DV4Test
# The stack's look of its 3D and the shaders models choose (SHADER-SPEC-ja.md §11, §12): HyperTalk, drawing, saved and opened again
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Look3DTest
# The shader spec's H1 finish (SHADER-SPEC-ja.md §9): a room's water, hologram, wave and dissolve from HyperZebraTalk, the
# dissolve moved by stepFrame, software and wgpu the same picture, saved and opened again the same; tests/hts/shaders3d.test.hts
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Shader3DRoomTest
# The key light in shaders (SHADER-SPEC-ja.md §13, H4): the built-in cel lit from either side, by a red sun, under a
# board's shadow, by a close point light, by the sun a card gets when it has no light; software and wgpu the same picture;
# hzReadsLight, Godot's include
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Shader3DKeyLightTest
# A stack's own shaders (SHADER-SPEC-ja.md §5.3, H2): a pulsing red rim from shader text, software and wgpu alike (the GPU
# code made again when it is edited or given up), saved and opened again, a later version's text drawn from its graph,
# the git text form; tests/hts/shaders3d-own.test.hts
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" StackShader3DTest
# The shader spec's H3 (SHADER-SPEC-ja.md §9): H1's room as a USDZ file (export scene3D to file): the package's layout, a
# MaterialX material per node with the draw's values written in, RealityKit's Time node, no constant-only inputs; usdchecker
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Shader3DUsdzTest
# What 3D Mix Bug Hunt found (Nov 30): pieces, hidden panels' boards, template behaviors, delete me, stepFrame errors, try, among, saved physics
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Mix3DFixesTest
# VR (WebXR, the browser's xr.js): a headset's ray is the pointer (clicks and mouseWithin to the node it points at, not the
# screen's parts); the export's test server for headsets (https on the network, its own certificate)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" VrPointerTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" HeadsetServerTest
# The card's 3D space composed by the browser's page (two layers with the 3D between them): the same pixels as one picture,
# a frame where only the 3D moved draws no layer, an inverted hilite or a background filter over the 3D draws one picture
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Compose3DTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Scene3DCameraViewTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Scene3DMoveInTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Scene3DBrowserEditTest
# The card being edited does not run (HyperCard): button / paint tools and the 3D editor stop stepFrame, physics and the 3D
# clock, Browse goes on without a jump; the button tool's click on a model chooses it in the 3D editor
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Edit3DPauseTest
# OBJ/MTL import: made into a .glb (faces, indices, normals, smoothing groups, MTL materials, BMP/TGA textures, cutout), refusals,
# create model3D … from file with an .obj
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" ObjTest
# Assets made for game engines (ENGINE-ASSETS-SPEC-ja.md F1): MagicaVoxel/STL/PLY to .glb, Godot text, Unity YAML, tar, the
# licence guesses (E10 keeps "no redistribution" assets out), a Godot scene into the card's 3D space, asset packs and a
# .unitypackage with the ledger and credits, kept through save, reopen and the git text form; hz import --list
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" EngineAssetsTest
# F2: FBX (ASCII and binary, units, axes, pivots, skin and clips), Unity prefabs as templates (transforms, .mat, triggers,
# Variants, nested prefabs, FBX meshes as Unity keeps them), VRM avatars' own terms
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" EngineAssetsF2Test
# F3: Ogg Vorbis, WebP (lossless, lossy, alpha, animation), Photoshop merged pictures, Aseprite, WOFF; a package of 2D assets
# taken in: animations on buttons, sprite sheets as icons, Tiled and LDtk maps as pictures with tiles2D, a font, E10 for tiles
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" EngineAssetsF3Test
# F4: a Unity scene (camera, fog, ambient, a prefab instance whose Animator's .anim is added to its model, a Tilemap), Godot
# TileMapLayer and TileMap maps and fog, CREDITS.txt and the licence documents for exports
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" EngineAssetsF4Test
# Objects > New 3D Scene and 3D Scene Info in the card window: the list, Add, the fields writing the properties, Delete,
# Script…, a model file's material slots, glTF files dropped on the scene
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Scene3DInfoTest
# File > Import Game Assets…: the window ticks what can come in, cannot tick a "no redistribution" file, Import shows the report
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" AssetBrowserTest
# File > Save Data…: the window lists the stack's save slots (newest first) and lists them again after a delete
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" SaveDataWindowTest
# Go > Game Monitor…: counting while open, the handlers' table and the bars, the line over the card, nothing counted once closed
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" GameMonitorWindowTest
# Running Objects (SAVE-INSPECT-SPEC-ja.md §5.1): the card's groups, properties read between the steps and set while the game
# runs, the object under a point, a deleted spawned sprite and another of its template, the global variables
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" RunningObjectsTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Scene3DCardEditTest
# 3D modeler in the desktop windows: Objects ▸ 3D Presets… (the shelf), the info window's preset fields, Variations…, Draw on the Ground
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Preset3DShelfTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" Board3DDesktopTest
# a go: only the new card's 3D space shows, not the card left (its redraw asked while the next card was being built)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" World3DCardChangeDesktopTest
# Timelines: BGM and sound effects mixed on one clock, motions, markers and card switches through the message queue (Show)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" ShowTest
# Timelines as music: tracks with volume, pan and fades, a script's level remixing from where it is (karaoke), the tempo and
# the beat, animationBeat only to a handler, the timelineMusic need, the sound measured every 10 ms (audioLevel/Bands/Onset)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" ShowMusicTest
# effect amounts, text colour, 3D nodes, lights and the 3D look moved by a timeline; the overshoot curve; timelineValues
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" ShowValuesTest
# the desktop's view of a card's 3D space drawn anew while a timeline flies the camera (not its kept picture), and for a new frame
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" Scene3DViewLiveTest
# screen effects (rgbShift … pixelate: ranges, pixels, the clock), buttons added/screened/multiplied over the card, ICON and
# EXPRESSION3D tracks, expression words and shape keys of glTF/VRM 0.x/VRM 1.0 models, the screenEffects need
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" ScreenEffectsTest
# a part turned and faded by a timeline whose effects apply: their layer drawn posed (one layer, not two), the same picture
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" PosedEffectsTest
# 「拍に合わせる」: keys exactly on the beat times (also off the millisecond and across a tempo change), each pattern and shape
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" BeatPresetTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" LiveCardTransitionTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" PixelEffectsTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" MovieExportTest
# Animated GIF export: own encoder (LZW, per-frame palettes, merged frames, clearing, loop count), transparent card background
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" GifExportTest
# A stack timeline exported straight to MP4/GIF: the starting card, a card switch with its effect, motions, BGM (StackMovie)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" StackMovieTest
# MP4 with the scripts running (hz movie, ScriptedMovie): an idle handler, a marker's handler and the BGM on the movie's clock
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" ScriptedMovieTest
# the export's loudness: BS.1770 meter (EBU 3341 calibration at 48 and 44.1 kHz, gating), true peak, -14 LUFS / -1 dBTP mastering
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" LoudnessTest
# audioBands/audioLevel/audioOnset: the same in an export with the scripts running, in playback and in the mix's analysis;
# -14 LUFS exports (hz movie --loudness --audio-bitrate 256, the timeline-only export) measured again from the MP4
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" ShowAudioExportTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" CardRecordingTest
# 記録のデバッグ情報(ReplayTrace): メッセージの経路・ハンドラ(pass/エラー)・入れ子の呼び出し、CPU・メモリ
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ReplayTraceTest
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" CardRecordingSwingTest
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" PixelEffectsSwingTest
"$java_command" -ea -Dhz.zoom=2 -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" PixelEffectsSwingTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" ButtonVideoTest
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" ButtonVideoSwingTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.zoom=2 -cp "$project_dir/build/classes:$test_classes_dir" ButtonVideoSwingTest
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" GifAnimationSwingTest
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" TimelineSwingTest
# The Box2D extension in the card window: AnimationDesktop's frames step it, the parts are drawn where their bodies are
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" Box2DSwingTest
# Objects > New Dialogue Window in the card window: the panel with its parts, Undo, Redo
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" DialogueMenuSwingTest
# Many animated shapes drawn as one software layer look as drawn one by one; kept fading pictures follow changes; a part faded
# to 0 is left out with its effects; one instant per frame
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" AnimationBatchSwingTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.zoom=2 -cp "$project_dir/build/classes:$test_classes_dir" AnimationBatchSwingTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.zoom=2 -cp "$project_dir/build/classes:$test_classes_dir" GifAnimationSwingTest
# Shapes (HzShapes: OShape.renderOpaque) and paint layers (HzLayers) in the player: drawing, gradient, opacity, clicks on what a shape paints, blend/clip/hidden layers
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerShapesTest
# The image words, GIF/BMP/JPEG data, the screenFilter and screenOverlay in the player, against the app's
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerImageTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" RtcTest
# The player keeps a stack's changes for the page (PlayerSaving): autosave, opened again, another export, cantModify/save stack, FLUSH, Save a Copy…
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerSavingTest
# A stack that can't be modified in the player: no New Card / Delete Card / Cut Card / Paste Card / New Background (HyperCard's error), menus off, ⌘N adds nothing
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" LockedStackPlayerTest
# Existing stacks in the player: script error dialogs, Home and other stacks beside it, HyperCard J menu titles, watchers
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerStacksTest
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CardPasteTest
# Window Tools in the player: menu items told apart by trailing spaces, the stacks/windows behind, Close Stack, hide card window, Home kept
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerWindowToolsTest
# The browser player in HyperZebra's language (--lang, lang/<tag>.po): the systemLang, menus shown in it and chosen by name, a
# stack's own Languages/ja.po inside its .hzb drawn for buttons and fields and shown in answer (scripts see the originals)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerLanguagesTest
# Text shapes in a stack's own Languages/en.po: lettered in English inside their rectangle (the player's renderer and the
# desktop's OShape.render), their own text, rect and outline kept for scripts, the whole rectangle clicked, "Original" redrawn
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CorePlayerTextShapeLanguagesTest
# File > Export for Web…: the player's files, the stack packed with the Home icons its buttons use, README; nothing overwritten
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" WebExportTest
# the work's other stacks still HyperCard's own files: converted and packed; icons set by scripts; hz export web of a HyperCard stack
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" WebExportOthersTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" WebLaterTest
# The same with handlers running: a stack writing into Home and other stacks, by every way a virus goes (the real gate, 画面が必要)
"$java_command" -ea -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" StackGuardLiveTest
# スクリプトの answer / ask は Command-. で閉じてハンドラが止まる(cantAbort のスタック、HyperZebra 自身のダイアログは別)
"$java_command" -ea -Dhz.launcher=false -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" ScriptDialogAbortTest
# A card without a picture but with a paint layer (saved as <bitmap></bitmap>): opened again, the layer still shows
"$java_command" -ea -Dhz.launcher=false -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" PictureLessLayerTest
# Programs doing what classic Mac viruses did, extensions that appear in the System Folder, infected programs (the real gate, 画面が必要)
"$java_command" -ea -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" VirusGuard68kTest
# カードを開いても/ウインドウが前に来てもロックされていないフィールドに挿入点を置かない、XCMDがカードに描いた絵(HyperTint)は
# 自分だけ描き直すフィールドの上にも重なる (Myst Preview、画面が必要)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" CardOverlayFocusTest
# HyperCard's 1-bit card for card-colouring externals (ColorizeHC, HyperTint) keeps anti-aliased text's thin strokes, not light colours
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" CardWindowInkTest
# XCMDs_myssd: windows in front of the card clip it (Progress, xWindowFrame), external drawing under lock screen (ANIMATE), Fade on the card, icons of stacks in use, hilited transparent labels
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" App68kMyssdCardWindowTest
# XCMDs_AOL: FindWindow/HideWindow on the card window, card port colours, ColorizeHC backdrop under a closed dialog
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" App68kAolCardWindowTest
# QTMovie OpenMovie,direct: ムービー上のクリックが下のカード(ボタン)へ届く (画面が必要)
"$java_command" -ea -cp "$project_dir/build/classes:$test_classes_dir" MovieClickForwardTest

"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" AuthoringUndoTest
# スクリプトエディタ「スタック内を検索」: スタック・bg・カード・その部品のスクリプトを順に探す(ScriptEditor.findInStack)
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" FindInStackTest
# スクリプトエディタのワークスペース: スタック全体の一覧(オブジェクト/ハンドラ/検索)、処理経路の予測と実行履歴、プレビューのタブ、戻る/進む (画面があればウインドウも)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ScriptWorkspaceTest
# スクリプトエディタの編集: 検索・置換ダイアログ(全言語)、すべて置換、取り消し/やり直し、タブと改行、開いたまま外で変わった・消えた部品
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ScriptEditorEditTest
# スクリプトエディタの自動履歴: 保存で前のコードが残る、すべて保存は一回分、一括取り出し、異常終了後の書きかけ復元、差分 (画面があればウインドウも)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ScriptHistoryTest
# スクリプトエディタの HyperTalk 簡易リファレンス(データ、検索、挿入テンプレート)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ScriptReferenceTest
# the reference kept true (LibreXTalk's DIC-2, DIC-3): every name the interpreter knows is in it; every example runs in an
# empty stack and puts into the message box what its "= " lines say; no example has a syntax error (headless)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" ReferenceExamplesTest
# スクリプトエディタの補完と引数表示: 入力位置に応じた候補(リファレンスの構文・プロパティ・オブジェクト名・変数・ハンドラ・send の送信先) (画面があればポップアップも)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ScriptCompletionTest
# HyperTalk in other editors: the stack's scripts folder (ScriptFolder) and the language server (HyperTalkLanguageServer)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" HyperTalkLanguageServerTest
# スクリプトエディタのコメント/コメント解除: 選択の掛かる行全部(選択が無ければ挿入ポイントの行)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ScriptCommentTest

# The resource editor's working copy: edits stay in a staging folder until commit (ResSession / Rsrc.workingCopy);
# a scratch state folder keeps the trashed test files out of the user's resource trash
ressession_state="$(mktemp -d "$test_scratch/state.XXXXXX")"
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -Dhz.state.dir="$ressession_state" -cp "$project_dir/build/classes:$test_classes_dir" ResSessionTest

# ペイントツール(塗りつぶし・座標変換・レイヤー分離・選択移動・Undo・ブレンド)
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" PaintRegressionTest
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" IconPaintRegressionTest
# the HyperCard manual's paint keys: Power Keys (table 5-1) and dragging with Command, Shift or Option (table 5-3)
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" PaintManualTest
# Classic tool scaling: original cursor hotspots and usable images at all display sizes.
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ClassicToolArtTest
# ペイントツールをユーザー操作の順で動かす(ツールパレット・キャンバス・メニューへのイベント配信、カード/アイコンエディタ/リソースウインドウ経由。画面が必要)
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PaintDriveTest
# import paint on the desktop as an animation uses it (screen): frames from px and from arrayToImage on a card that had no
# picture show in the card window (the card built again with its picture label), the PNG reads back
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" DesktopImportPaintTest

# The Home stack made from a HyperCard Player distribution beside the program when "home" is missing (HomeStack):
# Home's cards and resources, plus the application's icons, sounds, cursors, patterns and pictures
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" HomeStackTest
# The shipped home.hzb stays a clean template: installing it gives the user's copy the Player's resources, keeps an existing Home
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" BundledHomeTest
# A packaged launcher finds Support Files (home.hzb, sampleHomeApp) and Expanders beside the bundle, renamed or with spaces, on Windows too
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ExternalDistributionTest
# スタック読み込み時の文字コードの推定 (StackEncodingDetector): 日本語・欧文・中国語・韓国語・ロシア語のスタック、ASCIIだけなら言語設定
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" StackEncodingDetectorTest
# XCMDs_AOL: bad FONT/NFNT/CURS skipped one by one, resource attributes kept, stand-in sync after close, WILD 0/CURS stand-ins, Roman evidence
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kAolImportTest
# The launcher's memory: history (one entry per file, 500), documents with the program that opened them, dock order, per-program settings (LauncherStore)
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" LauncherStoreTest
# Game controllers as keys and mouse (GamepadHost.Engine): edges, dead zone, hat, pointer axes, auto-repeat, mapping changes, capture mode, stored bindings
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" GamepadHostTest
# A program's own keys for Command, Option and Control (ModifierKeys): defaults, an ordinary key or one side of Ctrl as Command, stored settings
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ModifierKeysTest
# Documents dropped away from a program: which known programs open them (bundles, creator, history, the chosen one), archives, system extensions installed
openers_state="$(mktemp -d "$test_scratch/state.XXXXXX")"
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -Dhz.state.dir="$openers_state" -cp "$project_dir/build/classes:$test_classes_dir" DocumentOpenersTest
# Classic Mac archives expanded on the host (MacArchives) by build/expanders' Peeler.jar and jLHA.jar: StuffIt, Compact Pro, BinHex, MacLHA with Shift-JIS names
archives_state="$(mktemp -d "$test_scratch/state.XXXXXX")"
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -Dhz.state.dir="$archives_state" -cp "$project_dir/build/classes:$test_classes_dir" MacArchivesTest
# Classic Mac text documents for the text viewer (TextDocument): encoding guessed (Shift-JIS, EUC-JP, JIS, UTF-8/16, Mac OS Roman), Mac line ends, 'styl' runs, text clippings ('clpt'), what counts as one
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" TextDocumentTest
# Stationery pads opened from the launcher (StationeryPads): a named copy without the stationery flag, unless the program is stationery-aware (SIZE $0010)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" StationeryPadTest
# Sound and movie files for the media player (MediaDocument): what counts as one (type, name, content, 'snd ' resources), AIFF/WAVE/IMA 4:1/SoundEdit/'snd ' headers/MIDI/MP3/QuickTime decoded, host rates
"$java_command" -ea -Djava.awt.headless=true -Dhz68k.xcmdmovie=native -cp "$project_dir/build/classes:$test_classes_dir" MediaDocumentTest
# ランチャーの履歴・Dockに出す .hzb のアイコン(変換済み icl8/ICN#・ics8/ics# の .data ファイル)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" StackBundleIconTest
# 書類のアイコン: 開いたアプリの BNDL/FREF がファイルタイプに割り当てるアイコンファミリ、書類自身のカスタムアイコン
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" BundleIconTest
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ProgramFileIconTest
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" LauncherAppearanceTest

# The synthetic System file seen by 68K programs (resource IDs, international records, definition-procedure stubs)
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" SystemResources68kTest
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" MacResourceDecompressorTest
# A fork written back keeps what the program left alone: compressed resources compressed, their places unless compacted
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ResourceForkWriteBackTest
# Kaleidoscope 2.x schemes for the native controls (a scheme made in the test): scroll bar layout, buttons, progress bars
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" KaleidoscopeSchemeTest

# Application resources select Japanese text independently of the HyperZebra UI language.
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" App68kJapaneseEncodingTest
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ZipMacAppTest
# Tools > Convert to AppleDouble (macOS): native forks and Finder info copied into "._name" sidecars (AppleDoubleConverter)
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" AppleDoubleConvertTest
# Windows: resource forks and Finder info in the NTFS streams AFP_Resource / AFP_AfpInfo of a Mac's SMB copy, read and written back in place
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" NtfsStreamForkTest
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" FileChooserPlacesTest
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" StackChooserDirectoryTest
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" LinuxPortabilityTest
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" SystemVersionTest
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" SystemLanguageTest
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" MacJapanesePunctuationTest
# Host text files seen by 68K programs: UTF-8/LF read as the program's encoding with CR and written back in the host's form (TextFile68k)
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" App68kTextFileTest
# ディスクイメージ(HFS/MFS、Disk Copy 4.2/6、.smi、DART)の読み込みとロックされたボリューム
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" DiskImageTest
# Host pictures: PNG/JPEG shown to 68K programs as PICT files (GIF left alone), PICT files they create saved as PNG (PictureFile68k)
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" App68kPictureFileTest
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" QuickTimeMathTest

# QuickTime keeps a locked PixMapPtr across CopyPixMap and codec allocations.
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" QuickDrawPixMapCopyTest
# The native MACE 3:1 and 6:1 decoders against the real Sound Manager's expansions of the probe sounds (tests/data/mace)
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" MaceDecoderTest
# QuickTime container reader (QuickTimeFile): synthetic movies, and the real QuickTime's own answers for the test movies
# (tests/data/quicktime/container/oracle.txt, written by tools/qt/QtContainerOracle)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" QuickTimeFileTest
# QuickTime sound decoding (QuickTimeSound: raw/twos/sowt/ulaw/alaw/MACE, edits): formats, and the samples the real
# QuickTime played for each test movie (tests/data/quicktime/audio/oracle.txt, written by tools/qt/QtAudioOracle)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" QuickTimeSoundTest
# QuickTime music in the browser player (MidiSynth68k, MovieSoundMixer68k): notes at their times through the tempo, pitch,
# pan, drums, seek; the movie's voice in the driven mixer
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" MidiSynth68kTest
# MP3 (MPEG audio Layer III, Mp3Decoder): what macOS's own decoder made of LAME encodings of synthetic signals in every MPEG
# version and stereo mode (tests/data/mp3/oracle.txt, written by tools/mp3/Mp3Oracle), stream handling, seeking, MP3
# tracks in movies, the Movie Toolbox's MP3 movies and the streaming player
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" Mp3DecoderTest
# QuickTime video decoding (QuickTimeVideo: raw/rle/smc/rpza/cvid, drawing the movie box): the frames the real
# QuickTime drew for each test movie (tests/data/quicktime/video/oracle.txt, written by tools/qt/QtVideoOracle)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" QuickTimeVideoTest
# An external's VM grows its memory on demand when a display-sized backdrop needs more than the initial 16 MB
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" M68kMemoryGrowTest
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" M68kMemoryBelowTest
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" M68kMemoryGrowthReserveTest
# The FPU's FATANH and FLOG2 (SaneMath) against BigDecimal's results (tests/BigMath), the quotient bits of FMOD, FREM and FREMX,
# SANE's Compound and Annuity
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" M68kFpuMathTest
# PowerPC interpreter instruction by instruction, calls through transition vectors and host gates, a hand-built PEF container
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" PpcCpuTest
# The PowerPC JIT against the interpreter: PpcCpuTest's instructions compiled, random programs run both ways (same registers
# and memory), code rewritten under compiled regions, a failing access in compiled code, the poll pace
"$java_command" -ea -Djava.awt.headless=true -Dhzppc.jitthreshold=1 -Dppcjittest.programs=3000 -cp "$project_dir/build/classes:$test_classes_dir" PpcJitTest
# the same checks for the browser's decoded-block cache (PpcBlocks) against the interpreter
"$java_command" -ea -Djava.awt.headless=true -Dppcjittest.programs=3000 -cp "$project_dir/build/classes:$test_classes_dir" PpcBlocksTest
# PowerPC code compiled ahead of time (the web export's, PpcAot) against the interpreter: random programs compiled as code
# sections and run where they were placed (relocated), changed bytes get no compiled code, rewritten and faulting code
"$java_command" -ea -Djava.awt.headless=true -Dppcaottest.programs=2000 -cp "$project_dir/build/classes:$test_classes_dir" PpcAotTest
# the same code translated to WebAssembly and linked into the built players (PpcWasmCode, PpcWasmLink: "Export as Application…"
# for the web): no region left over, the modules valid for Safari's engine (in the browser: tools/wasm-core/ppclinkcheck.sh)
"$java_command" -ea -Djava.awt.headless=true -Dhz.appledouble=true -cp "$project_dir/build/classes:$test_classes_dir" PpcWasmLinkTest
# the exports' ZIP and gzip written on all cores, read back by Java's own readers
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ParallelDeflaterTest
# Thread Manager threads of a PowerPC program: coroutines (a Java thread per Thread Manager thread) yield across Mixed Mode
# nesting - a ring main -> A -> B, a thread disposed while parked in YieldToThread, a PowerPC stack per thread (ThreadManager68k)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcThreadTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz68k.threads=stack -cp "$project_dir/build/classes:$test_classes_dir" PpcThreadTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz68k.threads=stack -cp "$project_dir/build/classes:$test_classes_dir" PpcThreadStackTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz68k.threads=coroutine -cp "$project_dir/build/classes:$test_classes_dir" PpcThreadStackTest
# CFM: aliases of one container share a fragment; the private FragGetConnectionInfo walk (SOM/OpenDoc, Cyberdog 2.0)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCfmConnectionTest
# Toolbox details Cyberdog/OpenDoc rely on: fontAdj after text measuring, GetIconSuite Handles, FindControl by contrlOwner, AESend to self via the queue
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCyberdogToolboxTest
# WAV (OpenDoc word processor): OpenDoc documents open in OpenDoc™, nested object specifiers, PixelToChar, FindWordBreaks
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcWavToolboxTest
# QuickDraw 3D RAVE drawn natively (PpcRave, RaveRenderer): scenes through the library and draw context methods, compared pixel by
# pixel with QuickDraw 3D's own software engine when run by hand with -Dhzrave.real=<the RAVE extension file>
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz.gpu=off -cp "$project_dir/build/classes:$test_classes_dir" PpcRaveTest
# QuickDraw 3D 1.6 in Java (PpcQuickDraw3D): math, rendering and synthetic 3DMF models; compared with the real QuickDraw 3D 1.6 when run by hand with -Dhzqd3d.real=DIR
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz.gpu=off -cp "$project_dir/build/classes:$test_classes_dir" PpcQuickDraw3DTest
# OpenGL 1.2.1 for PowerPC programs (PpcOpenGL, GlRenderer): the pipeline's rules, then AGL/GL/GLU called as a PowerPC program
# does, drawing into a GWorld drawable; Carbon's floating window class keeping the document window active
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz.gpu=off -cp "$project_dir/build/classes:$test_classes_dir" PpcOpenGLTest
# a headset's right eye for a classic program's 3D (Stereo68k): where a renderer's frame goes, through CopyBits to the screen
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" Stereo3dTest
# 3Dfx Glide 2.x for PowerPC programs (PpcGlide, GlideRenderer): the pipeline's rules, then the library called as a program
# calls it (hardware, window, GrVertex drawing, textures, the linear frame buffer, saved states, the frame shown)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz.gpu=off -cp "$project_dir/build/classes:$test_classes_dir" PpcGlideTest
# RAVE, OpenGL and Glide on the desktop's graphics card (WgpuGpu3d: Metal or Vulkan through wgpu; the four above draw in Java,
# -Dhz.gpu=off) against the same in Java: tests/Gpu3dScenes, as the browser's WebGL runs them (tools/wasm-core/gpu3dcheck.sh).
# Skipped, with the reason, without a graphics card or the wgpu library
"$java_command" -ea -Djava.awt.headless=true --enable-native-access=ALL-UNNAMED -cp "$project_dir/build/classes:$test_classes_dir" WgpuGpu3dTest --no-speed
# CarbonLib for PowerPC programs: one headless Carbon program per area (tests/PpcCarbonHarness), then every export of the CarbonLib stub libraries and of CarbonLib 1.6 (tests/data/ppc/carbonlib-exports.txt) bound
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCoreFoundationTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCarbonEventsTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcNavServicesTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz68k.noprint=true -Dhz68k.noprintdialogs=true -cp "$project_dir/build/classes:$test_classes_dir" PpcPrintingTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcDataBrowserTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCarbonUtilitiesTest
# Mixed Mode's GetNextEvent filter special case both ways (fat INITs' jGNEFilter: Aaron, Cinema) and InterfaceLib's SndDispVersion
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcMixedModeSpecialCaseTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcSampleApp6Test
# Newton Toolkit 1.6.4 (classic PowerPC): CRMSearch lists the serial ports it needs at start-up
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCommunicationsResourceManagerTest
# VMの時計の2040年問題: 2040年からは28年単位で戻した日付(曜日・うるう年が同じ)、32ビットに収まること、ホストのファイルの日付の往復
"$java_command" -ea -Djava.awt.headless=true -Dhz68k.yearshift=-28 -cp "$project_dir/build/classes:$test_classes_dir" VmClockTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcStdioTest
# MathLib's functions (PpcMathLib, SaneMath) called from a PowerPC program: within a few units of the last place of
# BigDecimal's results over the whole range, the special values of "PowerPC Numerics", frexp/modf/remquo, the 80-bit format,
# rint in the program's rounding direction, compound and annuity
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcMathLibTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCarbonToolboxTest
# iTunes 2 (classic PowerPC): Mac OS 8 dialog calls and 'dftb', pattern PixPats with patData, extension files out of the chain, host-placed windows redrawn
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" ClassicAppearanceDialogTest
# FileMaker Pro 4.0 (classic PowerPC): a VISE-stubbed program runs as PowerPC, the Finder as its launcher, AppleTalk's MPW glue
# (NBP names), a dialog item list the program rebuilds after the dialog is made
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" FileMakerToolboxTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcMultiprocessingTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz68k.threads=stack -cp "$project_dir/build/classes:$test_classes_dir" PpcMultiprocessingTest
# Ray Dream Studio 4 (classic PowerPC): a helper file ('RDEX') the program launches runs on a task of the program's own process -
# GetDiskFragment of a partial pathname, its own serial number, CurResFile, Apple event handlers and high-level events
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcInProcessLaunchTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcTextTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcAppearanceTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcUrlAccessTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcHfsPlusTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcManagers68kTest
# GetMemFragment / FragPrepare on a block that is no PEF container (an installer's fat code resource): cfragFragmentFormatErr, not a stopped program
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcMemFragmentTest
# PowerPC components (QuickTime 5/6, fat extensions): the thng's PowerPC entry, its fragment's routine descriptor called, public
# resources ('thnr'), GetComponentPublicResourceList's frame; a Gestalt function that leaves the result slot; SndControl's param1
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcComponentTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcAppearanceControlsTest
# Appearance floating windows (WDEF 66/67) drawn by the Window Manager, zoom states without a WStateData, highlighting on
# ShowWindow/HideWindow/DisposeWindow, FetchFontInfo, Unique1ID (DragThing 4.5's docks)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcFloatingWindowTest
# CarbonLib 1.6 additions (the public exports of the real CarbonLib 1.6 that the stub libraries lacked): AEBuild/AEStream/AE hash tables/OSA debugger,
# HTML Rendering + Apple Help, Printing Manager/tickets + Nav previews + Data Browser + CF, ATSUI glyphs/MLTE/TSM, Window Manager, Menu Manager/defprocs/object classes,
# QuickDraw/Appearance/desktop, ColorSync/Image Capture/IC profiles/Folder+Resource Manager/Sound Converter
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCarbon16AETest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCarbon16HtmlTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz68k.noprint=true -Dhz68k.noprintdialogs=true -cp "$project_dir/build/classes:$test_classes_dir" PpcCarbon16PrintTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCarbon16TextTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCarbon16WindowTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCarbon16MenuTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCarbon16QuickDrawTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCarbon16UtilTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcCarbonCoverageTest
# the same coroutine threads for a 68K program (68K programs switch by register swap unless -Dhz68k.threads=coroutine)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz68k.threads=coroutine -cp "$project_dir/build/classes:$test_classes_dir" App68kThreadTest
# the scheduler poll leaves the interrupted 68K code's registers alone (MacSSH: a notifier inside QuickTime's dispatcher)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" M68kPollRegistersTest
# a switch-out procedure sees its stopping thread stopped and may ready it again (GUSI's switcher, MacSSH), in both switching modes
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" App68kThreadSwitcherTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz68k.threads=coroutine -cp "$project_dir/build/classes:$test_classes_dir" App68kThreadSwitcherTest
# a SetThreadScheduler proc that answers the running thread keeps it running, suggested or not (Cythera's conversations), in both modes
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" App68kThreadSchedulerTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz68k.threads=coroutine -cp "$project_dir/build/classes:$test_classes_dir" App68kThreadSchedulerTest

# HyperCard external windows (XWindoids) of 68K externals: the VM lives on with the window, xOpenEvt/null/xCloseEvt delivery (Xcmd68k, XWindows68k)
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" App68kXWindowTest
# 外部コマンドの書き込み(G-XCollection): HyperTalkのパスで作るフォルダ・ファイル、Finder情報、TEXTの型変え、LongToStr、
# 今のスタックへのリソース追加・番号変え・削除、ChangedMaskAndDataが触らなかった画素、SFSaveDisk/CurDirStore→answer file、
# パスで指した.hzbのスタック(the long name/answer fileのパス)が'STAK'ファイルに見え、加えたリソースがスタックファイルに入る
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" App68kXcmdStackWritesTest
# 小さいカードウインドウ(512x384以下)のときXCMDが見る640x480の画面の置き場所: カードウインドウを収める、枠を画面内に
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" ExternalScreenAreaTest
# what an external sees of HyperCard (CurJTOffset, sysVRefNum, TopMapHndl, host Finder info, the folder of a converted stack)
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" App68kExternalEnvironmentTest
# Dartmouth XCMD's 4.0.3: the System file's FCB, HyperCard's dialogs by name, IULDateString's DateForm byte, dot dates, SysEvtMask
# without key-ups, CurrentA5, styled GetFieldTE/SetFieldTE records, PrCtlCall draft text, a handed-on VM's resources, a closed
# stack's externals, externals' menus following their MenuHandles, the path an external builds for its stack = the long name
# (not headless: it makes a PCARD; nothing is printed)
"$java_command" -ea -Dhz.sandbox=allow -Dhz68k.noprint=true -cp "$project_dir/build/classes:$test_classes_dir" App68kDartmouthXcmdTest
# XCMDs_AOL: externals' menus, HPopupMenu/MenuChoice, HyperCard menus as externals see them, Application/Help menus
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kAolMenuTest
# XCMDs_myssd: kept VMs (HyperBBS, MacTCP, CTB after an abort), SendCardMessage after go home (ResCopy), EvalExpr, PostClick, card keys, GetStackCrawl, Hide/ShowHCPalettes
"$java_command" -ea -Dhz.sandbox=allow -Dhz68k.noprint=true -cp "$project_dir/build/classes:$test_classes_dir" App68kMyssdBridgeTest
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" App68kBasilisk2BridgeTest
# XCMDs_AOL: shared Balloon Help, VM kept by open files, nested externals, A4, callbacks, low memory, default folder
"$java_command" -ea -Dhz.sandbox=allow -Dhz68k.noprint=true -cp "$project_dir/build/classes:$test_classes_dir" App68kAolBridgeTest
# XCMDs_Pan (HyperCard J-2.3 measured): EvalExpr in the calling handler, SendCardMessage locals, SendHCEvent by value, card port
# during XWindow events, StrToExt, SetVarValue it/handler N, GetFieldTE just, BNDL 128 'WILD'
"$java_command" -ea -Dhz.sandbox=allow -Dhz68k.noprint=true -cp "$project_dir/build/classes:$test_classes_dir" App68kPanBridgeTest
# XCMDs_Pan: put into/before/after a chunk of a field keeps the other style runs (HC measured), wrap keeps a word across style runs
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PanFieldTest
# Rinaldi's externals: StrToBool failing for non-booleans, parameters and results over 64K, return/lineFeed as bytes 13/10, File
# Manager result codes (nsvErr, folders, renames, dirNFErr, backslashes), HyperCard in GetNextProcess, ResErr kept by SetResLoad,
# TEReplaceStyle on a long styled record, the Script Manager's dates and sort order
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kRinaldiXcmdTest
# XCMDs_AOL: File Manager errors, SetCatInfo of a folder, .hzb as STAK, AESend to HyperCard, PPC Browser, movie editing
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kAolFilesTest
# Rinaldi's Open Transport and QuickTime externals: ExpandMem a $1E8-byte Ptr, Apple's A5-relative glue in a CodeWarrior A4 code
# resource bound through its A4 stub records (GetHTTP), pointer results in A0, the external's A5 world, sync TCP to a local server,
# the "enet" endpoint's hardware address (EthernetAddress); QuickTime 4.0.3/'qtrs' 0/ICM 19 for externals, Photo JPEG
# CompressPicture(File), MakeThumbnailFromPicture, AddFilePreview and the 'pmak' preview maker (CompressPictFile, CreateThumbnail)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kRinaldiOtQtTest
# What Rinaldi's externals need around the bridge: HyperCard's MENU/DLOG 138/WTLK "Strings" resources, no chosen printer without a
# driver, the computer name and IPCListPorts, AppleTalk for externals, the Speech Manager loaded at Gestalt('ttsc'), PICT and styled
# balloons, icons recorded into pictures, ditherCopy, the E+/E- number format, and locks, creation dates, Finder comments, physical
# sizes and one desktop database per volume kept on the host
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kRinaldiGapsTest
# Files only their host permissions keep read-only (a game folder copied from its CD) are no locked files on macOS: opened for
# writing, made writable at the first write; the Finder's Locked still answers fLckdErr
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kReadOnlyCopyTest
# Error codes and VBL tasks as System 7.5.3 and Mac OS 9 have them (measured with tools/vmtest)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kAppleAnswersTest
# more of them: open outlines, ioCompletion and D0, icon suites, colour indexes, the visRgn after an update, TextEdit's port, FSAVE;
# and a menu definition that draws in a screen port it remembers
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kAppleAnswers2Test
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kColorMathTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kQuickDrawShapesTest
# UDI's Ux:1999 externals: a backslash $80 under KanjiTalk, ExtToStr as HyperTalk numbers, MemErr after HandToHand, no resource
# named "", FindFolder's error in D0, AppendMenu's submenu byte, long trap-free computations, Home's picture icons as ICONs, "#ID" paths
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kUxXcmdTest
# Movies and compressed pictures externals make: the 'smc '/'rle ' compressors, CreateMovieFile/AddMediaSample/FlattenMovieData
# (UxCardToMovie), AddMovieResource, PutMovieIntoHandle (MoviePlayer saves), and a 'moov' resource movie flattened into one data fork (MyMovieTool's 'myMV')
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kMovieWriteTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kBasilisk2QuickTimeTest
# The XCMDs folder's externals (Apple's Support Tools, XTernal Collection, Varisco's, XTND, xDraw): StrToNum/StrToLong as HyperCard
# reads numbers, returnValue NIL on entry, a stack without the last call's locals, MBarHeight after hide menuBar, the MultiFinder
# process list and TempTopMem without arguments, SysEnvirons as Gestalt, NewDialog without items, GetFileInfo of a folder, a field's
# style through TESetText and the null style of TESetStyle, OpenCPicture's version 2, PAT# 128, the startup disk without
# HyperZebra's files, HyperCard's window records at a fixed place, TEXT files from open file, and Roman for invalid Shift-JIS
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kXcmdsFolderTest
# PowerPC-only externals: a 'safe fat' one whose 68K half is a stub (PgColorX 1.22) and HyperCard 2.3's native xcmd/xfcn (a routine
# descriptor with one PowerPC record, or a bare fragment) - Gestalt as a Power Macintosh, callbacks, called from HyperTalk (a PCARD)
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kPowerPcExternalTest
# The Vector freeware externals (PgColorX, PgSoundX, CalendarPallete, Miko's XFCNs, FileInfo, KeyScript, OxSetCCursor): Pack7
# StringToNum by the low four bits, the zero after ReturnToPas/ZeroToPas, EvalExpr's literal answers, HyperCard's snd 128/129/146,
# KanjiTalk's 12-hour IUTimeString, one keyboard script for all VMs, MacJapanese user-defined and decomposed characters, 'WRLE', crsr $8001
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kVectorXcmdTest
# XCMDs_myssd: pen visibility, old-style colours, TEStyleNew colour, Monaco advances, DrawPictureFile, the 'scdi' component, 16-bit Index2Color,
# the low-memory global TheGDevice following SetGWorld/SetGDevice (QuickTime reads a GWorld's device there)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kMyssdGraphicsTest
# XCMDs_myssd: ROM unit-table entries, disk driver codes, UniqueID, PBDTGetAPPL, read-only fork close, IntlTokenize, STR# -16395, Slot Manager video
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kMyssdSystemTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kWacomTabletTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kBasilisk2GraphicsTest
# XCMDs_AOL: DragGrayRgn, window records as Ptrs, arithmetic pattern modes, srcCopy text boxes, dialog items, lists
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kAolGraphicsTest
# XCMDs_Pan: system pixel patterns 'ppt#', small icons SICN -4000.., StdPix/(F)DecompressImage, card-port SetOrigin, reads through
# the card port see picture windows, LNew(0) with a stack LDEF 0, Tab in a dialog without edit text
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kPanGraphicsTest
# XCMDs_Pan: Gestalt dbac/xttt, AppleEvent name coercions/AECreateList $0906/errors in the reply, sound channel cap, refused
# SPBRecord, PPCList zone, DrawJust slop, Finder process size
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kPanSystemTest
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kBasilisk2SystemTest

# Fonts installed in the System Folder's Fonts folder (FOND/NFNT strikes, sfnt embedded bitmaps for two-byte glyphs, drop install)
"$java_command" -ea -Dhz.sandbox=allow -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" InstalledFonts68kTest
# スムーズ拡大の拡大アルゴリズム(ブレゼンハム・バイキュービック・Scale2x+): 直線・矩形・単独の点・市松は鋭いまま、斜めは輪郭がなめらかに
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" SmoothScalerTest

# The web gateway for the VM's old browsers (WebGateway68k): plain HTTP to port 80 on the internet fetched over HTTPS, links made
# http://, headers and cookies an old browser cannot use, plain-HTTP hosts passed through, Bad Gateway (a local HTTPS server, keytool)
"$java_command" -ea -Djava.awt.headless=true -cp "$project_dir/build/classes:$test_classes_dir" WebGateway68kTest

# 68K application hosting (needs a display): windows/menus/text, dialogs/controls/TextEdit, MacTCP/DNR, host clipboard (text and pictures),
# extended version 2 pictures (the $0C00 header's srcRect, not picFrame, is the source space),
# picture recording through picSave (other ports stay out, a copied picSave records, a picture opened while one plays records,
# played PicComments reach the commentProc), SetPortPix leaving an old-style port alone, a real gdITable, GetCatInfo DirInfo size,
# custom WDEFs (frames, grow tracking, shaped structure regions, content kept white over never-drawn screen memory), Thread Manager, Text Services Manager, Object Support Library, text styles,
# windows opened beyond the screen kept on the usable display, the title bar that moves a full-screen program's game screen, direct 1-bit screen writes under a window off the 8-pixel grid (MacPaint strokes), gamma-table fades, sound commands queued behind notes (SndDoCommand) and async SndPlays behind sounds, no sound left playing after a program quits without disposing its channel, samples written into the compact-Mac sound buffer paced to the playback (silence and sound-off writes not),
# AppleTalk between two programs (NBP, ATP, DDP listeners, ADSP; in-process link only), BitMaps a compact-Mac program stores into its window record (MacPaint cursors),
# HyperCard 2.2's card window check (portBits.baseAddr = screenBits.baseAddr, else "Unexpected error 123453"),
# control panels and desk accessories in processes of their own (cdev messages; OpenDeskAcc, accEvent/accRun, close box),
# the in-window menu bar of Windows/Linux kept off modal dialogs,
# menus of a program polling GetKeys without event calls (Factory's day: items enabled reach the host bar, a host choice is pressed as its Command key),
# a host menu choice reaching a program that polls GetKeys but looks into its queue with EventAvail as the choice, not as its Command key (Kid Pix's Print with the Rubber Stamp tool),
# a HyperCard external's GetKeys key map let go when another application takes the keyboard (K-0Fighters' KStealKeyX kept a key released there held),
# a program's translated resources (Resource Translation… writes them apart from the program file; laid over at launch under a Japanese System, written back as the originals),
# windows shown with PaintWhite FALSE keeping the screen under them, 32-bit QuickDraw pixels with a zero pad byte, the active window behind others kept there on an OS activation (Bryce 2),
# SizeWindow keeping the window's pixels and adding only the uncovered content to the update region,
# visRgns of a program that writes the screen itself leaving out the windows in front (PlayerPRO's oscilloscope), what a change uncovers in the update region,
# screen-port drawing under a window mirrored into the device without counting as the program writing the screen (MacBench 5 graphics playback speed),
# no screen-saver mode when the windows leave only a sliver of the screen outside them (Kid Pix's Wacky TV dimming its corner), still one for a wide strip,
# a periodic extended Time Manager task re-primed from its deferred task (drift-free via tmWakeUp, the deferred task right after the timer), a double buffer ending at dbLastBuffer (4),
# a titled window with an empty rect at 0,0 kept off the display until moved and sized (AQUAZONE's "New Window"),
# PtToAngle with its Point passed by value and the angle scaled to the rect (AQUAZONE's fish headings),
# RndSeed random at every launch and taken by InitGraf (MacYahtzee's dice), -Dhz68k.rndseed fixing it,
# a Roman-script font's one-byte characters read as Mac OS Roman under a Japanese system ($A5 in Monaco = bullet: MacYahtzee's pips),
# a program's/stack's own Roman-script strike laid out one byte per glyph under a Japanese system (ブレイヴパーソン's map tiles: TextEdit, CharByte, decodeFor),
# a hidden full-screen window sized before it is shown gets a title bar, and a menu bar that only changes enabled states is updated in place (PageMill/QuickHelp),
# CopyBits through a program's own copy of a never-shown window's portBits reaching the screen, not the window's buffer (VISE's installer list),
# CountResources/GetIndResource/CountTypes/UniqueID skip extension files INIT 31 closed and detached files unless current (Nisus Writer's segment table took Apple Guide's CODE 6),
# SoftWindows 68K and its installer: a one-bit CopyBits source in srcOr paints the foreground colour (white Windows captions), PBGetVInfo of an
# unmounted volume's full path is nsvErr (the Installer's next floppy), PBGetVol names the volume under a working directory, ModalDialog sends a
# CDEF with contrlAction -1 autoTrack (pop-up menus), the pointer is in the menu bar while a host menu choice's mouse-down is taken,
# Canvas 3.5.4: a dialog picture item whose PICT is missing leaves ResError noErr ("Error loading palette"), CopyBits from a colour screen
# port's portBits reads the windows on the screen (pop-up palettes put back black),
# smooth zoom (text into a GWorld's hi-res plane, carried by CopyBits and ScrollRect, PaintRect/LineTo scaled up by Bresenham and Scale2x+, no ghost edges after same-colour wipes by QuickDraw or the program's own code)
# SampleMacPPCApp5: PPC Toolbox ports, MBSaveLoc at InitMenus, HSetVol(folder name, dirID), GetPictureFileHeader, the MIDI movie import,
# SCSetInfo's default progress proc, userState kept through SizeWindow/MoveWindow, windows left of/above the screen out of sight, the IC extension,
# content uncovered again is erased by the update's BeginUpdate (PaintOne) and HideControl invalidates only the control's rectangle (HyperCard's script window letters darkening)
# a window created hidden and shown over the whole game screen takes no Kaleidoscope frame (JumpStart: two title bars), a frame drawn in the window and dragged goes where the user put it
# a program a Macintosh Common Lisp launcher (Apple Dylan's IDE) launches runs in the launcher's address space: a partition of its own,
# each reads and writes the other's memory at the same addresses, low memory stays each one's own
# MacintoshGarden52-56: an INIT that lowers BufPtr gets memory of its own (not the stack), PrintDefault fills a TPrint kept in the
# program's globals in place (MacWrite 1.0), a check box or radio button no wider than its box shows no title (allShare)
# MacintoshGarden57-59: a desk accessory's WDEF window answers inSysWindow (Writing Guide DA), a 'cdev' file with CODE opens as a
# control panel (CinéMac savers), GetFrontProcess waits for the front program's first event call, a backdrop is cut to the screen (Amorphium)
# MacintoshGarden60-73: DIZero mounts the zeroed drive (AppDisk), ResLoad poked in low memory (Apple File Exchange), indexed GetWDInfo
# (System 6 Finder), no quit Apple event for a program that is not high-level-event aware (Launcher), void register PPC patch D0 (Events)
# MacintoshGarden74-88: SetCtlValue pins to the maximum when it is below the minimum (REALbasic empty pop-ups: Art Directors Toolkit),
# a partial suitcase of a classic family leaves its other sizes to the host outline (Times 14 via Equation Editor Fonts), a Disk Copy image of a PC floppy reported as MS-DOS
# MacintoshGarden821-825: a scheme's dialog tile at every depth and dropped for the program's own colour (3D Checkers, 3D Hearts installer),
# InvalRect while a dialog draws stays (3D Hearts installer), program-built Ptrs (p-System: A View to a Kill), backdrops larger than a buffer (123 with Hickory and Me)
# on Windows and Linux a frame drawn in the window (a Kaleidoscope scheme's document window) shows its title rows above the in-window menu bar
# MacintoshGarden826-830: InterfaceLib's C-string File Manager glue (fsopen, create ...: 80 Days Demo), a GWorld drawn into the buffer its
# program put in the record (3pm-slump), the next sound command only after a callBackCmd's routine has run (CarbonSndPlayDoubleBuffer)
# MacintoshGarden831-838: PNG readers get host PNGs as they are (Abbaye des Morts), write opens on a locked volume refused only at the write
# (MacPopulous installer's OpenRF), PowerPC StackSpace from a raised ApplLimit (Abalone), 'pltt' 0 loaded at InitWindows (Achtung Spitfire)
# MacintoshGarden854-857: a program's own PixMap with a Handle in baseAddr and CheckUpdate (Anira, Coldstone engine), plain glyphs of a DrawChar
# into a GWorld (its font sheet), folders called "." (Attack of the Ma-Ma's), 'sdec' '.mp3' (Age of Empires II)
# PowerMac 6500 Mac OS 9.1 disk with its own System Folder: Gestalt 'thds' bit 5 (QuickTime MPEG Extension), FSVars length (Disk First Aid),
# Internet Config component 2.0.7, Get/SetAlertBeepResID (SimpleSound), no AppleTalk services (HP LaserJet Utility), aliases to the old disk
# name on the startup disk (Photoshop 3.0), Contextual Menu Extension INIT and Open Transport's own libraries kept out
# Office 2001 (Word 2001 to its document window): MenuList NIL at a program's start (Office's CFM init started its Windows layer itself),
# the Appearance Manager's CDEFs 2-12/14-28/61-62 for System 8 and later, GetFolderDescriptor; 'AINI' extensions run like INITs
# (Location Manager Extension) with 'fold' bit 1, folder routing and _DispatchHelper; LMSetExpandMem (QuickTime VR's INIT read a freed
# ExpandMem), the Shared Library Manager's '!$fset' function 30
# MacintoshGarden839-843: Carbon port PixPat accessors on classic ports and copying back (Asshole II), DrawThemeTextBox without erase and
# justified without wrap, PICT bits through a shaped clipRgn (A Farewell to Kings), copy-protected disk image files (Airborne!), FSSpec
# (vRefNum, fsRtParID, volume name) = the volume (Akeyan Enigma's StuffIt InstallerMaker "Install into")
# SampleMacGames4: SuperCard standalones with Japanese card texts run under the Japanese System (MazeBrew), tolerant palette entries next to
# explicit ones and AnimatePalette through a palette the front window shares (Yoot Tower), BeginUpdate keeps an offscreen port (Escape Velocity),
# a BitMap made from an OpenPort port at the Mac Plus size is the screen (Fool's Errand Prologue)
# UltraHyperDisc games: a 'wctb' content colour of a GetNewWindow window fills its content only (Final Impact's sprites), OpenPort on a
# window record keeps it a window (WordSmith); picture text stretched with its frame (Barney Carnage), HideControl of a hidden control erases nothing (Chips & Dips Info)
for t in App68kSmokeTest App68kStartupChecksTest App68kLayerManagerTest App68kTextStyleTest App68kDialogTest App68kDialogCdefReentryTest App68kPpcPortAndFontTest App68kAppDiedEventTest App68kEditionManagerTest App68kSharedSpaceTest App68kDialogMenuBarTest App68kNetworkTest App68kOpenTransportTest App68kSegmentTest App68kWrappedJumpTableTest App68kCloseBoxTest App68kCommandQTest App68kForceQuitTest App68kQuitWaitTest App68kPictureSaveTest App68kPictureRecordingTest App68kExtendedPictureTest App68kPictureVersionTest App68kSmoothTextTest App68kScrollTest App68kHiddenWindowTest App68kHiddenWindowCopyTest App68kOutOfSightWindowTest App68kSendBehindTest App68kSendBehindActivateTest App68kCalcVisTest App68kActivateOrderTest App68kPaintWhiteTest App68kExposeEraseTest App68kWdefExposeEraseTest App68kUpdateRegionUnionTest App68kTimeManagerTest App68kTimeManagerDriftTest App68kSpeedTest App68kDirectScreenTest App68kDirectScreenUnalignedTest App68kScreenPortMirrorTest App68kSaverNarrowOutsideTest App68kGammaTest App68kVideoModeTest App68kDriveLabelTest App68kClipboardTest App68kWdefTest App68kWdefSwapTest App68kWdefContentTest App68kWdefGrowTest App68kWdefPortSizeTest App68kSizeWindowTest App68kEmptyMovieWindowTest App68kMetaCardToolboxTest App68kWingzToolboxTest App68kPtToAngleTest App68kRndSeedTest App68kSierraClockTest App68kRomanFontTextTest App68kOneByteStrikeTest App68kFontSubstitutionTest App68kContentColorCopyBitsTest App68kSoftWindowsToolboxTest App68kCanvasToolboxTest App68kWritingCenterToolboxTest App68kStorybookToolboxTest App68kLaunchEventCheckTest App68kControlPanelTest App68kDeskAccessoryTest App68kDragTest App68kHostDropTest App68kThreadTest App68kTsmTest App68kOslTest App68kOnScreenTest App68kScreenBarTest App68kThemedBackdropTest App68kPageMillHostTest App68kSoundDispatchTest App68kSoundQueueTest App68kDoubleBufferEndTest App68kSndPlayQueueTest App68kQuitSilenceTest App68kMidiManagerTest App68kViaSccTest App68kSoundBufferTest App68kAppleTalkTest App68kBottleneckTest App68kPaddedPictureSpoolTest App68kPokedPortBitsTest App68kCardWindowCheckTest App68kMapChainTest App68kResPreloadTest App68kResourceExitTest App68kIndexedResourceChainTest App68kSystemSessionChangesTest App68kPrivateZoneTest App68kMenuHookTest App68kMenuClickSetupTest App68kAppleMenuItemsTest App68kMenuBarHatchTest App68kKeyPollingMenuTest App68kEventAvailMenuTest App68kExternalKeyMapTest App68kNewWindowPortTest App68kSampleApp15Test App68kSampleApp16Test App68kSamplePpcApp5Test App68kSampleApp7Test App68kHeapGrabTest App68kDiskImageMountTest App68kTemporaryItemsTest App68kDesktopDatabaseTest App68kInstallerFoldersTest App68kGarden16Test App68kGarden18Test App68kGarden21Test App68kGarden23Test App68kGarden28Test App68kGarden48Test App68kGarden52Test App68kGarden57Test App68kGarden60Test App68kGarden74Test App68kGarden821Test App68kGarden89Test App68kVectorAnimationTest App68kGarden826Test App68kGarden831Test App68kGarden839Test App68kGarden93Test App68kGarden101Test App68kGarden109Test App68kGarden114Test App68kGarden844Test App68kGarden850Test App68kGarden854Test App68kPowerMac6500Test App68kOffice2001Test App68kGames4Test App68kUltraHyperGamesTest App68kSoleauGamesTest App68kUltraHyperTextTest App68kUltraHyperOtherTest App68kUpdateAgainTest App68kCompressedResourceTest App68kUnchangedUpdateResFileTest App68kDesktopCompanionTest App68kLowMemoryVectorsTest App68kWdefShapeTest App68kTitleBandTest App68kSmoothZoomTest App68kTranslationTest ResourceTranslationTest; do
	"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" "$t"
done

# Translating a program ahead (the launcher's "Resource Translation…"): its resource strings reach the cache without running it
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kTranslateAheadTest
# Resource Translation with AI Chat (LlmTranslation): texts collected without a translator, a request and JSON in parts,
# pasted answers kept (code blocks, several parts, lists; unusable ones asked again with a note), resources written
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" LlmTranslationTest
# Translating a stack (StackTranslation): button names, pop-up choices and field lines translated ahead and shown, data unchanged;
# a translation that would run out of its field drawn smaller (not headless: it paints fields)
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" StackTranslationTest
# A stack's own translations (StackLanguages, Languages/<tag>.po in the stack): names, pop-up choices, field lines, table
# rows and dialogs shown in HyperZebra's language with the data unchanged; pt-BR finds pt.po; localizedText
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" StackLanguagesTest
# The text in a stack's pictures (PictureTranslation, PictureOcr): lines found among letter-sized marks (not dithers, frames,
# pixel-art blocks), paragraphs vs labels, readings kept by the picture's content, a translated copy (wiped in the colour
# around, written in the letters' colour, the picture unchanged) shown from the stack's own catalog; really read with tesseract when installed
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" PictureTranslationTest
# Tesseract downloaded later (TesseractInstall): languages from a local server into the state folder's tessdata and
# removed again, own + added languages read together; on macOS the program ZIP unpacked into the state folder and used first
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" TesseractInstallTest
# The text in a program's PICT resources (PictTranslation): version 1/2 opcodes stepped over, text opcodes' strings
# translated in place (version 2 kept word-aligned), places drawn anew as a BitMap or direct pixels played by the VM's DrawPicture
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" PictTranslationTest

# A streaming mixer voice refills from its Source: the Sound Driver's four-tone record is read again while it plays
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" SoundStreamingVoiceTest
# Host audio only at plain rates (HostSampleRate): an 11127 Hz line broke CoreAudio after a minute (Quest for Glory I);
# double buffers are converted buffer by buffer and must join exactly, Clip streams are converted whole
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" HostSampleRateTest

# The compact Mac's sound buffer (SoundBase) as a DAC: samples in buffer order (pairs written back to front too), only
# with the sound on, never a stream for silence or a clear; DC removed; a BlockMove into the device region reaches it
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" SoundBuffer68kTest

"$java_command" -ea -cp "$project_dir/build/classes:$test_classes_dir" LauncherDockMenuTest
# Return in HyperZebra's own messages (one button: the default) and the end every export has: [its steps] [Show in Finder] [OK]
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" GDialogDefaultButtonTest
# What is over with is let go: a closed stack (its translator, extensions, script names, inlined functions), a PowerPC program
# that quit, a dialog closed with its close box
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" ReleasedMemoryTest
# Force Quit… of a stack from the launcher: a cantAbort loop ends without closeStack; a script thread stuck in a host call is replaced
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" StackForceQuitTest
# Several stacks running at once (StackSpaces): loops, globals and dialogs of their own, a script's go to one open beside it, close, force quit, quit
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" StacksTogetherTest
# A text document dropped on the launcher: the text viewer when no program for text is known, offered beside one that is
"$java_command" -ea -cp "$project_dir/build/classes:$test_classes_dir" TextDocumentDropTest
# A sound or movie file dropped on the launcher: the media player when no program for it is known, offered beside one that is
"$java_command" -ea -Dhz68k.xcmdmovie=native -cp "$project_dir/build/classes:$test_classes_dir" MediaDocumentDropTest

# The launcher window through a session (start-up behind a stack, Close Stack, reopening, a program in the dock, its own settings);
# the scratch state folder keeps the user's history out of it
launcher_state="$(mktemp -d "$test_scratch/state.XXXXXX")"
"$java_command" -ea -Dhz.sandbox=allow -Dhz.state.dir="$launcher_state" -cp "$project_dir/build/classes:$test_classes_dir" LauncherFlowTest

# MacWrite 2.2 の文書ヘッダー（先頭が 00 n ... で長さ欄が0）を MacBinary と誤認しない
"$java_command" -ea -cp "$project_dir/build/classes:$test_classes_dir" MacBinaryHeaderTest
# Standard File dialogs in the wide layout (the test expects it whatever the wideFileDialogs68k preference says)
"$java_command" -ea -Dhz.sandbox=allow -Dhz68k.standardfile=wide -cp "$project_dir/build/classes:$test_classes_dir" App68kStandardFileTest
# 64K ROM 時代のレイアウトの SFPGetFile/SFPPutFile ダイアログ（Font/DA Mover 4.1）: 一覧の上にポップアップの場所、一覧のない保存ダイアログに一覧
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kStandardFileOldLayoutTest
# SFPPutFile: an old-style hook sees the typed name in reply.fName (PageMaker 6 installer)
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" App68kSFPutReplyTest
# sfIsVolume: the desktop lists the disks; a selected disk is a volume (FSSpec vRefNum/fsRtParID/volume name), not a folder
"$java_command" -ea -Dhz.sandbox=allow -Dhz.launcher=false -Dhz68k.standardfile=guest -cp "$project_dir/build/classes:$test_classes_dir" App68kSfVolumeTest

# QTMovie/Movie XCMD playback through Apple's QuickTime extension: opt-in (skipped here), run by hand with
# -Dhz.test.qtservice=<a home folder whose virtual System Folder has QuickTime>
"$java_command" -ea -Dhz.sandbox=allow -cp "$project_dir/build/classes:$test_classes_dir" QuickTimeServiceTest

# An extended 'WIND' template's positioning word: GetNewWindow centres such a window on the screen instead of
# leaving it at the template's bounds (Ultimate Spell's main window, which otherwise sits in the top-left corner)
"$java_command" -ea -Dhz.sandbox=allow -Dhz68k.screen=800x600 -cp "$project_dir/build/classes:$test_classes_dir" App68kWindowPositionTest

# A wide display narrows the screen programs see (rowBytes within 8191) instead of lowering its depth
"$java_command" -ea -Dhz.sandbox=allow -Dhz68k.screen=2560x1440 -cp "$project_dir/build/classes:$test_classes_dir" App68kWideScreenTest
# A PowerPC program keeps the whole width (only the PixMap format's 14-bit rowBytes limits it: 4094 pixels at 32 bits); the 68K limit stays
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -Dhz68k.screen=2560x1440 -cp "$project_dir/build/classes:$test_classes_dir" PpcWideScreenTest
# A game reserving a DrawSprocket context switches the display mode: the program's screen takes the context's size and is restored at release
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcDrawSprocketScreenTest
# Video memory goes on past the screen: direct writes from a window hanging over the bottom edge stay in it (Revenge of Monsters)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcScreenMemorySlackTest
# The Display Manager lists the program's display modes and switches its screen (RezLib, Airburst)
"$java_command" -ea -Djava.awt.headless=true -Dhz.sandbox=allow -Dhz.launcher=false -cp "$project_dir/build/classes:$test_classes_dir" PpcDisplayManagerTest

# --- the tests have all been queued: wait for them, run those that need the machine alone, and report ---
wait
for test_entry in ${test_solo[@]+"${test_solo[@]}"}; do
	eval "run_test_job $test_entry"
done
exec 3>&-
if [[ ! -s "$test_scratch/results" ]]; then echo "no tests match:$test_filters" >&2; exit 1; fi
test_count="$(wc -l <"$test_scratch/results" | tr -d ' ')"
test_failed="$(awk -F '\t' '$2 != "ok" && $2 != "skipped" { print $3 }' "$test_scratch/results" | sort)"
test_skipped="$(awk -F '\t' '$2 == "skipped" { print $3 }' "$test_scratch/results" | sort)"
test_passed="$(awk -F '\t' '$2 == "ok" { print $3 }' "$test_scratch/results" | sort)"
test_seconds=$(( $(date +%s) - test_started ))
echo
echo "Slowest:"
sort -rn "$test_scratch/results" | head -5 | awk -F '\t' '{ printf "  %5d s  %s\n", $1, $3 }'
echo
# what did not run here: whole tests ("TEST SKIPPED: ") and the parts of passed tests ("TEST PART SKIPPED: "), with the reasons
test_skip_count=0
test_part_count=0
if [[ -n "$test_skipped" ]]; then
	echo "Skipped on this machine:"
	for test_name in $test_skipped; do
		printf '  %s: %s\n' "$test_name" "$(grep -m1 '^TEST SKIPPED: ' "$test_log_dir/$test_name.log" | cut -c15-)"
		test_skip_count=$(( test_skip_count + 1 ))
	done
	echo
fi
test_parts=""
for test_name in $test_passed; do
	if grep -q '^TEST PART SKIPPED: ' "$test_log_dir/$test_name.log"; then
		test_parts="$test_parts$(grep '^TEST PART SKIPPED: ' "$test_log_dir/$test_name.log" | cut -c20- | sort -u | sed "s/^/  $test_name: /")"$'\n'
		test_part_count=$(( test_part_count + 1 ))
	fi
done
if [[ -n "$test_parts" ]]; then
	echo "Passed with parts not checked on this machine:"
	printf '%s' "$test_parts"
	echo
fi
test_skip_note=""
if (( test_skip_count )); then test_skip_note=", $test_skip_count skipped"; fi
if (( test_part_count )); then test_skip_note="$test_skip_note, $test_part_count partly checked"; fi
if [[ -n "$test_failed" ]]; then
	for test_name in $test_failed; do
		echo "--- $test_name (build/test-logs/$test_name.log) ---"
		tail -n 12 "$test_log_dir/$test_name.log"
		echo
	done
	echo "$(printf '%s\n' "$test_failed" | wc -l | tr -d ' ') of $test_count test(s) failed$test_skip_note ($(( test_seconds / 60 )) min $(( test_seconds % 60 )) s):"
	printf '  %s\n' $test_failed
	exit 1
fi
if (( test_skip_count )); then
	echo "All $(( test_count - test_skip_count )) test(s) that ran passed$test_skip_note, of $test_count ($(( test_seconds / 60 )) min $(( test_seconds % 60 )) s)."
else
	echo "All $test_count test(s) passed$test_skip_note ($(( test_seconds / 60 )) min $(( test_seconds % 60 )) s)."
fi
