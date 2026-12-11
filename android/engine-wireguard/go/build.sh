#!/bin/sh
# Builds libwg-go.so for the requested Android ABIs.
# usage: build.sh <ndk dir> <output jniLibs dir> <work dir> <cache dir> <abi>...
#
# Go is downloaded (checksum verified) because the runtime is patched to use the boot time
# clock, so that WireGuard timers keep counting while the device sleeps.
set -eu
src=$(cd "$(dirname "$0")" && pwd)
ndk=$1 out=$2 work=$3 cache=$4
shift 4

go_version=1.24.3
os=$(uname -s | tr '[:upper:]' '[:lower:]')
case $(uname -m) in
    arm64 | aarch64) arch=arm64 ;;
    *) arch=amd64 ;;
esac
platform=$os-$arch
case $platform in
    darwin-amd64) hash=13e6fe3fcf65689d77d40e633de1e31c6febbdbcb846eb05fc2434ed2213e92b ;;
    darwin-arm64) hash=64a3fa22142f627e78fac3018ce3d4aeace68b743eff0afda8aae0411df5e4fb ;;
    linux-amd64) hash=3333f6ea53afa971e9078895eaa4ac7204a8c6b5c68c10e6bc9a33e8e391bdd8 ;;
    *) echo "unsupported build host: $platform" >&2; exit 1 ;;
esac

goroot=$work/go-$go_version
if [ ! -f "$goroot/.prepared" ]; then
    tarball=$cache/go$go_version.$platform.tar.gz
    mkdir -p "$cache" "$goroot"
    if [ ! -f "$tarball" ]; then
        curl -fsSL -o "$tarball.tmp" "https://dl.google.com/go/go$go_version.$platform.tar.gz"
        mv "$tarball.tmp" "$tarball"
    fi
    echo "$hash  $tarball" | shasum -a 256 -c - >/dev/null
    tar -C "$goroot" --strip-components=1 -xzf "$tarball"
    patch -p1 -f -N -r- -d "$goroot" < "$src/goruntime-boottime-over-monotonic.diff"
    touch "$goroot/.prepared"
fi

toolchain=$(echo "$ndk"/toolchains/llvm/prebuilt/*/bin)
for abi in "$@"; do
    case $abi in
        arm64-v8a) goarch=arm64 target=aarch64-linux-android24 ;;
        armeabi-v7a) goarch=arm target=armv7a-linux-androideabi24 ;;
        x86_64) goarch=amd64 target=x86_64-linux-android24 ;;
        x86) goarch=386 target=i686-linux-android24 ;;
        *) echo "unknown ABI: $abi" >&2; exit 1 ;;
    esac
    mkdir -p "$out/$abi"
    (
        cd "$src"
        env PATH="$goroot/bin:$PATH" GOROOT="$goroot" GOTOOLCHAIN=local \
            GOPATH="$work/gopath" GOCACHE="$work/gocache" GOFLAGS=-modcacherw \
            GOOS=android GOARCH=$goarch CGO_ENABLED=1 CC="$toolchain/clang --target=$target" \
            CGO_LDFLAGS="-Wl,-soname=libwg-go.so -Wl,-z,max-page-size=16384" \
            go build -tags linux -ldflags=-buildid= -trimpath -buildvcs=false \
            -buildmode c-shared -o "$out/$abi/libwg-go.so"
    )
    rm -f "$out/$abi/libwg-go.h"
done
