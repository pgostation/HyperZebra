#!/usr/bin/env bash
set -euo pipefail

# Builds the two archive expanders HyperZebra ships beside itself, each a jar that also runs on its own:
#   build/expanders/Peeler.jar  StuffIt, Compact Pro, BinHex, MacBinary (Java port of pappadf's Peeler, MIT)
#   build/expanders/jLHA.jar    LHA/MacLHA (Michel Ishizuka's jLHA library + a front end that keeps Mac forks)
# Their licences go beside them (LICENSE-Peeler.txt, LICENSE-jLHA.txt). HyperZebra finds the jars in Expanders/ next to the
# program in a release (AppPaths.distributionDirectory) or in build/expanders/ in the project tree (MacArchives.java).
# usage: expanders/build.sh [output folder]

expanders_dir="$(cd "$(dirname "$0")" && pwd)"
project_dir="$(cd "$expanders_dir/.." && pwd)"
out_dir="${1:-$project_dir/build/expanders}"

if [[ -n "${JAVA_HOME:-}" ]]; then
	javac_command="$JAVA_HOME/bin/javac"; jar_command="$JAVA_HOME/bin/jar"
elif [[ -x "/opt/homebrew/opt/openjdk/bin/javac" ]]; then
	javac_command="/opt/homebrew/opt/openjdk/bin/javac"; jar_command="/opt/homebrew/opt/openjdk/bin/jar"
elif [[ -x "/usr/local/opt/openjdk/bin/javac" ]]; then
	javac_command="/usr/local/opt/openjdk/bin/javac"; jar_command="/usr/local/opt/openjdk/bin/jar"
else
	javac_command="$(command -v javac)"; jar_command="$(command -v jar)"
fi

work="$out_dir/.work"
rm -rf "$work"
mkdir -p "$work" "$out_dir"

# one jar: $1 name, $2 main class, $3 source encoding, then source folders
build_jar() {
	local name="$1" main="$2" encoding="$3"; shift 3
	local classes="$work/$name"
	mkdir -p "$classes"
	local sources=()
	for dir in "$@"; do
		while IFS= read -r -d '' f; do sources+=("$f"); done < <(find "$dir" -name '*.java' -print0)
	done
	"$javac_command" --release 17 -nowarn -Xlint:none -encoding "$encoding" -d "$classes" "${sources[@]}" 2>&1 | grep -v '^Note: ' || true
	[[ -f "$classes/${main//.//}.class" ]] || { echo "expanders: $name did not compile" >&2; exit 1; }
	# resources kept next to the sources (jLHA's lha.properties)
	for dir in "$@"; do
		(cd "$dir" && find . -type f ! -name '*.java' -print0 | while IFS= read -r -d '' r; do mkdir -p "$classes/$(dirname "$r")"; cp "$r" "$classes/$r"; done)
	done
	printf 'HyperZebra-Expander: %s\nImplementation-Title: %s\n' "$main" "$name" > "$work/$name.mf"
	"$jar_command" --create --file "$out_dir/$name.jar" --main-class "$main" --manifest "$work/$name.mf" -C "$classes" .
}

# the common front end (hzexpand) is UTF-8; jLHA's own sources are Shift_JIS, compiled on their own first
build_jar Peeler peeler.Peeler UTF-8 "$expanders_dir/common/src" "$expanders_dir/peeler/src"
mkdir -p "$work/jLHA"
jlha_lib=()
while IFS= read -r -d '' f; do jlha_lib+=("$f"); done < <(find "$expanders_dir/jlha/src/jp" -name '*.java' -print0)
"$javac_command" --release 17 -nowarn -Xlint:none -encoding Shift_JIS -d "$work/jLHA" "${jlha_lib[@]}" 2>&1 | grep -v '^Note: ' || true
"$javac_command" --release 17 -nowarn -Xlint:none -encoding UTF-8 -cp "$work/jLHA" -d "$work/jLHA" \
	$(find "$expanders_dir/common/src" "$expanders_dir/jlha/src/jlha" -name '*.java') 2>&1 | grep -v '^Note: ' || true
[[ -f "$work/jLHA/jlha/JLha.class" ]] || { echo "expanders: jLHA did not compile" >&2; exit 1; }
(cd "$expanders_dir/jlha/src" && find jp -type f ! -name '*.java' -print0 | while IFS= read -r -d '' r; do mkdir -p "$work/jLHA/$(dirname "$r")"; cp "$r" "$work/jLHA/$r"; done)
printf 'HyperZebra-Expander: jlha.JLha\nImplementation-Title: jLHA\n' > "$work/jLHA.mf"
"$jar_command" --create --file "$out_dir/jLHA.jar" --main-class jlha.JLha --manifest "$work/jLHA.mf" -C "$work/jLHA" .

cp "$expanders_dir/peeler/LICENSE" "$out_dir/LICENSE-Peeler.txt"
cp "$expanders_dir/jlha/LICENSE" "$out_dir/LICENSE-jLHA.txt"
cp "$expanders_dir/README-release.txt" "$out_dir/README.txt"
rm -rf "$work"
echo "Built $out_dir/Peeler.jar and $out_dir/jLHA.jar"
