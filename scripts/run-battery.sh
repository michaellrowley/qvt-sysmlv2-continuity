#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"

core_jar="target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT.jar"
reference_generator_jar="target/sysml-v2-qvt-continuity-1.0.0-SNAPSHOT-reference-generator.jar"
if [[ ! -f "$core_jar" || ! -f "$reference_generator_jar" ]]; then
  scripts/build.sh >/dev/null
fi

java -cp "$core_jar:$reference_generator_jar" \
  org.github.michaellrowley.sysmlqvt.Main \
  qvto \
  --input examples/battery_lifecycle.qvto \
  --workspace target/qvto-battery-dry \
  --dry-run

java -cp "$core_jar:$reference_generator_jar" \
  org.github.michaellrowley.sysmlqvt.Main \
  qvto \
  --input examples/battery_lifecycle.qvto \
  --workspace target/qvto-battery-live
