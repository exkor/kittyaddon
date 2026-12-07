#!/usr/bin/env bash
# Sets up the cosmetics relay on Cloudflare: gets Node (into server/.node, if it isn't installed), installs Wrangler,
# logs you in to Cloudflare (a browser page asks you to allow it), deploys, then points the mod at the new relay
# for both cosmetics and updates. Publish a new mod version with release.sh.
# Safe to run again; it redeploys.
set -euo pipefail
cd "$(dirname "$0")"

NODE_VERSION=v24.22.2
if ! command -v node >/dev/null 2>&1; then
  if [ ! -x .node/bin/node ]; then
    case "$(uname -m)" in x86_64) arch=x64 ;; aarch64|arm64) arch=arm64 ;; *) echo "Unsupported CPU: $(uname -m)"; exit 1 ;; esac
    os=$(uname -s | tr '[:upper:]' '[:lower:]')
    echo "Downloading Node $NODE_VERSION..."
    mkdir -p .node
    curl -fsSL "https://nodejs.org/dist/$NODE_VERSION/node-$NODE_VERSION-$os-$arch.tar.xz" | tar -xJ --strip-components=1 -C .node
  fi
  export PATH="$PWD/.node/bin:$PATH"
fi

echo "Installing Wrangler..."
npm install --no-audit --no-fund --loglevel=error

if ! npx wrangler whoami 2>/dev/null | grep -q "associated with the email"; then
  echo "Opening Cloudflare in your browser: log in (or sign up for free) and allow Wrangler."
  npx wrangler login
fi

# Mojang's public keys, built in because their servers refuse requests from Cloudflare
curl -fsSL https://api.minecraftservices.com/publickeys -o src/mojang-keys.json
echo "Deploying..."
out=$(npx wrangler deploy 2>&1 | tee /dev/stderr)
host=$(grep -oE 'https://[a-zA-Z0-9.-]+\.workers\.dev' <<<"$out" | head -1 | sed 's#https://##')
if [ -z "$host" ]; then
  echo "Deployed, but couldn't find the workers.dev address above. Put wss://<address>/ws in CosmeticsSync.kt yourself."
  exit 1
fi
url="wss://$host/ws"

misc=../src/main/kotlin/com/exkor/kittyaddon/features/impl/misc
sed -i -E "s#(private const val DEFAULT_SERVER = )\"[^\"]*\"#\1\"$url\"#" "$misc/CosmeticsSync.kt"
sed -i -E "s#(private const val UPDATE_BASE = )\"[^\"]*\"#\1\"https://$host/updates\"#" "$misc/AutoUpdater.kt"
echo
echo "Relay is live at $url; the mod now uses it for cosmetics and updates (rebuild the mod)."
