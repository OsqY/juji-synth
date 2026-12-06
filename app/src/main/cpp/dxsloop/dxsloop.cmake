set(DXSLOOP_VENDOR_ROOT "${CMAKE_CURRENT_LIST_DIR}/../third_party/dxsloop")

add_library(dxsloop_core STATIC
    ${CMAKE_CURRENT_LIST_DIR}/dxsloop_bridge.c
)

set_source_files_properties(${CMAKE_CURRENT_LIST_DIR}/dxsloop_bridge.c PROPERTIES
    LANGUAGE C
)

target_include_directories(dxsloop_core PRIVATE
    ${DXSLOOP_VENDOR_ROOT}/gen
    ${DXSLOOP_VENDOR_ROOT}/firmware/src
    ${DXSLOOP_VENDOR_ROOT}/firmware/hal
    ${DXSLOOP_VENDOR_ROOT}/tests
    ${CMAKE_CURRENT_LIST_DIR}
)

target_compile_definitions(dxsloop_core PRIVATE
    FELUCCA_ARRANGER=1
    FELUCCA_FLASH=1
    FELUCCA_OTA=0
    FELUCCA_CDC=0
    FELUCCA_ICONS=1
    FELUCCA_VERSION="sloopDX 4.0.1"
)

target_compile_options(dxsloop_core PRIVATE
    -std=gnu11
    -O2
    -ffp-contract=off
    -fvisibility=hidden
    -w
)
