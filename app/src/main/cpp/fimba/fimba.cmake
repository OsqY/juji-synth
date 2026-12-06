# Shared by Android (app/src/main/cpp/CMakeLists.txt) and Linux host tests
# (app/src/test/cpp/CMakeLists.txt) so fimba_core compiles identically everywhere.
get_filename_component(FIMBA_DIR "${CMAKE_CURRENT_LIST_DIR}" ABSOLUTE)
set(FIMBA_VENDOR_DIR "${FIMBA_DIR}/../third_party/fm1_fimba")

set(FIMBA_VERSION "0.7.0")
if(EXISTS "${FIMBA_VENDOR_DIR}/VERSION")
    file(STRINGS "${FIMBA_VENDOR_DIR}/VERSION" FIMBA_VER_LINES)
    if(FIMBA_VER_LINES)
        list(GET FIMBA_VER_LINES 0 FIMBA_VERSION)
        string(STRIP "${FIMBA_VERSION}" FIMBA_VERSION)
    endif()
endif()

add_library(fimba_core STATIC ${FIMBA_DIR}/fimba_bridge.c)

target_include_directories(fimba_core
    PUBLIC
        ${FIMBA_DIR}
    PRIVATE
        ${FIMBA_VENDOR_DIR}/gen
        ${FIMBA_VENDOR_DIR}/firmware/src
        ${FIMBA_VENDOR_DIR}/firmware/src/app
        ${FIMBA_VENDOR_DIR}/firmware/src/dsp
)

target_compile_definitions(fimba_core PRIVATE
    OM_HOST=1
    OM_WEB=1
    OM_VERSION="${FIMBA_VERSION}"
)

set_target_properties(fimba_core PROPERTIES
    C_STANDARD 99
    C_STANDARD_REQUIRED ON
    C_EXTENSIONS ON
    POSITION_INDEPENDENT_CODE ON
)

target_compile_options(fimba_core PRIVATE
    -O2
    -ffp-contract=off
    -fvisibility=hidden
    -w
)

target_link_libraries(fimba_core PRIVATE m)
