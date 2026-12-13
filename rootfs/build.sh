#!/bin/bash
# Tạo rootfs.tar.xz (chạy trên máy/runner arm64 có Docker).
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
out=${1:-"$here/../work"}
mkdir -p "$out"

docker rm -f droidplasma-rootfs >/dev/null 2>&1 || true
docker run --name droidplasma-rootfs -v "$here/setup.sh:/setup.sh:ro" debian:trixie bash /setup.sh
docker export droidplasma-rootfs | xz -T0 -6 > "$out/rootfs.tar.xz"
docker rm droidplasma-rootfs >/dev/null
(cd "$out" && sha256sum rootfs.tar.xz > rootfs.tar.xz.sha256)
ls -lh "$out"
# GitHub giới hạn mỗi file release 2 GiB
[ "$(stat -c %s "$out/rootfs.tar.xz")" -lt 2147483648 ] || { echo "rootfs vượt 2 GiB, hãy bớt gói trong setup.sh" >&2; exit 1; }
