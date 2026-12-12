# Shared by Android (app/src/main/cpp/CMakeLists.txt) and Linux host tests
# (app/src/test/cpp/CMakeLists.txt) so zp12_core compiles identically everywhere.
get_filename_component(ZP12_DIR "${CMAKE_CURRENT_LIST_DIR}" ABSOLUTE)
set(ZP12_VENDOR_DIR "${ZP12_DIR}/../third_party/zp12")

add_library(zp12_core STATIC ${ZP12_DIR}/zp12_bridge.c)

target_include_directories(zp12_core
    PUBLIC
        ${ZP12_DIR}
    PRIVATE
        ${ZP12_VENDOR_DIR}/sim/hal
        ${ZP12_VENDOR_DIR}/firmware/src
        ${ZP12_VENDOR_DIR}/firmware/gen
        ${ZP12_VENDOR_DIR}/gen
)

target_compile_definitions(zp12_core PRIVATE
    ZP12_SIM=1
    ZP12_VER="3.0"
)

set_target_properties(zp12_core PROPERTIES
    C_STANDARD 11
    C_STANDARD_REQUIRED ON
    C_EXTENSIONS ON
    POSITION_INDEPENDENT_CODE ON
)

target_compile_options(zp12_core PRIVATE
    -O2
    -ffp-contract=off
    -fvisibility=hidden
    -w
)

target_link_libraries(zp12_core PRIVATE m)
