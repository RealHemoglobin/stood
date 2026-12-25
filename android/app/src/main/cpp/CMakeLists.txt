cmake_minimum_required(VERSION 3.22.1)
project(stood_tts_jni LANGUAGES CXX)

find_package(neutts REQUIRED CONFIG)
find_library(LOG_LIB log REQUIRED)

add_library(stood_tts_jni SHARED
    stood_tts_jni.cpp
)

target_link_libraries(stood_tts_jni
    PRIVATE
        neutts::neutts
        ${LOG_LIB}
)

target_compile_options(stood_tts_jni
    PRIVATE
        -Wall
        -Wextra
        -O2
)

# Alineamiento de páginas de 16 KB requerido en Android 15+ / Google Play
target_link_options(stood_tts_jni
    PRIVATE
        "-Wl,-z,max-page-size=16384"
)
