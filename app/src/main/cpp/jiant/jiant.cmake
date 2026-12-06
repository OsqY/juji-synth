# Shared by Android (app/src/main/cpp/CMakeLists.txt) and Linux host tests
# (app/src/test/cpp/CMakeLists.txt) so jiant_core compiles identically everywhere.
get_filename_component(JIANT_DIR "${CMAKE_CURRENT_LIST_DIR}" ABSOLUTE)
set(JIANT_VENDOR_DIR "${JIANT_DIR}/../third_party/jiant")

set(JIANT_VERSION "JIANT")
if(EXISTS "${JIANT_VENDOR_DIR}/firmware/src/felucca.c")
    file(STRINGS "${JIANT_VENDOR_DIR}/firmware/src/felucca.c" JIANT_VER_LINES REGEX "^#define FELUCCA_VERSION \"[^\"]+\"")
    if(JIANT_VER_LINES)
        list(GET JIANT_VER_LINES 0 JIANT_VER_LINE)
        string(REGEX REPLACE "^#define FELUCCA_VERSION \"([^\"]+)\".*" "\\1" JIANT_VERSION "${JIANT_VER_LINE}")
    endif()
endif()

add_library(jiant_core STATIC ${JIANT_DIR}/jiant_bridge.c)

target_include_directories(jiant_core
    PUBLIC
        ${JIANT_DIR}
        ${JIANT_VENDOR_DIR}/ports/core
    PRIVATE
        ${JIANT_VENDOR_DIR}/gen
        ${JIANT_VENDOR_DIR}/firmware/src
)

target_compile_definitions(jiant_core PRIVATE
    FELUCCA_VERSION="${JIANT_VERSION}"
    FELUCCA_HOST_POWER=1
    JIANT_NO_REAL_LOAD=1
)

set_target_properties(jiant_core PROPERTIES
    C_STANDARD 99
    C_STANDARD_REQUIRED ON
    C_EXTENSIONS ON
    POSITION_INDEPENDENT_CODE ON
)

target_compile_options(jiant_core PRIVATE
    -O2
    -ffp-contract=off
    -fvisibility=hidden
    -w
)

target_link_libraries(jiant_core PRIVATE m)
