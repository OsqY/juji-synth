get_filename_component(TESSERA_DIR "${CMAKE_CURRENT_LIST_DIR}" ABSOLUTE)
set(TESSERA_VENDOR_DIR "${TESSERA_DIR}/../third_party/tessera")

add_library(tessera_core STATIC ${TESSERA_DIR}/tessera_bridge.c)

target_include_directories(tessera_core
    PUBLIC
        ${TESSERA_DIR}
    PRIVATE
        ${TESSERA_VENDOR_DIR}/gen
        ${TESSERA_VENDOR_DIR}/firmware/src
        ${TESSERA_VENDOR_DIR}/platform/core
)

target_compile_definitions(tessera_core PRIVATE
    TESS_TARGET=TESS_T_SIM
    TESS_PLUGIN_IO=1
    TESS_GENERATE=1
    MELODEE_USB_AUDIO=1
    MELODEE_FM6=1
    MELODEE_PHYS=1
    MELODEE_ACCESS=0
    MELODEE_VERSION="Tessera"
)

set_target_properties(tessera_core PROPERTIES
    C_STANDARD 11
    C_STANDARD_REQUIRED ON
    C_EXTENSIONS ON
    POSITION_INDEPENDENT_CODE ON
)

target_compile_options(tessera_core PRIVATE
    -O2
    -ffp-contract=off
    -fvisibility=hidden
    -w
)

target_link_libraries(tessera_core PRIVATE m)
