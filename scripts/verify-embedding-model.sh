#!/usr/bin/env bash
# Verifies the pinned multilingual embedding model (Dockerfile) against Hugging Face, the same way the
# Docker build does (ADD --checksum), and downloads it for the cross-lingual smoke test.
# Usage: scripts/verify-embedding-model.sh <download dir>
# Needs network access to huggingface.co (GitHub runners have it). Prints the upstream main revision too,
# so a model bump starts from a known commit.
set -euo pipefail

DIR="${1:?usage: $0 <download dir>}"
DOCKERFILE="$(dirname "$0")/../Dockerfile"
REPO=$(sed -n 's/^ARG EMBEDDING_MODEL_REPO=//p' "$DOCKERFILE")
REV=$(sed -n 's/^ARG EMBEDDING_MODEL_REVISION=//p' "$DOCKERFILE")
[ -n "$REPO" ] && [ -n "$REV" ] || { echo "EMBEDDING_MODEL_REPO/REVISION not found in Dockerfile" >&2; exit 1; }

echo "Pinned: $REPO @ $REV"
echo "Upstream main: $(curl -fsSL "https://huggingface.co/api/models/$REPO/revision/main" | sed -n 's/.*"sha":"\([0-9a-f]\{40\}\)".*/\1/p' | head -n1)"

mkdir -p "$DIR"
status=0
# Each "ADD --checksum=sha256:<sum> .../resolve/${EMBEDDING_MODEL_REVISION}/<path> /app/models/..." line.
while read -r sum path; do
  [ -n "$sum" ] || continue
  url="https://huggingface.co/$REPO/resolve/$REV/$path"
  out="$DIR/$(basename "$path")"
  curl -fsSL --retry 3 -o "$out" "$url"
  actual=$(sha256sum "$out" | cut -d' ' -f1)
  if [ "$actual" = "$sum" ]; then
    echo "OK   $path $actual"
  else
    echo "FAIL $path expected $sum actual $actual" >&2
    status=1
  fi
done < <(grep -A1 -E '^ADD .*--checksum=sha256:' "$DOCKERFILE" | tr -d '\\' | tr '\n' ' ' | sed 's/--checksum/\nchecksum/g' \
  | sed -n 's/^checksum=sha256:\([0-9a-f]*\).*resolve\/\${EMBEDDING_MODEL_REVISION}\/\([^ ]*\).*/\1 \2/p'; echo)
exit $status
