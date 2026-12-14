#!/usr/bin/env bash
# 一键构建麒麟 Linux x86_64 安装包：deb / rpm / AppImage（需 dpkg-deb、fakeroot、rpmbuild）
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../desktop"
export JAVA_HOME="${JAVA_HOME:-/opt/tools/amazon-corretto-21.0.13.1.2-linux-x64}"
./gradlew :composeApp:createDistributable :composeApp:packageDeb :composeApp:packageRpm
bash packaging/linux/build-appimage.sh
ls -lh composeApp/build/compose/binaries/main/deb/*.deb \
       composeApp/build/compose/binaries/main/rpm/*.rpm \
       composeApp/build/compose/binaries/main/appimage/*.AppImage
