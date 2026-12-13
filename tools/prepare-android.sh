#!/bin/bash
# Tải Termux:X11 (đúng commit đã kiểm tra), ghép app DroidPlasma vào. Kết quả: work/termux-x11
set -euo pipefail
repo=$(cd "$(dirname "$0")/.." && pwd)
X11_COMMIT=1a7f6db789323674bcc80e989601d304bb490001
dir="$repo/work/termux-x11"

rm -rf "$dir" && mkdir -p "$dir"
git -C "$dir" init -q
git -C "$dir" remote add origin https://github.com/termux/termux-x11.git
git -C "$dir" fetch -q --depth 1 origin "$X11_COMMIT"
git -C "$dir" checkout -q FETCH_HEAD
git -C "$dir" submodule update --init --recursive --depth 1 --jobs 8

app="$dir/lorie-app"
rm -rf "$app/src"
cp -r "$repo/android/src" "$app/src"
cp "$repo/android/build.gradle" "$app/build.gradle"
"$repo/tools/fetch-proot.sh" "$app/src/main/assets/proot"

# Chỉ build mã native cho arm64 (nhanh hơn 4 lần)
printf "\nandroid.defaultConfig.ndk.abiFilters.add('arm64-v8a')\n" >> "$dir/lorie/build.gradle"
