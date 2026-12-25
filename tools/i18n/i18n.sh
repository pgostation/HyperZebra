#!/usr/bin/env bash
# The user interface catalogs (lang/*.po): see lang/README.md and I18nTool.java.
#   tools/i18n/i18n.sh pot | update <tag>... | status
set -euo pipefail
project_dir="$(cd "$(dirname "$0")/../.." && pwd)"
if [[ -n "${JAVA_HOME:-}" ]]; then java_bin="$JAVA_HOME/bin"
elif [[ -x "/opt/homebrew/opt/openjdk/bin/javac" ]]; then java_bin="/opt/homebrew/opt/openjdk/bin"
elif [[ -x "/usr/local/opt/openjdk/bin/javac" ]]; then java_bin="/usr/local/opt/openjdk/bin"
else java_bin="$(dirname "$(command -v javac)")"; fi
classes="$project_dir/build/classes"
[[ -f "$classes/International.class" ]] || "$project_dir/build.sh" >/dev/null
tool_classes="$project_dir/build/i18n-classes"
mkdir -p "$tool_classes"
"$java_bin/javac" --release 17 -encoding UTF-8 -cp "$classes" -d "$tool_classes" "$project_dir/tools/i18n/I18nTool.java"
cd "$project_dir"
"$java_bin/java" -Djava.awt.headless=true -cp "$classes:$tool_classes" I18nTool "$@"
