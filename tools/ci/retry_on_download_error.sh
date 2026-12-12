#!/usr/bin/env bash
# Run a command; if it fails only because a dependency download was refused or rate limited
# (HTTP 429 and similar from the package mirrors, a plugin or artifact the mirror did not serve this time, a timeout),
# wait and run it again, up to four tries in all.
# Any other failure (a failing test, a compile error) is returned at once.
# Gradle remembers a module it could not find, so after a missing module a Gradle command is retried with
# --refresh-dependencies: without it, every retry fails in seconds on the cached miss instead of asking the repository again.
set -uo pipefail
[ "$#" -gt 0 ] || { echo "usage: $0 command [args...]" >&2; exit 2; }
log="$(mktemp)"
trap 'rm -f "$log"' EXIT
refresh=()
for attempt in 1 2 3 4; do
  "$@" "${refresh[@]}" 2>&1 | tee "$log"
  status=${PIPESTATUS[0]}
  [ "$status" -eq 0 ] && exit 0
  if grep -qE "Received status code (429|502|503|504) from server|Too Many Requests|MavenArtifactFetcher|could not resolve plugin artifact|Could not GET |Read timed out|Connection reset|Could not resolve all (files|artifacts|dependencies)" "$log" && [ "$attempt" -lt 4 ]; then
    echo "::warning::dependency download failed (attempt $attempt of 4); retrying in $((attempt * 45)) s"
    sleep $((attempt * 45))
    # only for a module Gradle could not find: refreshing everything after a rate limit would only add requests
    # (Gradle wraps a rate limit in "Could not resolve all ..." too, so that line alone is not a miss)
    refresh=()
    if grep -qE "could not resolve plugin artifact|was not found in any of the following sources|Could not find " "$log" \
      && ! grep -qE "Received status code (429|5[0-9][0-9])|Too Many Requests|Read timed out|Connection reset" "$log"; then
      case "$(basename "$1")" in gradlew|gradle) refresh=(--refresh-dependencies) ;; esac
    fi
    continue
  fi
  exit "$status"
done
