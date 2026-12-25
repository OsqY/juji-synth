get_filename_component(LOOM_DIR "${CMAKE_CURRENT_LIST_DIR}" ABSOLUTE)
set(LOOM_VENDOR_DIR "${LOOM_DIR}/../third_party/fm1_loom")

add_library(loom_core STATIC
    ${LOOM_DIR}/loom_bridge.c
    ${LOOM_VENDOR_DIR}/app/dsp/synth.c
    ${LOOM_VENDOR_DIR}/app/dsp/drumline.c
    ${LOOM_VENDOR_DIR}/app/dsp/digisophie.c
    ${LOOM_VENDOR_DIR}/app/dsp/sample.c
    ${LOOM_VENDOR_DIR}/app/dsp/fx.c
    ${LOOM_VENDOR_DIR}/app/dsp/efx.c
    ${LOOM_VENDOR_DIR}/app/dsp/bass303.c
    ${LOOM_VENDOR_DIR}/app/dsp/d909.c
    ${LOOM_VENDOR_DIR}/app/dsp/bench.c
    ${LOOM_VENDOR_DIR}/app/seq/pattern.c
    ${LOOM_VENDOR_DIR}/app/seq/seq.c
)

target_include_directories(loom_core
    PUBLIC
        ${LOOM_DIR}
    PRIVATE
        ${LOOM_VENDOR_DIR}/gen
        ${LOOM_VENDOR_DIR}/app
        ${LOOM_VENDOR_DIR}/app/dsp
        ${LOOM_VENDOR_DIR}/app/seq
        ${LOOM_VENDOR_DIR}/base/include
        ${LOOM_VENDOR_DIR}/base/device
        ${LOOM_VENDOR_DIR}/base/host
        ${LOOM_VENDOR_DIR}/base/lib
)

target_compile_definitions(loom_core PRIVATE
    PLAT_HOST=1
    PLAT_WEB=1
    FM1B_UAC=1
    FM1B_UAC_OUT=0
    FM1B_UAC_CH=10
    FM1B_APP_END=0x97000u
    FM1B_RES=1
    FM1B_BUILD=0x671D6489u
    LOOM_CARD=0
)

set_target_properties(loom_core PROPERTIES
    C_STANDARD 99
    C_STANDARD_REQUIRED ON
    C_EXTENSIONS ON
    POSITION_INDEPENDENT_CODE ON
)

target_compile_options(loom_core PRIVATE
    -O2
    -ffp-contract=off
    -fvisibility=hidden
    -w
    -include
    ${LOOM_DIR}/loom_symbol_prefix.h
)

target_link_libraries(loom_core PRIVATE m)
