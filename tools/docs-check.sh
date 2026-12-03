#!/usr/bin/env bash
# Checks docs/ the way the website's generator (sigeto) will see it: builds a throwaway site whose one
# part is an include of this repository's docs/, with the website's own templates, and fails on any
# error (a dangling link or image, an unknown #anchor, a second markdown file in a directory).
#
#   tools/docs-check.sh [OUTPUT_DIR]
#
# OUTPUT_DIR (default: a temporary directory, removed afterwards) keeps the generated html, to look at
# in a browser: OUTPUT_DIR/rubberrouter/index.html.
# SITE_REPO (default ~/git/fjalvingh.github.io) is the website's repository; its generator jar is
# sitegenerator/target/sitegen.jar (built with `mvn -q package -DskipTests` there).
set -euo pipefail

repo=$(cd "$(dirname "$0")/.." && pwd)
site_repo=${SITE_REPO:-$HOME/git/fjalvingh.github.io}
jar=$site_repo/sitegenerator/target/sitegen.jar
templates=$site_repo/site/templates
[ -f "$jar" ] || { echo "no generator at $jar: run 'mvn -q package -DskipTests' in $site_repo/sitegenerator" >&2; exit 2; }
[ -d "$templates" ] || { echo "no templates at $templates" >&2; exit 2; }

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/site/content/rubberrouter"
cp -r "$templates" "$work/site/templates"
printf '# Documentation check\n\n[RubberRouter](rubberrouter/index.md)\n' > "$work/site/content/index.md"
echo "$repo/docs" > "$work/site/content/rubberrouter/include.txt"

out=${1:-$work/out}
log=$work/log
status=0
java -jar "$jar" -i "$work/site" -o "$out" > "$log" 2>&1 || status=$?
if [ $status -ne 0 ] || grep -qE '^(Error|Exception)|Exception:' "$log"; then
  cat "$log" >&2
  echo "docs-check: FAILED" >&2
  exit 1
fi
grep -E '^Found ' "$log" || true
echo "docs-check: OK${1:+ (html in $out/rubberrouter/index.html)}"
