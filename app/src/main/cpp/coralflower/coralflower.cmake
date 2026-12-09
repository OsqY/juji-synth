# Shared by Android (app/src/main/cpp/CMakeLists.txt) and Linux host tests
# (app/src/test/cpp/CMakeLists.txt) so coralflower_core compiles identically everywhere.
get_filename_component(CORAL_DIR "${CMAKE_CURRENT_LIST_DIR}" ABSOLUTE)
set(CORAL_VENDOR_DIR "${CORAL_DIR}/../third_party/coralflower")

add_library(coralflower_core STATIC ${CORAL_DIR}/coralflower_bridge.c)

target_include_directories(coralflower_core
    PUBLIC
        ${CORAL_DIR}
    PRIVATE
        ${CORAL_VENDOR_DIR}/tools/emu/web/compat
        ${CORAL_VENDOR_DIR}/gen
        ${CORAL_VENDOR_DIR}/firmware/src
        ${CORAL_VENDOR_DIR}/firmware/hal
        ${CORAL_VENDOR_DIR}/tools/emu
)

target_compile_definitions(coralflower_core PRIVATE
    EMU_WEB=1
    CF_EVENT_DIAG=0
    FELUCCA_VERSION="CoralFlower"
)

set_target_properties(coralflower_core PROPERTIES
    C_STANDARD 11
    C_STANDARD_REQUIRED ON
    C_EXTENSIONS ON
    POSITION_INDEPENDENT_CODE ON
)

target_compile_options(coralflower_core PRIVATE
    -O2
    -ffp-contract=off
    -fvisibility=hidden
    -w
)

target_link_libraries(coralflower_core PRIVATE m)
