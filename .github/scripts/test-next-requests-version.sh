#!/usr/bin/env bash
# Tests for next-requests-version.sh. Run: .github/scripts/test-next-requests-version.sh
set -u
here=$(cd "$(dirname "$0")" && pwd)
script="$here/next-requests-version.sh"
fail=0

check() { # name, literal, tags (newline separated), expected output
  local actual
  actual=$(printf '%s\n' "$3" | "$script" "$2" 2>/dev/null) || actual="ERROR"
  if [ "$actual" = "$4" ]; then echo "ok   $1"; else echo "FAIL $1: expected '$4', got '$actual'"; fail=1; fi
}

tag() { printf 'abc123\trefs/tags/%s\n' "$@"; }

check "next after 11" "0.20.0-requests.11" "$(tag v0.20.0-requests.10 v0.20.0-requests.11)" "0.20.0-requests.12"
check "numeric not string: 10 beats 9" "0.20.0-requests.1" "$(tag v0.20.0-requests.9 v0.20.0-requests.10)" "0.20.0-requests.11"
check "no tags uses literal" "0.20.0-requests.11" "" "0.20.0-requests.11"
check "hand bump above tags wins" "0.20.0-requests.20" "$(tag v0.20.0-requests.11)" "0.20.0-requests.20"
check "other base ignored" "0.21.0-requests.1" "$(tag v0.20.0-requests.11)" "0.21.0-requests.1"
check "hand-made tags ignored" "0.20.0-requests.11" "$(tag v0.20.0-requests.11 v0.20.0-requests.12-beta v0.20.0-requests.x v0.20.0-requestsX.99 v1.0.0)" "0.20.0-requests.12"
check "base dots are literal" "0.20.0-requests.3" "$(tag v0x20x0-requests.50)" "0.20.0-requests.3"
check "past 99 fails" "0.20.0-requests.11" "$(tag v0.20.0-requests.99)" "ERROR"
check "literal without suffix fails" "0.20.0" "" "ERROR"

exit $fail
