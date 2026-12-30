cmake_minimum_required(VERSION 3.25)
project(minrime_native LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

option(BUILD_SHARED_LIBS "" OFF)
option(BUILD_TESTING "" OFF)
option(BUILD_TEST "" OFF)
option(BUILD_TOOLS "" OFF)
option(BUILD_STATIC "" ON)
option(BUILD_MERGED_PLUGINS "" ON)
option(BUILD_SEPARATE_LIBS "" OFF)
option(ENABLE_LOGGING "" OFF)
option(WITH_GFLAGS "" OFF)
option(WITH_GTEST "" OFF)

set(DEPS_DIR "${CMAKE_CURRENT_SOURCE_DIR}/deps")
list(PREPEND CMAKE_MODULE_PATH "${CMAKE_CURRENT_SOURCE_DIR}/cmake")

if(ANDROID)
    set(CMAKE_THREAD_LIBS_INIT "" CACHE STRING "" FORCE)
endif()

# 1. Header-only Boost
set(BOOST_ROOT_DIR "${DEPS_DIR}/boost")
if(NOT EXISTS "${BOOST_ROOT_DIR}/CMakeLists.txt")
    message(FATAL_ERROR "Missing Boost CMake source at ${BOOST_ROOT_DIR}. Run build_android.sh first.")
endif()

set(BOOST_INCLUDE_LIBRARIES
    algorithm crc dll interprocess range regex scope_exit signals2 utility uuid
    CACHE STRING "" FORCE)
add_subdirectory("${BOOST_ROOT_DIR}" "${CMAKE_BINARY_DIR}/boost" EXCLUDE_FROM_ALL)

foreach(_blib
    algorithm any array assert bind concept_check config container_hash
    conversion core crc detail foreach function integer io iterator
    lexical_cast move mp11 mpl multi_index numeric_conversion optional
    predef preprocessor range rational scope_exit signals2 smart_ptr
    static_assert system throw_exception tti tuple type_index type_traits
    typeof utility variant variant2)
    if(NOT TARGET "Boost::${_blib}")
        add_library("Boost::${_blib}" INTERFACE IMPORTED GLOBAL)
    endif()
endforeach()

# 2. yaml-cpp
option(YAML_CPP_BUILD_TOOLS "" OFF)
option(YAML_CPP_BUILD_TESTS "" OFF)
option(YAML_CPP_INSTALL "" OFF)
add_subdirectory("${DEPS_DIR}/librime/deps/yaml-cpp" "${CMAKE_BINARY_DIR}/yaml-cpp")
add_library(YamlCpp::YamlCpp ALIAS yaml-cpp)
set(YamlCpp_FOUND TRUE CACHE BOOL "" FORCE)
set(YamlCpp_INCLUDE_PATH "${DEPS_DIR}/librime/deps/yaml-cpp/include" CACHE PATH "" FORCE)
set(YamlCpp_LIBRARY YamlCpp::YamlCpp CACHE STRING "" FORCE)
set(YamlCpp_STATIC TRUE CACHE BOOL "" FORCE)
set(YamlCpp_NEW_API TRUE CACHE BOOL "" FORCE)

# 3. snappy + leveldb
option(SNAPPY_BUILD_TESTS "" OFF)
option(SNAPPY_BUILD_BENCHMARKS "" OFF)
option(SNAPPY_INSTALL "" OFF)
add_subdirectory("${DEPS_DIR}/snappy" "${CMAKE_BINARY_DIR}/snappy")

set(HAVE_SNAPPY TRUE CACHE BOOL "" FORCE)
option(LEVELDB_BUILD_TESTS "" OFF)
option(LEVELDB_BUILD_BENCHMARKS "" OFF)
option(LEVELDB_INSTALL "" OFF)
add_subdirectory("${DEPS_DIR}/librime/deps/leveldb" "${CMAKE_BINARY_DIR}/leveldb")
add_library(LevelDb::LevelDb ALIAS leveldb)
set(LevelDb_FOUND TRUE CACHE BOOL "" FORCE)
set(LevelDb_INCLUDE_PATH "${DEPS_DIR}/librime/deps/leveldb/include" CACHE PATH "" FORCE)
set(LevelDb_LIBRARY LevelDb::LevelDb CACHE STRING "" FORCE)
set(LevelDb_STATIC TRUE CACHE BOOL "" FORCE)

# 4. marisa-trie
set(ENABLE_TOOLS OFF CACHE BOOL "" FORCE)
add_subdirectory("${DEPS_DIR}/librime/deps/marisa-trie" "${CMAKE_BINARY_DIR}/marisa-trie")
add_library(Marisa::Marisa ALIAS marisa)
set(Marisa_FOUND TRUE CACHE BOOL "" FORCE)
set(Marisa_INCLUDE_PATH "${DEPS_DIR}/librime/deps/marisa-trie/include" CACHE PATH "" FORCE)
set(Marisa_LIBRARY Marisa::Marisa CACHE STRING "" FORCE)
set(Marisa_STATIC TRUE CACHE BOOL "" FORCE)
set(LIBMARISA marisa CACHE STRING "" FORCE)
option(USE_SYSTEM_MARISA "" ON)

# 5. opencc
add_subdirectory("${DEPS_DIR}/librime/deps/opencc" "${CMAKE_BINARY_DIR}/opencc")
add_library(Opencc::Opencc ALIAS libopencc)
file(GLOB _opencc_headers
    "${DEPS_DIR}/librime/deps/opencc/src/*.hpp"
    "${CMAKE_BINARY_DIR}/opencc/src/opencc_config.h")
file(COPY ${_opencc_headers} DESTINATION "${CMAKE_BINARY_DIR}/include/opencc")
set(Opencc_FOUND TRUE CACHE BOOL "" FORCE)
set(Opencc_INCLUDE_PATH "${DEPS_DIR}/librime/deps/opencc/src" CACHE PATH "" FORCE)
set(Opencc_LIBRARY Opencc::Opencc CACHE STRING "" FORCE)
set(Opencc_STATIC TRUE CACHE BOOL "" FORCE)

# 6. Merge BSD plugins (librime-lua + librime-octagram) into librime/plugins
file(COPY "${DEPS_DIR}/librime-lua/" DESTINATION "${DEPS_DIR}/librime/plugins/lua")
file(COPY "${DEPS_DIR}/librime-lua-deps/" DESTINATION "${DEPS_DIR}/librime/plugins/lua/thirdparty")
file(COPY "${DEPS_DIR}/librime-octagram/" DESTINATION "${DEPS_DIR}/librime/plugins/octagram")

set(X11Keysym "${DEPS_DIR}/librime/include")
include_directories(
    "${CMAKE_BINARY_DIR}/include"
    "${X11Keysym}"
)

# Expose header-only boost include dirs
file(GLOB _boost_inc_dirs LIST_DIRECTORIES true "${BOOST_ROOT_DIR}/libs/*/include")
include_directories(${_boost_inc_dirs})

# 7. librime static library (with merged lua + octagram)
add_subdirectory("${DEPS_DIR}/librime" "${CMAKE_BINARY_DIR}/librime")
target_compile_options(rime-static PRIVATE -Wno-error=deprecated-declarations)

# 8. Minimal JNI shared library (16 KB aligned for Android 16+ arm64-v8a)
add_library(rime_jni SHARED
    jni/rime_jni.cc
)
target_include_directories(rime_jni PRIVATE
    "${DEPS_DIR}/librime/include"
    "${DEPS_DIR}/librime/src"
    "${CMAKE_BINARY_DIR}/librime/src"
)
target_link_libraries(rime_jni PRIVATE
    -Wl,--whole-archive
    rime-static
    -Wl,--no-whole-archive
    log
)
target_compile_options(rime_jni PRIVATE
    -O3
    -fvisibility=hidden
    -fvisibility-inlines-hidden
)
target_link_options(rime_jni PRIVATE
    "-Wl,-z,max-page-size=16384"
    "-Wl,--gc-sections"
    "-Wl,--icf=safe"
)
