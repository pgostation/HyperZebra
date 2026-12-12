#!/usr/bin/env bash
set -euo pipefail

project_dir="$(cd "$(dirname "$0")" && pwd)"
classes_dir="$project_dir/build/classes"
jar_file="$project_dir/build/HyperZebra.jar"

if [[ -n "${JAVA_HOME:-}" ]]; then
	javac_command="$JAVA_HOME/bin/javac"
	jar_command="$JAVA_HOME/bin/jar"
elif [[ -x "/opt/homebrew/opt/openjdk/bin/javac" ]]; then
	javac_command="/opt/homebrew/opt/openjdk/bin/javac"
	jar_command="/opt/homebrew/opt/openjdk/bin/jar"
elif [[ -x "/usr/local/opt/openjdk/bin/javac" ]]; then
	javac_command="/usr/local/opt/openjdk/bin/javac"
	jar_command="/usr/local/opt/openjdk/bin/jar"
else
	javac_command="$(command -v javac)"
	jar_command="$(command -v jar)"
fi

rm -rf "$classes_dir"
mkdir -p "$classes_dir"

# The sources are under src/, one folder per area (src/README.md); they all stay in the default package.
# src/ffm needs Java 22 and is compiled on its own below.
main_sources=()
while IFS= read -r -d '' source_file; do main_sources+=("$source_file"); done \
	< <(find "$project_dir/src" -name '*.java' -not -path "$project_dir/src/ffm/*" -print0)
"$javac_command" --release 17 -encoding UTF-8 -d "$classes_dir" "${main_sources[@]}"
# Optional helpers that need the Foreign Function API (Java 22+): loaded by reflection, skipped on older JDKs
# (compiled against the main classes: the controller sources implement GamepadHost.Source).
if ! "$javac_command" --release 22 -encoding UTF-8 -cp "$classes_dir" -d "$classes_dir" "$project_dir"/src/ffm/*.java 2>/dev/null; then
	echo "FFM helpers (src/ffm/) skipped: javac does not support --release 22"
fi
# The user interface languages (International): the lang/*.po catalogs go into the jar as lang/<tag>.po
mkdir -p "$classes_dir/lang"
cp "$project_dir"/lang/*.po "$classes_dir/lang/"
# The official extensions' modules (Extensions.java): Box2D 3.1.0 as prebuilt WebAssembly, run by WasmVm
mkdir -p "$classes_dir/extensions"
cp "$project_dir"/native/box2d/box2d.wasm "$classes_dir/extensions/"
# The Godot runtime (src/godot/GodotRuntime.java): godot/addon/hyperzebra into the jar as godot/hyperzebra/, with
# index.txt, the list of its files (an exported Godot project gets a copy)
rm -rf "$classes_dir/godot"
mkdir -p "$classes_dir/godot"
cp -R "$project_dir/godot/addon/hyperzebra" "$classes_dir/godot/"
(cd "$classes_dir/godot/hyperzebra" && find . -type f ! -name index.txt ! -name '.*' | sed 's|^\./||' | LC_ALL=C sort > index.txt)
# Enable-Native-Access lets the FFM helpers call libc without the "restricted method" warning (Java 22+ honours it in the manifest).
# Add-Exports lets MidiHost68k open the JDK synthesizer (com.sun.media.sound) with a short latency for MIDI played live.
printf 'Enable-Native-Access: ALL-UNNAMED\nAdd-Exports: java.desktop/com.sun.media.sound\n' > "$classes_dir/../manifest.txt"
"$jar_command" --create --file "$jar_file" --main-class HyperZebra --manifest "$classes_dir/../manifest.txt" -C "$classes_dir" .

echo "Built $jar_file"
