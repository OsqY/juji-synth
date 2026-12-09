# Shared by Android (app/src/main/cpp/CMakeLists.txt) and Linux host tests
# (app/src/test/cpp/CMakeLists.txt) so fmini_core compiles identically everywhere.
get_filename_component(FMINI_DIR "${CMAKE_CURRENT_LIST_DIR}" ABSOLUTE)
set(FMINI_VENDOR_DIR "${FMINI_DIR}/../third_party/fmini")

add_library(fmini_core STATIC ${FMINI_DIR}/fmini_bridge.c)

target_include_directories(fmini_core
    PUBLIC
        ${FMINI_DIR}
    PRIVATE
        ${FMINI_VENDOR_DIR}/gen
        ${FMINI_DIR}/../third_party/dxsloop/gen
        ${FMINI_VENDOR_DIR}/firmware/src
        ${FMINI_VENDOR_DIR}/firmware/hal
        ${FMINI_VENDOR_DIR}/tests
)

target_compile_definitions(fmini_core PRIVATE
    FELUCCA_WEB=1
    FELUCCA_FMINI_ONLY=1
    FELUCCA_FLASH=1
    FELUCCA_OTA=0
    FELUCCA_CDC=0
    FELUCCA_UAC=0
    FELUCCA_UART=0
    BOARD_SMK37=0
    FELUCCA_VERSION="FMini-1"
)

set_target_properties(fmini_core PROPERTIES
    C_STANDARD 99
    C_STANDARD_REQUIRED ON
    C_EXTENSIONS ON
    POSITION_INDEPENDENT_CODE ON
)

target_compile_options(fmini_core PRIVATE
    -O2
    -ffp-contract=off
    -fvisibility=hidden
    -w
)

target_link_libraries(fmini_core PRIVATE m)
