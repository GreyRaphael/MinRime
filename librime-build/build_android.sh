#!/usr/bin/env bash
set -euo pipefail

# Build librime (+ librime-lua + librime-octagram) for Android 16+ arm64-v8a with 16 KB alignment.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
DEPS_DIR="${SCRIPT_DIR}/deps"
BUILD_DIR="${SCRIPT_DIR}/build/arm64-v8a"
OUT_DIR="${ROOT_DIR}/app/src/main/jniLibs/arm64-v8a"

ANDROID_NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [[ -z "${ANDROID_NDK}" ]]; then
    echo "ERROR: Set ANDROID_NDK_HOME (NDK r28+ required for 16 KB page alignment)." >&2
    exit 1
fi

LIBRIME_REF="${LIBRIME_REF:-1.19.0}"
BOOST_VERSION="${BOOST_VERSION:-1.89.0}"
BOOST_SHA256="67acec02d0d118b5de9eb441f5fb707b3a1cdd884be00ca24b9a73c995511f74"

mkdir -p "${DEPS_DIR}"

clone_if_missing() {
    local url="$1"
    local dir="$2"
    local branch="${3:-}"
    if [[ ! -d "${dir}" ]]; then
        if [[ -n "${branch}" ]]; then
            git clone --depth 1 --branch "${branch}" --recurse-submodules --shallow-submodules "${url}" "${dir}"
        else
            git clone --depth 1 --recurse-submodules --shallow-submodules "${url}" "${dir}"
        fi
    fi
}

clone_if_missing "https://github.com/rime/librime.git" "${DEPS_DIR}/librime" "${LIBRIME_REF}"
clone_if_missing "https://github.com/hchunhui/librime-lua.git" "${DEPS_DIR}/librime-lua"
clone_if_missing "https://github.com/hchunhui/librime-lua.git" "${DEPS_DIR}/librime-lua-deps" "thirdparty"
clone_if_missing "https://github.com/lotem/librime-octagram.git" "${DEPS_DIR}/librime-octagram"
clone_if_missing "https://github.com/google/snappy.git" "${DEPS_DIR}/snappy"

if [[ ! -d "${DEPS_DIR}/boost" ]]; then
    ARCHIVE="${DEPS_DIR}/boost-${BOOST_VERSION}-cmake.tar.xz"
    if [[ ! -f "${ARCHIVE}" ]]; then
        curl -fL "https://github.com/boostorg/boost/releases/download/boost-${BOOST_VERSION}/boost-${BOOST_VERSION}-cmake.tar.xz" -o "${ARCHIVE}"
    fi
    echo "${BOOST_SHA256}  ${ARCHIVE}" | sha256sum -c -
    tar -xJf "${ARCHIVE}" -C "${DEPS_DIR}"
    mv "${DEPS_DIR}/boost-${BOOST_VERSION}" "${DEPS_DIR}/boost"
fi

cmake -S "${SCRIPT_DIR}" -B "${BUILD_DIR}" -G Ninja \
    -DCMAKE_MAKE_PROGRAM="$(command -v ninja)" \
    -DCMAKE_TOOLCHAIN_FILE="${ANDROID_NDK}/build/cmake/android.toolchain.cmake" \
    -DCMAKE_POLICY_VERSION_MINIMUM=3.5 \
    -DANDROID_ABI=arm64-v8a \
    -DANDROID_PLATFORM=latest \
    -DANDROID_STL=c++_shared \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_C_FLAGS_RELEASE="-O3 -DNDEBUG" \
    -DCMAKE_CXX_FLAGS_RELEASE="-O3 -DNDEBUG"

cmake --build "${BUILD_DIR}" --target rime_jni -j"$(nproc)"

mkdir -p "${OUT_DIR}"
cp -f "${BUILD_DIR}/librime_jni.so" "${OUT_DIR}/librime_jni.so"

HOST_TAG="$(uname -s | tr '[:upper:]' '[:lower:]')-$(uname -m)"
LIBCXX="${ANDROID_NDK}/toolchains/llvm/prebuilt/${HOST_TAG}/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so"
cp -f "${LIBCXX}" "${OUT_DIR}/libc++_shared.so"

STRIP="${ANDROID_NDK}/toolchains/llvm/prebuilt/${HOST_TAG}/bin/llvm-strip"
OBJDUMP="${ANDROID_NDK}/toolchains/llvm/prebuilt/${HOST_TAG}/bin/llvm-objdump"

echo "=== Stripping native libraries ==="
for so in "${OUT_DIR}/librime_jni.so" "${OUT_DIR}/libc++_shared.so"; do
    "${STRIP}" --strip-unneeded "${so}"
done
ls -lh "${OUT_DIR}"/*.so

echo "=== Verifying 16 KB (2**14) ELF LOAD alignment ==="
for so in "${OUT_DIR}/librime_jni.so" "${OUT_DIR}/libc++_shared.so"; do
    echo "Checking ${so}:"
    "${OBJDUMP}" -p "${so}" | grep -E "LOAD"
    if ! "${OBJDUMP}" -p "${so}" | grep -q "2\*\*14"; then
        echo "ERROR: ${so} is NOT 16 KB aligned!" >&2
        exit 1
    fi
done

echo "Done. Prebuilt arm64-v8a native libs copied to ${OUT_DIR}"
