cmake_minimum_required(VERSION 3.22.1)
project("stealthroot_zygisk")

# Output name must stay "stealthroot_zygisk" -> libstealthroot_zygisk.so: both
# NativeCompanionInstaller.kt (reads it from the app's own nativeLibraryDir) and the module.prop
# it generates (which copies it to zygisk/<abi>.so) hard-code that file name.
add_library(stealthroot_zygisk SHARED
        companion.cpp)

find_library(log-lib log)

target_link_libraries(stealthroot_zygisk
        ${log-lib})

# zygisk.hpp lives alongside companion.cpp (same directory), vendored from
# github.com/topjohnwu/zygisk-module-sample - no separate include dir needed.
