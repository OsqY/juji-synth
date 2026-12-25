# Shared by Android (app/src/main/cpp/CMakeLists.txt) and Linux host tests
# (app/src/test/cpp/CMakeLists.txt) so screw_core compiles identically everywhere.
get_filename_component(SCREW_DIR "${CMAKE_CURRENT_LIST_DIR}" ABSOLUTE)
set(SCREW_VENDOR_DIR "${SCREW_DIR}/../third_party/fm1_screw")

add_library(screw_core STATIC ${SCREW_DIR}/screw_bridge.c)

target_include_directories(screw_core
    PUBLIC
        ${SCREW_DIR}
    PRIVATE
        ${SCREW_VENDOR_DIR}/core
)

target_compile_definitions(screw_core PRIVATE
    PLAT_HOST=1
)

set_target_properties(screw_core PROPERTIES
    C_STANDARD 99
    C_STANDARD_REQUIRED ON
    C_EXTENSIONS ON
    POSITION_INDEPENDENT_CODE ON
)

target_compile_options(screw_core PRIVATE
    -O2
    -ffp-contract=off
    -fvisibility=hidden
    -Wall
    -Wextra
    -Wdouble-promotion
)
