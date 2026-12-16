#!/usr/bin/env bash
# Runs ./gradlew with the given arguments. When Gradle fails to resolve a plugin or a dependency (Maven Central answers
# GitHub's shared runners with 429, too many requests, now and then: "Plugin ... was not found", "Could not resolve"),
# it tries once more after 60 seconds with --info and prints the lines that say why. Any other failure (a test, a lint)
# fails at once.
set -uo pipefail

log=$(mktemp)
./gradlew "$@" 2>&1 | tee "$log"
status=${PIPESTATUS[0]}
if [ "$status" -eq 0 ]; then
  exit 0
fi
if ! grep -qE 'was not found in any of the following sources|Could not resolve|Could not GET|Could not HEAD' "$log"; then
  exit "$status"
fi

echo "::warning title=Gradle::Resolving a plugin or dependency failed; trying once more in 60 s with --info"
sleep 60
retry_log=$(mktemp)
./gradlew "$@" --info > "$retry_log" 2>&1
status=$?
if [ "$status" -ne 0 ]; then
  echo "::group::Why resolving failed"
  grep -nE 'Caused by|What went wrong|status code|Could not (GET|HEAD|resolve)|Received|refused|timed out|SSL|denied|mirror|settings\.xml|Resource missing' "$retry_log" | head -150
  echo "::endgroup::"
fi
tail -40 "$retry_log"
exit "$status"
