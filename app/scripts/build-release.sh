#!/usr/bin/env bash
set -euo pipefail
project_root="$(cd "$(dirname "$0")/.." && pwd)"
export EREAD_SIGNING_PROPERTIES="${EREAD_SIGNING_PROPERTIES:-$HOME/.config/eread/signing/release.properties}"
if [[ ! -f "$EREAD_SIGNING_PROPERTIES" ]]; then
  echo "Set EREAD_SIGNING_PROPERTIES to your private production signing configuration." >&2
  exit 1
fi
tasks=(:app:assembleRelease)
if [[ "${EREAD_VERIFY_RELEASE:-0}" == "1" ]]; then
  tasks=(:app:testDebugUnitTest :app:assembleRelease :app:lintRelease)
fi
"$project_root/gradlew" -p "$project_root" "${tasks[@]}" --console=plain "$@"
version="$(sed -n 's/.*versionName = "\([^"]*\)".*/\1/p' "$project_root/app/build.gradle.kts")"
output="$project_root/../release/android/ERead-$version-release.apk"
cp "$project_root/app/build/outputs/apk/release/app-release.apk" "$output"
(cd "$(dirname "$output")" && shasum -a 256 "$(basename "$output")") > "$output.sha256"
# R8 obfuscates class names; without this mapping the release build's crash stacks
# can never be deobfuscated. Missing mapping is a loud warning, not a silent skip.
mapping="$project_root/app/build/outputs/mapping/release/mapping.txt"
if [[ -f "$mapping" ]]; then
  cp "$mapping" "$(dirname "$output")/ERead-$version-release.mapping.txt"
else
  echo "WARNING: R8 mapping.txt not found; crash stacks for this build cannot be deobfuscated." >&2
fi
echo "Signed Release APK: $output"
