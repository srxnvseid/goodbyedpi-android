cmake_minimum_required(VERSION 3.22.1)
project(goodbyedpi LANGUAGES C ASM)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

set(HEV_DIR "${CMAKE_CURRENT_SOURCE_DIR}/hev-socks5-tunnel")

set(HEV_COMMON_FLAGS -fno-stack-clash-protection)
if(ANDROID_ABI STREQUAL "armeabi-v7a")
    list(APPEND HEV_COMMON_FLAGS -mfpu=neon)
endif()

# 1. libyaml
file(GLOB_RECURSE YAML_SRCS "${HEV_DIR}/third-part/yaml/src/*.c")
add_library(yaml STATIC ${YAML_SRCS})
target_include_directories(yaml PUBLIC
    "${HEV_DIR}/third-part/yaml/include"
    "${HEV_DIR}/third-part/yaml/src"
)
target_compile_definitions(yaml PRIVATE
    YAML_VERSION_MAJOR=0
    YAML_VERSION_MINOR=2
    YAML_VERSION_PATCH=5
    YAML_VERSION_STRING="0.2.5"
)
target_compile_options(yaml PRIVATE ${HEV_COMMON_FLAGS})

# 2. liblwip
file(GLOB_RECURSE LWIP_SRCS "${HEV_DIR}/third-part/lwip/src/*.c")
add_library(lwip STATIC ${LWIP_SRCS})
target_include_directories(lwip PUBLIC
    "${HEV_DIR}/third-part/lwip/src/include"
    "${HEV_DIR}/third-part/lwip/src/ports/include"
)
target_compile_definitions(lwip PRIVATE
    FD_SET_DEFINED
    SOCKLEN_T_DEFINED
)
target_compile_options(lwip PRIVATE ${HEV_COMMON_FLAGS})

# 3. libhev-task-system (ENABLE_MEMALLOC_SLICE=0 matches hev-socks5-tunnel/Android.mk)
file(GLOB_RECURSE HEV_TASK_SRCS
    "${HEV_DIR}/third-part/hev-task-system/src/*.c"
)
list(APPEND HEV_TASK_SRCS
    "${HEV_DIR}/third-part/hev-task-system/src/kern/task/hev-task-execute.S"
)
add_library(hev-task-system STATIC ${HEV_TASK_SRCS})
target_include_directories(hev-task-system PUBLIC
    "${HEV_DIR}/third-part/hev-task-system/include"
    "${HEV_DIR}/third-part/hev-task-system/src"
)
target_compile_definitions(hev-task-system PRIVATE
    ENABLE_STACK_OVERFLOW_DETECTION
    ENABLE_IO_SPLICE_SYSCALL
    CONFIG_STACK_BACKEND=STACK_MMAP
    CONFIG_STACK_OVERFLOW_DETECTION=1
    CONFIG_MEMALLOC_SLICE_ALIGN=16
    CONFIG_MEMALLOC_SLICE_MAX_SIZE=4096
    CONFIG_MEMALLOC_SLICE_MAX_COUNT=1000
    CONFIG_SCHED_CLOCK=CLOCK_NONE
    CONFIG_SCHED_IO_POLL_INTERVAL=50000
)
target_compile_options(hev-task-system PRIVATE ${HEV_COMMON_FLAGS} -fvisibility=hidden)

# 4. libhev-socks5-tunnel (exclude hev-jni.c so our own JNI entrypoint owns JNI_OnLoad)
file(GLOB_RECURSE HEV_TUN_SRCS
    "${HEV_DIR}/src/*.c"
)
list(FILTER HEV_TUN_SRCS EXCLUDE REGEX "hev-jni\\.c$")
add_library(hev-socks5-tunnel STATIC ${HEV_TUN_SRCS})
target_include_directories(hev-socks5-tunnel PUBLIC
    "${HEV_DIR}/src"
    "${HEV_DIR}/src/misc"
    "${HEV_DIR}/src/core/include"
)
target_compile_definitions(hev-socks5-tunnel PRIVATE
    FD_SET_DEFINED
    SOCKLEN_T_DEFINED
    ENABLE_LIBRARY
    COMMIT_ID="2.21.0"
)
target_compile_options(hev-socks5-tunnel PRIVATE ${HEV_COMMON_FLAGS})
target_link_libraries(hev-socks5-tunnel PUBLIC yaml lwip hev-task-system)

# 5. Our GoodbyeDPI engine + JNI bridge
add_library(goodbyedpi SHARED
    engine/jni.c
    engine/loop.c
    engine/socks5.c
    engine/redirect.c
    engine/tls.c
    engine/quic.c
    engine/fake.c
    engine/desync.c
    engine/guard.c
    engine/shape.c
    engine/dnsfb.c
    engine/relay.c
)
target_include_directories(goodbyedpi PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/engine"
    "${HEV_DIR}/src"
)
target_compile_options(goodbyedpi PRIVATE -Wall -Wextra)
target_link_libraries(goodbyedpi PRIVATE hev-socks5-tunnel log)
target_link_options(goodbyedpi PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,-z,common-page-size=16384
)
