#!/bin/bash
# Lấy proot (bản cho Android) và thư viện đi kèm từ kho gói Termux.
set -euo pipefail
dest=$(mkdir -p "$1" && cd "$1" && pwd)
base=https://packages.termux.dev/apt/termux-main
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

curl -fsSL "$base/dists/stable/main/binary-aarch64/Packages" -o "$work/Packages"
for pkg in proot libtalloc libandroid-shmem; do
    path=$(awk -v p="$pkg" '$1=="Package:"{name=$2} $1=="Filename:" && name==p {print $2; exit}' "$work/Packages")
    sum=$(awk -v p="$pkg" '$1=="Package:"{name=$2} $1=="SHA256:" && name==p {print $2; exit}' "$work/Packages")
    [ -n "$path" ] && [ -n "$sum" ] || { echo "Không thấy gói $pkg" >&2; exit 1; }
    curl -fsSL "$base/$path" -o "$work/$pkg.deb"
    echo "$sum  $work/$pkg.deb" | sha256sum -c -
    dpkg-deb -x "$work/$pkg.deb" "$work/root"
done

prefix="$work/root/data/data/com.termux/files/usr"
cp -L "$prefix/bin/proot" "$dest/proot"
cp -L "$prefix/libexec/proot/loader" "$dest/loader"
cp -L "$prefix/lib/libtalloc.so.2" "$dest/libtalloc.so.2"
cp -L "$prefix/lib/libandroid-shmem.so" "$dest/libandroid-shmem.so"
ls -l "$dest"
