#!/usr/bin/env bash
# Prints the version the next release gets.
#
#   next-requests-version.sh <requestsVersion literal from app/build.gradle.kts> < `git ls-remote --tags` output
#
# The base (e.g. 0.20.0) comes from the literal. The number is the highest existing
# v<base>-requests.<N> tag plus one, but never below the literal's own number, so a hand
# bump in build.gradle.kts still works. Tags that are not exactly v<base>-requests.<N> are ignored.
# Fails when N would pass 99: versionCode (buildSrc getVersionCode) has two digits for it.
set -eu

literal=${1:?usage: next-requests-version.sh <requestsVersion>}
if ! [[ "$literal" =~ ^([0-9]+\.[0-9]+\.[0-9]+)-requests\.([0-9]+)$ ]]; then
  echo "requestsVersion '$literal' is not <major>.<minor>.<patch>-requests.<N>" >&2
  exit 1
fi
base=${BASH_REMATCH[1]}
next=${BASH_REMATCH[2]}

while read -r _ ref; do
  tag=${ref#refs/tags/}
  if [[ "$tag" =~ ^v([0-9]+\.[0-9]+\.[0-9]+)-requests\.([0-9]+)$ ]] && [ "${BASH_REMATCH[1]}" = "$base" ]; then
    n=$((10#${BASH_REMATCH[2]}))
    [ $((n + 1)) -gt "$next" ] && next=$((n + 1))
  fi
done

if [ "$next" -gt 99 ]; then
  echo "requests number $next is above 99: versionCode would collide. Raise the base version." >&2
  exit 1
fi
echo "$base-requests.$next"
