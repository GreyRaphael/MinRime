# Minimal FindBoost module for header-only Boost added via add_subdirectory().
set(Boost_FOUND TRUE)
set(Boost_VERSION "1.89.0")
if(NOT Boost_INCLUDE_DIRS)
    file(GLOB Boost_INCLUDE_DIRS LIST_DIRECTORIES true "${CMAKE_SOURCE_DIR}/deps/boost/libs/*/include")
endif()
