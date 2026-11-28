#!/usr/bin/env bash
set -euo pipefail
umask 077
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"

target=${1:-}
if [[ $target == proxy ]]; then
  jar=velocity.jar
  min=256M
  max=512M
  args=()
elif [[ $target == queue || $target =~ ^lobby-[a-z0-9]+(-[a-z0-9]+)*$ ]]; then
  jar=paper.jar
  min=512M
  max=1G
  args=(--nogui)
  if [[ $target == queue ]]; then
    max=768M
  fi
else
  echo "Użycie: bash start.sh proxy | queue | lobby-nazwa" >&2
  exit 2
fi

if [[ ! -d network/$target || ! -f downloads/$jar ]]; then
  echo "Nie znaleziono serwera $target. Najpierw uruchom setup.sh." >&2
  exit 1
fi
jar=$PWD/downloads/$jar
cd -- "network/$target"
exec java "-Xms${JAVA_MIN_HEAP:-$min}" "-Xmx${JAVA_MAX_HEAP:-$max}" -jar "$jar" "${args[@]}"
