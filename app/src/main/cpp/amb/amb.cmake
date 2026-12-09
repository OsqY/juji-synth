# Shared by Android (app/src/main/cpp/CMakeLists.txt) and Linux host tests
# (app/src/test/cpp/CMakeLists.txt) so amb_core compiles identically everywhere.
get_filename_component(AMB_DIR "${CMAKE_CURRENT_LIST_DIR}" ABSOLUTE)
set(AMB_VENDOR_DIR "${AMB_DIR}/../third_party/fm1_amb")

add_library(amb_core STATIC ${AMB_DIR}/amb_bridge.c)

target_include_directories(amb_core
    PUBLIC
        ${AMB_DIR}
    PRIVATE
        ${AMB_VENDOR_DIR}/gen
        ${AMB_VENDOR_DIR}/app
        ${AMB_VENDOR_DIR}/app/dsp
        ${AMB_VENDOR_DIR}/base/include
        ${AMB_VENDOR_DIR}/base/device
        ${AMB_VENDOR_DIR}/base/host
)

target_compile_definitions(amb_core PRIVATE
    OM_HOST=1
    OM_WEB=1
    PLAT_WEB=1
    APP_VERSION="AMB-1"
)

set_target_properties(amb_core PROPERTIES
    C_STANDARD 99
    C_STANDARD_REQUIRED ON
    C_EXTENSIONS ON
    POSITION_INDEPENDENT_CODE ON
)

target_compile_options(amb_core PRIVATE
    -O2
    -ffp-contract=off
    -fvisibility=hidden
    -w
)

target_link_libraries(amb_core PRIVATE m)
