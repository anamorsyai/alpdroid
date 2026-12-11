cmake_minimum_required(VERSION 3.22.1)
project(alpineterm_native C)

# A real executable, not a shared library — packaged into jniLibs under a lib*.so name purely
# to ride Android's install-time extraction/exec-permission mechanism for that directory (see
# app/build.gradle.kts). CMake still needs an add_executable target for AGP's external native
# build to produce it; the rename to lib*.so happens as a Gradle copy step afterward.
add_executable(pty_bridge pty_bridge.c)
target_compile_options(pty_bridge PRIVATE -O2 -Wall)

# 16 KB page alignment (Android 15+ devices, and required by Play for targetSdk 35+ updates from
# Feb 2027): NDK r28+ links this way by default, but this project stays on NDK 26.3, so ask the
# linker for it explicitly. The proot/lib* binaries fetched from Termux are prebuilt elsewhere and
# are not affected by this flag (see scripts/fetch_proot.py).
target_link_options(pty_bridge PRIVATE "-Wl,-z,max-page-size=16384")

# Name the build output libpty_bridge.so (still a plain ELF executable, not a shared object) so
# AGP's external-native-build step — which only recognizes "lib*.so" outputs, not raw
# executables — picks it up and merges it into jniLibs on its own, same as any real .so target.
set_target_properties(pty_bridge PROPERTIES
    PREFIX "lib"
    SUFFIX ".so"
    OUTPUT_NAME "pty_bridge"
)
