#!/bin/sh
# Desktop tests for the pure-Java classes (engine, names,
# paths, kinds, catalogue JSON). No Android needed.
set -e
cd "$(dirname "$0")/.."
JDK="$HOME/workspace/toolchain/jdk17/bin"
if [ -x "$JDK/javac" ]; then PATH="$JDK:$PATH"; fi
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
SRC=app/src/main/java/com/cjd/ziijhaydupe
javac -encoding UTF-8 -d "$OUT" \
  "$SRC/DupeEngine.java" "$SRC/NameNormalizer.java" \
  "$SRC/PrivPaths.java" "$SRC/FileKind.java" \
  "$SRC/MiniJson.java" "$SRC/Catalogue.java" \
  "$SRC/PhotoSimilarity.java" "$SRC/WhatsNew.java" \
  "$SRC/SchedulePolicy.java" "$SRC/AccentThemes.java" \
  "$SRC/Friendly.java" "$SRC/GuideLogic.java" \
  "$SRC/BackNav.java" "$SRC/ReportLogic.java" \
  desktop-test/TestDupe.java
java -cp "$OUT" TestDupe
