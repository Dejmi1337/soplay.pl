#!/usr/bin/env bash
set -euo pipefail
umask 077
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"

name=${1:-}
port=${2:-}
if (( $# != 0 )); then
  if (( $# != 2 )) || [[ ! $name =~ ^lobby-[a-z0-9]+(-[a-z0-9]+)*$ ]] ||
     [[ ! $port =~ ^[1-9][0-9]{3,4}$ ]] || (( port < 1024 || port > 65535 )); then
    echo "Użycie: bash setup.sh [lobby-nazwa port]" >&2
    exit 2
  fi
  if [[ $port == 25569 ]]; then
    echo "Port 25569 jest zarezerwowany dla kolejki." >&2
    exit 2
  fi
fi

plugin=downloads/soplay-lobby.jar
if [[ ! -f $plugin ]]; then
  plugin=../target/soplay-lobby.jar
fi
if [[ ! -f $plugin ]]; then
  echo "Nie znaleziono pluginu. W repozytorium uruchom mvn -B verify." >&2
  exit 1
fi

mkdir -p downloads network/proxy/plugins/soplay-lobby
user_agent='soplay-lobby/1.0 (https://github.com/Dejmi1337/soplay.pl)'
tmp=
trap 'if [[ -n $tmp ]]; then rm -f -- "$tmp"; fi' EXIT

get_server() {
  local target=$1 filename=$2 hash=$3
  if [[ -f $target ]]; then
    if printf '%s  %s\n' "$hash" "$target" | sha256sum --check --status; then
      return
    fi
    echo "Błędna suma SHA-256: $target. Usuń ten plik i ponów instalację." >&2
    exit 1
  fi
  tmp=$(mktemp downloads/.download.XXXXXX)
  curl --fail --location --retry 2 --silent --show-error --user-agent "$user_agent" \
    "https://fill-data.papermc.io/v1/objects/$hash/$filename" -o "$tmp"
  printf '%s  %s\n' "$hash" "$tmp" | sha256sum --check --status
  mv -- "$tmp" "$target"
  tmp=
}

get_server downloads/paper.jar paper-1.21.11-132.jar \
  5ffef465eeeb5f2a3c23a24419d97c51afd7dbb4923ff42df9a3f58bba1ccfba
get_server downloads/velocity.jar velocity-3.5.1-615.jar \
  b4e3164df5377346854dc6cb9e6a78022b1946ff69e89676313f5f6f1c6f0fb3

copy_default() {
  if [[ ! -e $2 ]]; then
    cp -- "$1" "$2"
  fi
}

secret_file=network/proxy/forwarding.secret
if [[ ! -e $secret_file ]]; then
  tmp=$(mktemp network/proxy/.secret.XXXXXX)
  openssl rand -hex 32 > "$tmp"
  mv -- "$tmp" "$secret_file"
  tmp=
fi
secret=$(<"$secret_file")
if [[ ! $secret =~ ^[a-f0-9]{64}$ ]]; then
  echo "Nieprawidłowy format sekretu w $secret_file (oczekiwane 64 znaki hex)." >&2
  exit 1
fi

copy_default templates/velocity.toml network/proxy/velocity.toml
cp -- "$plugin" network/proxy/plugins/soplay-lobby.jar
copy_default templates/queue.properties network/proxy/plugins/soplay-lobby/queue.properties

make_lobby() {
  local dir=network/$1
  mkdir -p "$dir/config" "$dir/plugins"
  cp -- "$plugin" "$dir/plugins/soplay-lobby.jar"
  if [[ $1 == queue ]]; then
    mkdir -p "$dir/plugins/SoPlayLobby"
    copy_default templates/queue.yml "$dir/plugins/SoPlayLobby/config.yml"
  fi
  copy_default templates/bukkit.yml "$dir/bukkit.yml"
  copy_default templates/eula.txt "$dir/eula.txt"
  if [[ ! -e $dir/server.properties ]]; then
    local pack=$dir/lobby/datapacks/soplay-lobby
    mkdir -p "$pack"
    cp -R -- templates/datapack/. "$pack/"
    local max_players=100
    if [[ $1 == queue ]]; then
      max_players=500
    fi
    sed -e "s/@PORT@/$2/" -e "s/@MAX_PLAYERS@/$max_players/" templates/server.properties > "$dir/server.properties"
  fi
  if [[ ! -e $dir/config/paper-global.yml ]]; then
    sed "s/@SECRET@/$secret/" templates/paper-global.yml > "$dir/config/paper-global.yml"
  fi
}

make_lobby queue 25569
if [[ -z $name ]]; then
  make_lobby lobby-1 25566
  make_lobby lobby-2 25567
else
  make_lobby "$name" "$port"
  echo "Dodaj $name z adresem 127.0.0.1:$port do [servers] i listy try w network/proxy/velocity.toml."
fi

echo "Pliki serwerów są w deploy/network/."
