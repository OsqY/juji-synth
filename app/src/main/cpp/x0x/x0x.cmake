# Shared by Android (app/src/main/cpp/CMakeLists.txt) and Linux host tests
# (app/src/test/cpp/CMakeLists.txt) so x0x_core compiles identically everywhere.
get_filename_component(X0X_DIR "${CMAKE_CURRENT_LIST_DIR}" ABSOLUTE)
set(X0X_VENDOR_DIR "${X0X_DIR}/../third_party/fm1_x0x")

add_library(x0x_core STATIC
    ${X0X_DIR}/x0x_bridge.c
    ${X0X_VENDOR_DIR}/firmware/src/app/engine.c
    ${X0X_VENDOR_DIR}/firmware/src/dsp/drum909.c
    ${X0X_VENDOR_DIR}/firmware/src/dsp/drum808.c
    ${X0X_VENDOR_DIR}/firmware/src/dsp/bass303.c
    ${X0X_VENDOR_DIR}/firmware/src/dsp/breaks.c
    ${X0X_VENDOR_DIR}/firmware/src/dsp/fxbus.c
    ${X0X_VENDOR_DIR}/firmware/src/dsp/master.c
    ${X0X_VENDOR_DIR}/firmware/src/seq/sequencer.c
    ${X0X_VENDOR_DIR}/firmware/src/seq/tb3po.c
    ${X0X_VENDOR_DIR}/firmware/src/seq/pattern.c
    ${X0X_VENDOR_DIR}/firmware/src/seq/motion.c
)

target_include_directories(x0x_core
    PUBLIC
        ${X0X_DIR}
    PRIVATE
        ${X0X_VENDOR_DIR}/gen
        ${X0X_VENDOR_DIR}/firmware/src
        ${X0X_VENDOR_DIR}/firmware/src/app
        ${X0X_VENDOR_DIR}/firmware/src/dsp
        ${X0X_VENDOR_DIR}/firmware/src/seq
)

target_compile_definitions(x0x_core PRIVATE
    X0X_HOST=1
    X0X_WEB=1
    X0X_VERSION="1.0"
)

set_target_properties(x0x_core PROPERTIES
    C_STANDARD 99
    C_STANDARD_REQUIRED ON
    C_EXTENSIONS ON
    POSITION_INDEPENDENT_CODE ON
)

target_compile_options(x0x_core PRIVATE
    -O2
    -ffp-contract=off
    -fvisibility=hidden
    -w
    -include ${X0X_DIR}/x0x_symbol_prefix.h
)

target_link_libraries(x0x_core PRIVATE m)
