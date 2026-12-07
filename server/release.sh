#!/usr/bin/env bash
# Publishes the current KittyAddon build as the update players get: builds the jar for each Minecraft version given
# (default 26.2), puts it beside a latest.json in public/updates/<version>/, and redeploys the relay.
# Usage: server/release.sh [minecraft versions...]
set -euo pipefail
cd "$(dirname "$0")"
[ -x .node/bin/node ] && export PATH="$PWD/.node/bin:$PATH"
command -v node >/dev/null || { echo "Run ./setup.sh first."; exit 1; }

versions=("$@"); [ ${#versions[@]} -eq 0 ] && versions=(26.2)
for mc in "${versions[@]}"; do
  echo "Building for $mc..."
  (cd .. && ./gradlew build -Pmc="$mc" -q)
  # The jar for the version being released, not an older build still lying in build/libs
  version=$(grep -E '^mod_version=' ../gradle.properties | cut -d= -f2)
  file="kittyaddon-$version+$mc.jar"
  jar="../build/libs/$file"
  [ -f "$jar" ] || { echo "Build didn't make $file"; exit 1; }
  dir=public/updates/$mc
  rm -rf "$dir"; mkdir -p "$dir"
  cp "$jar" "$dir/$file"
  sha=$(sha256sum "$dir/$file" | cut -d' ' -f1)
  printf '{"version":"%s","file":"%s","sha256":"%s"}\n' "$version" "$file" "$sha" > "$dir/latest.json"
  echo "  $file ($version)"
done

# Mojang's public keys, built in because their servers refuse requests from Cloudflare
curl -fsSL https://api.minecraftservices.com/publickeys -o src/mojang-keys.json
npx wrangler deploy
echo "Released. Players with Auto Updater on are offered it when they next join a world."
