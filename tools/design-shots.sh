#!/usr/bin/env bash
# Pictures of Valence's real screens on a staged phone (a wallpaper, twenty-one apps, the sample Discover feed), for design
# review: folded and unfolded, light and dark. Drawn on the JVM by Robolectric (app/src/test/.../design/DesignShots.kt),
# so no device or emulator is needed. CI attaches them to every run as the "design-shots" artifact.
# Usage: tools/design-shots.sh [folder]    (default: build/design-shots)
set -euo pipefail
dir="$(realpath -m "${1:-$(dirname "$0")/../build/design-shots}")"
cd "$(dirname "$0")/.."
mkdir -p "$dir"
./gradlew --console=plain :app:testDebugUnitTest --tests 'io.github.namanwtf.valence.design.*' --rerun -Pvalence.shots="$dir"
echo "$dir"
