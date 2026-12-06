set(HORTATOR_VENDOR_ROOT "${CMAKE_CURRENT_LIST_DIR}/../third_party/hortator")

add_library(hortator_core STATIC
    ${CMAKE_CURRENT_LIST_DIR}/hortator_bridge.c
)

set_source_files_properties(${CMAKE_CURRENT_LIST_DIR}/hortator_bridge.c PROPERTIES
    LANGUAGE C
)

target_include_directories(hortator_core PRIVATE
    ${HORTATOR_VENDOR_ROOT}/gen
    ${HORTATOR_VENDOR_ROOT}/firmware/src
    ${HORTATOR_VENDOR_ROOT}/firmware/hal
    ${HORTATOR_VENDOR_ROOT}/tests
    ${CMAKE_CURRENT_LIST_DIR}
)

target_compile_definitions(hortator_core PRIVATE
    FELUCCA_VERSION="DRUM-1.0.1"
)

target_compile_options(hortator_core PRIVATE
    -std=c11
    -O2
    -ffp-contract=off
    -fvisibility=hidden
    -w
)
