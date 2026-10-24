#!/usr/bin/env bash
set -euo pipefail
# A queued run owns its original source commit. Manifest synchronization and
# documentation may advance main without changing what that run will build.
source_ref="$1"
main_ref="$2"
git merge-base --is-ancestor "$source_ref" "$main_ref"
if ! git diff --quiet "$source_ref" "$main_ref" -- app scripts .github/workflows/android-release.yml release/CHANGELOG.md; then
  echo 'main has newer application or release code; publish the current main instead.' >&2
  exit 1
fi
