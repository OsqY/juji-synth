cmake_minimum_required(VERSION 3.16)
project(felucca_host_test LANGUAGES C CXX)

# Linux host tests for the Felucca bank. Run through the Gradle task `feluccaHostTest`
# (or: cmake -S app/src/test/cpp -B build/felucca-host-test && cmake --build ... && ctest).
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/felucca/felucca.cmake)

option(FELUCCA_SANITIZE "Build the bank and tests with ASan + UBSan" OFF)

foreach(RATE 44100 48000 96000)
    felucca_add_variant(${RATE})
    if(FELUCCA_SANITIZE)
        target_compile_options(felucca_${RATE} PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    endif()
endforeach()

add_executable(felucca_bank_test felucca_bank_test.c)
target_link_libraries(felucca_bank_test PRIVATE felucca_44100 felucca_48000 felucca_96000)
target_compile_options(felucca_bank_test PRIVATE -Wall -Wextra -Werror)
if(FELUCCA_SANITIZE)
    target_compile_options(felucca_bank_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(felucca_bank_test PRIVATE -fsanitize=address,undefined)
endif()

enable_testing()
add_test(NAME felucca_bank COMMAND felucca_bank_test)

find_package(Threads REQUIRED)
add_executable(felucca_host_test
    felucca_host_test.cpp
    ../../main/cpp/felucca/FeluccaSynthHost.cpp
)
target_include_directories(felucca_host_test PRIVATE ../../main/cpp ../../main/cpp/felucca)
target_link_libraries(felucca_host_test PRIVATE felucca_44100 felucca_48000 felucca_96000 Threads::Threads)
set_target_properties(felucca_host_test PROPERTIES
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(felucca_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(felucca_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(felucca_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME felucca_host COMMAND felucca_host_test)

foreach(RATE 44100 48000 96000)
    add_test(NAME no_heap_or_io_symbols_${RATE}
        COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_no_heap_symbols.sh $<TARGET_FILE:felucca_${RATE}>)
endforeach()
