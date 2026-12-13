#!/bin/bash
# Chạy BÊN TRONG container Debian arm64 (GitHub Actions) để tạo rootfs đã cài sẵn KDE Plasma.
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive LC_ALL=C.UTF-8

: "${MESA_VERSION:=27.0.0-devel-20261025-r2}"
: "${MESA_SHA256:=79e1aaf5a49e204fae68a5c87c76248701ba723f4349bda87d310f456c5705cf}"

apt-get update
apt-get -y dist-upgrade

# Bắt buộc: thiếu gói nào thì build phải fail.
apt-get install -y \
    kde-plasma-desktop plasma-workspace kwin-x11 systemsettings plasma-pa plasma-systemmonitor \
    konsole dolphin kate ark gwenview okular kde-spectacle kcalc \
    dbus dbus-x11 x11-utils x11-xserver-utils xkb-data \
    pulseaudio pulseaudio-utils pavucontrol-qt socat \
    locales tzdata sudo curl wget git nano unzip xz-utils ca-certificates openssh-client \
    firefox-esr firefox-esr-l10n-vi \
    mesa-vulkan-drivers libgl1-mesa-dri libglx-mesa0 libegl-mesa0 mesa-utils vulkan-tools \
    fonts-noto-core fonts-noto-cjk fonts-noto-color-emoji \
    synaptic vlc

# Không bắt buộc: gói nào kho không có thì bỏ qua.
for pkg in plasma-session-x11 \
    fcitx5 fcitx5-unikey kde-config-fcitx5 fcitx5-frontend-qt6 fcitx5-frontend-gtk3 \
    libreoffice-writer libreoffice-calc libreoffice-impress libreoffice-plasma libreoffice-l10n-vi \
    supertuxkart supertux luanti retroarch joystick box64; do
    apt-get install -y "$pkg" || echo "BỎ QUA: $pkg"
done

sed -i 's/^# *\(vi_VN.UTF-8 UTF-8\)/\1/; s/^# *\(en_US.UTF-8 UTF-8\)/\1/' /etc/locale.gen
# Debian image có thể không khai báo sẵn vi_VN; thêm rõ ràng trước khi locale-gen.
grep -qxF 'vi_VN.UTF-8 UTF-8' /etc/locale.gen || echo 'vi_VN.UTF-8 UTF-8' >> /etc/locale.gen
grep -qxF 'en_US.UTF-8 UTF-8' /etc/locale.gen || echo 'en_US.UTF-8 UTF-8' >> /etc/locale.gen
locale-gen vi_VN.UTF-8 en_US.UTF-8
update-locale LANG=vi_VN.UTF-8

# Driver Adreno (OpenGL KGSL + Turnip Vulkan) bản dựng cho container trên Android
file="mesa-for-android-container_${MESA_VERSION}_debian_trixie_arm64.tar.gz"
curl -fL -o "/tmp/$file" \
    "https://github.com/lfdevs/mesa-for-android-container/releases/download/mesa-${MESA_VERSION}/$file"
echo "${MESA_SHA256}  /tmp/$file" | sha256sum -c -
tar -xzf "/tmp/$file" -C /
rm "/tmp/$file"
ldconfig
# Không để apt upgrade ghi đè driver
apt-mark hold mesa-vulkan-drivers libgl1-mesa-dri libglx-mesa0 libegl-mesa0 libgbm1 mesa-libgallium

# Cấu hình KDE phù hợp với proot: không systemd, không khóa màn hình, không index file,
# tắt compositor để game nhanh và đỡ lỗi hình.
mkdir -p /root/.config /etc/xdg
cat > /etc/xdg/startkderc <<'CFG'
[General]
systemdBoot=false
CFG
cat > /etc/xdg/kscreenlockerrc <<'CFG'
[Daemon]
Autolock=false
LockOnResume=false
CFG
cat > /etc/xdg/baloofilerc <<'CFG'
[Basic Settings]
Indexing-Enabled=false
CFG
cat > /etc/xdg/kwinrc <<'CFG'
[Compositing]
Enabled=false
CFG
cat > /etc/xdg/plasma-localerc <<'CFG'
[Formats]
LANG=vi_VN.UTF-8

[Translations]
LANGUAGE=vi:en_US
CFG
cat > /etc/xdg/ksmserverrc <<'CFG'
[General]
loginMode=emptySession
CFG

# Gõ tiếng Việt: Ctrl+Space để đổi Anh/Việt
mkdir -p /root/.config/fcitx5
cat > /root/.config/fcitx5/profile <<'CFG'
[Groups/0]
Name=Default
Default Layout=us
DefaultIM=unikey

[Groups/0/Items/0]
Name=keyboard-us
Layout=

[Groups/0/Items/1]
Name=unikey
Layout=

[GroupOrder]
0=Default
CFG

dbus-uuidgen --ensure
ln -sf /etc/machine-id /var/lib/dbus/machine-id 2>/dev/null || true

test -x /usr/bin/startplasma-x11
test -x /usr/bin/kwin_x11

apt-get clean
rm -rf /var/lib/apt/lists/* /tmp/* /var/tmp/*
