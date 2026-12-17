get_filename_component(TASTYWAVES_DIR "${CMAKE_CURRENT_LIST_DIR}" ABSOLUTE)
set(TASTYWAVES_VENDOR_DIR "${TASTYWAVES_DIR}/../third_party/tastywaves")

add_library(tastywaves_core STATIC ${TASTYWAVES_DIR}/tastywaves_bridge.c)

target_include_directories(tastywaves_core
    PUBLIC
        ${TASTYWAVES_DIR}
    PRIVATE
        ${TASTYWAVES_VENDOR_DIR}/firmware/src
        ${TASTYWAVES_VENDOR_DIR}/firmware/gen
)

target_compile_definitions(tastywaves_core PRIVATE
    APP_VER="1.0"
)

set_target_properties(tastywaves_core PROPERTIES
    C_STANDARD 11
    C_STANDARD_REQUIRED ON
    C_EXTENSIONS ON
    POSITION_INDEPENDENT_CODE ON
)

target_compile_options(tastywaves_core PRIVATE
    -O2
    -ffp-contract=off
    -fvisibility=hidden
    -w
)

target_link_libraries(tastywaves_core PRIVATE m)
