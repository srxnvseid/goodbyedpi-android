cmake_minimum_required(VERSION 3.16)
project(goodbyedpi_engine_tests C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

enable_testing()

set(ENGINE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/..")

add_executable(test_socks5
    test_socks5.c
    ${ENGINE_DIR}/socks5.c
)
target_include_directories(test_socks5 PRIVATE ${ENGINE_DIR})
if(WIN32)
    target_link_libraries(test_socks5 PRIVATE ws2_32)
endif()
add_test(NAME test_socks5 COMMAND test_socks5)

add_executable(test_redirect
    test_redirect.c
    ${ENGINE_DIR}/redirect.c
    ${ENGINE_DIR}/socks5.c
)
target_include_directories(test_redirect PRIVATE ${ENGINE_DIR})
if(WIN32)
    target_link_libraries(test_redirect PRIVATE ws2_32)
endif()
add_test(NAME test_redirect COMMAND test_redirect)

add_executable(test_desync
    test_desync.c
    ${ENGINE_DIR}/desync.c
    ${ENGINE_DIR}/fake.c
)
target_include_directories(test_desync PRIVATE ${ENGINE_DIR})
add_test(NAME test_desync COMMAND test_desync)

add_executable(test_fake
    test_fake.c
    ${ENGINE_DIR}/fake.c
    ${ENGINE_DIR}/tls.c
    ${ENGINE_DIR}/desync.c
)
target_include_directories(test_fake PRIVATE ${ENGINE_DIR})
add_test(NAME test_fake COMMAND test_fake)

add_executable(test_tls
    test_tls.c
    ${ENGINE_DIR}/tls.c
)
target_include_directories(test_tls PRIVATE ${ENGINE_DIR})
add_test(NAME test_tls COMMAND test_tls)

add_executable(test_quic
    test_quic.c
    ${ENGINE_DIR}/quic.c
)
target_include_directories(test_quic PRIVATE ${ENGINE_DIR})
add_test(NAME test_quic COMMAND test_quic)

add_executable(test_guard
    test_guard.c
    ${ENGINE_DIR}/guard.c
)
target_include_directories(test_guard PRIVATE ${ENGINE_DIR})
add_test(NAME test_guard COMMAND test_guard)

add_executable(test_shape
    test_shape.c
    ${ENGINE_DIR}/shape.c
)
target_include_directories(test_shape PRIVATE ${ENGINE_DIR})
if(WIN32)
    target_link_libraries(test_shape PRIVATE ws2_32)
endif()
add_test(NAME test_shape COMMAND test_shape)

add_executable(test_dnsfb
    test_dnsfb.c
    ${ENGINE_DIR}/dnsfb.c
)
target_include_directories(test_dnsfb PRIVATE ${ENGINE_DIR})
find_package(Threads REQUIRED)
target_link_libraries(test_dnsfb PRIVATE Threads::Threads)
add_test(NAME test_dnsfb COMMAND test_dnsfb)
