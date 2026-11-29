# Shared by the Android build (app/src/main/cpp/CMakeLists.txt) and the Linux host tests
# (app/src/test/cpp/CMakeLists.txt) so both compile the bank identically.
#
# felucca_add_variant(<rate>) creates the static library felucca_<rate>: felucca_bank.c built with
# FE_FS=<rate> against the vendored MIT engines and the pre-generated table header for that rate.
get_filename_component(FELUCCA_DIR "${CMAKE_CURRENT_LIST_DIR}" ABSOLUTE)
set(FELUCCA_ENGINES_DIR "${FELUCCA_DIR}/../third_party/felucca-engines")

function(felucca_add_variant RATE)
    add_library(felucca_${RATE} STATIC ${FELUCCA_DIR}/felucca_bank.c)
    target_include_directories(felucca_${RATE}
        PUBLIC ${FELUCCA_DIR}
        PRIVATE ${FELUCCA_DIR}/tables ${FELUCCA_ENGINES_DIR}/src)
    target_compile_definitions(felucca_${RATE} PRIVATE FE_FS=${RATE})
    set_target_properties(felucca_${RATE} PROPERTIES
        C_STANDARD 99
        C_STANDARD_REQUIRED ON
        C_EXTENSIONS ON            # the engines use __attribute__((noinline)) (GCC/Clang)
        POSITION_INDEPENDENT_CODE ON)
    target_compile_options(felucca_${RATE} PRIVATE
        -O3 -Wall -Wextra -Werror
        -Wno-unused-function -Wno-unused-parameter
        -Wno-sign-compare)         # vendored dsp.c FE_HOLD(n) at FS != 44100, see VENDORED.md
endfunction()
