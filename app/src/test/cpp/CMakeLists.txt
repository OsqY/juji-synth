cmake_minimum_required(VERSION 3.16)
project(felucca_host_test LANGUAGES C CXX)

# Linux host tests for the Felucca bank. Run through the Gradle task `feluccaHostTest`
# (or: cmake -S app/src/test/cpp -B build/felucca-host-test && cmake --build ... && ctest).
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/felucca/felucca.cmake)
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/jiant/jiant.cmake)
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/fimba/fimba.cmake)
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/x0x/x0x.cmake)
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/hortator/hortator.cmake)
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/dxsloop/dxsloop.cmake)
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/amb/amb.cmake)
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/fmini/fmini.cmake)
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/coralflower/coralflower.cmake)
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/zp12/zp12.cmake)
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/tastywaves/tastywaves.cmake)
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/tessera/tessera.cmake)
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/loom/loom.cmake)
include(${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/screw/screw.cmake)

option(FELUCCA_SANITIZE "Build the bank and tests with ASan + UBSan" OFF)

foreach(RATE 44100 48000 96000)
    felucca_add_variant(${RATE})
    if(FELUCCA_SANITIZE)
        target_compile_options(felucca_${RATE} PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    endif()
endforeach()

add_executable(felucca_bank_test felucca_bank_test.c)
target_link_libraries(felucca_bank_test PRIVATE felucca_44100 felucca_48000 felucca_96000)
target_compile_options(felucca_bank_test PRIVATE -Wall -Wextra -Werror)
if(FELUCCA_SANITIZE)
    target_compile_options(felucca_bank_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(felucca_bank_test PRIVATE -fsanitize=address,undefined)
endif()

enable_testing()
add_test(NAME felucca_bank COMMAND felucca_bank_test)

find_package(Threads REQUIRED)
add_executable(felucca_host_test
    felucca_host_test.cpp
    ../../main/cpp/felucca/FeluccaSynthHost.cpp
)
target_include_directories(felucca_host_test PRIVATE ../../main/cpp ../../main/cpp/felucca)
target_link_libraries(felucca_host_test PRIVATE felucca_44100 felucca_48000 felucca_96000 Threads::Threads)
set_target_properties(felucca_host_test PROPERTIES
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(felucca_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(felucca_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(felucca_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME felucca_host COMMAND felucca_host_test)

add_executable(sound_module_host_test
    SoundModuleHostTest.cpp
    ../../main/cpp/felucca/FeluccaSynthHost.cpp
)
target_include_directories(sound_module_host_test PRIVATE ../../main/cpp ../../main/cpp/felucca)
target_link_libraries(sound_module_host_test PRIVATE felucca_44100 felucca_48000 felucca_96000 Threads::Threads)
set_target_properties(sound_module_host_test PROPERTIES
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(sound_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(sound_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(sound_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME sound_module_host COMMAND sound_module_host_test)

set(SOUNDTOUCH_HOST_DIR ${CMAKE_CURRENT_LIST_DIR}/../../main/cpp/soundtouch)
add_library(soundtouch_host STATIC
    ${SOUNDTOUCH_HOST_DIR}/source/AAFilter.cpp
    ${SOUNDTOUCH_HOST_DIR}/source/BPMDetect.cpp
    ${SOUNDTOUCH_HOST_DIR}/source/FIFOSampleBuffer.cpp
    ${SOUNDTOUCH_HOST_DIR}/source/FIRFilter.cpp
    ${SOUNDTOUCH_HOST_DIR}/source/InterpolateCubic.cpp
    ${SOUNDTOUCH_HOST_DIR}/source/InterpolateLinear.cpp
    ${SOUNDTOUCH_HOST_DIR}/source/InterpolateShannon.cpp
    ${SOUNDTOUCH_HOST_DIR}/source/PeakFinder.cpp
    ${SOUNDTOUCH_HOST_DIR}/source/RateTransposer.cpp
    ${SOUNDTOUCH_HOST_DIR}/source/SoundTouch.cpp
    ${SOUNDTOUCH_HOST_DIR}/source/TDStretch.cpp
    ${SOUNDTOUCH_HOST_DIR}/source/cpu_detect_x86.cpp
    ${SOUNDTOUCH_HOST_DIR}/source/mmx_optimized.cpp
    ${SOUNDTOUCH_HOST_DIR}/source/sse_optimized.cpp
)
target_include_directories(soundtouch_host PUBLIC
    ${SOUNDTOUCH_HOST_DIR}/include
    ${SOUNDTOUCH_HOST_DIR}/source
)
target_compile_definitions(soundtouch_host PRIVATE SOUNDTOUCH_FLOAT_SAMPLES)
target_compile_options(soundtouch_host PRIVATE -Wno-unused-parameter)
set_target_properties(soundtouch_host PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_link_libraries(soundtouch_host PUBLIC ${CMAKE_DL_LIBS})

add_executable(juji_dsp_host_test
    SynthVoiceGainTest.cpp
    ../../main/cpp/SynthVoice.cpp
    ../../main/cpp/SynthInstrument.cpp
    ../../main/cpp/Oscillator.cpp
    ../../main/cpp/Filter.cpp
    ../../main/cpp/Envelope.cpp
    ../../main/cpp/LFO.cpp
    ../../main/cpp/ModulationMatrix.cpp
    ../../main/cpp/Sequencer.cpp
    ../../main/cpp/Reverb.cpp
    ../../main/cpp/Delay.cpp
    ../../main/cpp/Distortion.cpp
    ../../main/cpp/Chorus.cpp
    ../../main/cpp/SamplerVoice.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
    ../../main/cpp/MixerChannel.cpp
    ../../main/cpp/MasterBus.cpp
    ../../main/cpp/AudioClipPlayer.cpp
)
target_include_directories(juji_dsp_host_test PRIVATE ../../main/cpp)
target_link_libraries(juji_dsp_host_test PRIVATE soundtouch_host)
set_target_properties(juji_dsp_host_test PROPERTIES
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(juji_dsp_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(juji_dsp_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(juji_dsp_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME juji_dsp_host COMMAND juji_dsp_host_test)

foreach(RATE 44100 48000 96000)
    add_test(NAME no_heap_or_io_symbols_${RATE}
        COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_no_heap_symbols.sh $<TARGET_FILE:felucca_${RATE}>)
endforeach()

if(FELUCCA_SANITIZE)
    target_compile_options(jiant_core PRIVATE -fsanitize=address -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_compile_options(fimba_core PRIVATE -fsanitize=address -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_compile_options(x0x_core PRIVATE -fsanitize=address -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_compile_options(hortator_core PRIVATE -fsanitize=address -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_compile_options(dxsloop_core PRIVATE -fsanitize=address -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_compile_options(amb_core PRIVATE -fsanitize=address -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_compile_options(fmini_core PRIVATE -fsanitize=address -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_compile_options(coralflower_core PRIVATE -fsanitize=address -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_compile_options(zp12_core PRIVATE -fsanitize=address -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_compile_options(tastywaves_core PRIVATE -fsanitize=address -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_compile_options(tessera_core PRIVATE -fsanitize=address -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_compile_options(loom_core PRIVATE -fsanitize=address -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_compile_options(screw_core PRIVATE -fsanitize=address -fno-sanitize-recover=all -fno-omit-frame-pointer)
endif()

add_executable(jiant_module_host_test
    JiantModuleHostTest.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/jiant/JiantModuleHost.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
)
target_include_directories(jiant_module_host_test PRIVATE ../../main/cpp ../../main/cpp/fm1 ../../main/cpp/jiant)
target_link_libraries(jiant_module_host_test PRIVATE jiant_core soundtouch_host Threads::Threads)
set_target_properties(jiant_module_host_test PROPERTIES
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(jiant_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(jiant_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(jiant_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME jiant_module_host COMMAND jiant_module_host_test)

add_library(fm1_fimba_plugin SHARED
    ../../main/cpp/fimba/FimbaModuleHost.cpp
)
target_include_directories(fm1_fimba_plugin PRIVATE ../../main/cpp ../../main/cpp/fm1 ../../main/cpp/fimba)
target_compile_definitions(fm1_fimba_plugin PRIVATE
    JUJI_FM1_DYNAMIC_CORES=1
    JUJI_FM1_BUILD_PLUGIN=1
)
set_target_properties(fm1_fimba_plugin PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_compile_options(fm1_fimba_plugin PRIVATE -O2 -fvisibility=hidden -Wall -Wextra -Werror -Wno-unused-parameter)
target_link_options(fm1_fimba_plugin PRIVATE -Wl,--exclude-libs,ALL)
target_link_libraries(fm1_fimba_plugin PRIVATE fimba_core m)
if(FELUCCA_SANITIZE)
    target_compile_options(fm1_fimba_plugin PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(fm1_fimba_plugin PRIVATE -fsanitize=address,undefined)
endif()

add_executable(fm1_module_host_test
    Fm1ModuleHostTest.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
)
target_include_directories(fm1_module_host_test PRIVATE ../../main/cpp ../../main/cpp/fm1)
target_compile_definitions(fm1_module_host_test PRIVATE
    JUJI_TEST_FM1_PLUGIN_PATH="$<TARGET_FILE:fm1_fimba_plugin>"
)
add_dependencies(fm1_module_host_test fm1_fimba_plugin)
target_link_libraries(fm1_module_host_test PRIVATE soundtouch_host Threads::Threads)
set_target_properties(fm1_module_host_test PROPERTIES
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(fm1_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(fm1_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(fm1_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME fm1_module_host COMMAND fm1_module_host_test)
add_test(NAME jiant_symbol_hygiene
    COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_jiant_symbols.sh $<TARGET_FILE:jiant_core>)

add_executable(fimba_module_host_test
    FimbaModuleHostTest.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/fimba/FimbaModuleHost.cpp
    ../../main/cpp/jiant/JiantModuleHost.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
)
target_include_directories(fimba_module_host_test PRIVATE ../../main/cpp ../../main/cpp/fm1 ../../main/cpp/fimba ../../main/cpp/jiant)
target_link_libraries(fimba_module_host_test PRIVATE fimba_core jiant_core soundtouch_host Threads::Threads)
set_target_properties(fimba_module_host_test PROPERTIES
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(fimba_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(fimba_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(fimba_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME fimba_module_host COMMAND fimba_module_host_test)
add_test(NAME fimba_symbol_hygiene
    COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_fimba_symbols.sh $<TARGET_FILE:fimba_core>)

add_executable(x0x_module_host_test
    X0xModuleHostTest.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/x0x/X0xModuleHost.cpp
    ../../main/cpp/fimba/FimbaModuleHost.cpp
    ../../main/cpp/jiant/JiantModuleHost.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
)
target_include_directories(x0x_module_host_test PRIVATE ../../main/cpp ../../main/cpp/fm1 ../../main/cpp/x0x ../../main/cpp/fimba ../../main/cpp/jiant)
target_link_libraries(x0x_module_host_test PRIVATE x0x_core fimba_core jiant_core soundtouch_host Threads::Threads)
set_target_properties(x0x_module_host_test PROPERTIES
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(x0x_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(x0x_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(x0x_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME x0x_module_host COMMAND x0x_module_host_test)
add_test(NAME x0x_symbol_hygiene
    COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_x0x_symbols.sh $<TARGET_FILE:x0x_core>)

add_executable(hortator_module_host_test
    HortatorModuleHostTest.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/hortator/HortatorModuleHost.cpp
    ../../main/cpp/x0x/X0xModuleHost.cpp
    ../../main/cpp/fimba/FimbaModuleHost.cpp
    ../../main/cpp/jiant/JiantModuleHost.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
)
target_include_directories(hortator_module_host_test PRIVATE ../../main/cpp ../../main/cpp/fm1 ../../main/cpp/hortator ../../main/cpp/x0x ../../main/cpp/fimba ../../main/cpp/jiant)
target_link_libraries(hortator_module_host_test PRIVATE hortator_core x0x_core fimba_core jiant_core soundtouch_host Threads::Threads)
set_target_properties(hortator_module_host_test PROPERTIES
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(hortator_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(hortator_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(hortator_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME hortator_module_host COMMAND hortator_module_host_test)
add_test(NAME hortator_symbol_hygiene
    COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_hortator_symbols.sh $<TARGET_FILE:hortator_core>)

add_executable(dxsloop_module_host_test
    DxsloopModuleHostTest.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/dxsloop/DxsloopModuleHost.cpp
    ../../main/cpp/hortator/HortatorModuleHost.cpp
    ../../main/cpp/x0x/X0xModuleHost.cpp
    ../../main/cpp/fimba/FimbaModuleHost.cpp
    ../../main/cpp/jiant/JiantModuleHost.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
)
target_include_directories(dxsloop_module_host_test PRIVATE ../../main/cpp ../../main/cpp/fm1 ../../main/cpp/dxsloop ../../main/cpp/hortator ../../main/cpp/x0x ../../main/cpp/fimba ../../main/cpp/jiant)
target_link_libraries(dxsloop_module_host_test PRIVATE dxsloop_core hortator_core x0x_core fimba_core jiant_core soundtouch_host Threads::Threads)
set_target_properties(dxsloop_module_host_test PROPERTIES
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(dxsloop_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(dxsloop_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(dxsloop_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME dxsloop_module_host COMMAND dxsloop_module_host_test)
add_test(NAME dxsloop_symbol_hygiene
    COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_dxsloop_symbols.sh $<TARGET_FILE:dxsloop_core>)

add_executable(amb_module_host_test
    AmbModuleHostTest.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/amb/AmbModuleHost.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
)
target_include_directories(amb_module_host_test PRIVATE ../../main/cpp ../../main/cpp/fm1 ../../main/cpp/amb)
target_link_libraries(amb_module_host_test PRIVATE amb_core soundtouch_host Threads::Threads)
set_target_properties(amb_module_host_test PROPERTIES
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(amb_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(amb_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(amb_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME amb_module_host COMMAND amb_module_host_test)
add_test(NAME amb_symbol_hygiene
    COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_amb_symbols.sh $<TARGET_FILE:amb_core>)

add_executable(fmini_module_host_test
    FminiModuleHostTest.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/fmini/FminiModuleHost.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
)
target_include_directories(fmini_module_host_test PRIVATE ../../main/cpp ../../main/cpp/fm1 ../../main/cpp/fmini)
target_link_libraries(fmini_module_host_test PRIVATE fmini_core soundtouch_host Threads::Threads)
set_target_properties(fmini_module_host_test PROPERTIES
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(fmini_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(fmini_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(fmini_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME fmini_module_host COMMAND fmini_module_host_test)
add_test(NAME fmini_symbol_hygiene
    COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_fmini_symbols.sh $<TARGET_FILE:fmini_core>)

add_executable(coralflower_module_host_test
    CoralflowerModuleHostTest.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/coralflower/CoralflowerModuleHost.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
)
target_include_directories(coralflower_module_host_test PRIVATE ../../main/cpp ../../main/cpp/fm1 ../../main/cpp/coralflower)
target_link_libraries(coralflower_module_host_test PRIVATE coralflower_core fmini_core amb_core dxsloop_core hortator_core x0x_core fimba_core jiant_core soundtouch_host Threads::Threads)
set_target_properties(coralflower_module_host_test PROPERTIES
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(coralflower_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(coralflower_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(coralflower_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME coralflower_module_host COMMAND coralflower_module_host_test)
add_test(NAME coralflower_symbol_hygiene
    COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_coralflower_symbols.sh $<TARGET_FILE:coralflower_core>)

add_executable(zp12_module_host_test
    Zp12ModuleHostTest.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/zp12/Zp12ModuleHost.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
)
target_include_directories(zp12_module_host_test PRIVATE ../../main/cpp ../../main/cpp/fm1 ../../main/cpp/zp12)
target_link_libraries(zp12_module_host_test PRIVATE zp12_core coralflower_core fmini_core amb_core dxsloop_core hortator_core x0x_core fimba_core jiant_core soundtouch_host Threads::Threads)
set_target_properties(zp12_module_host_test PROPERTIES
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(zp12_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(zp12_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(zp12_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME zp12_module_host COMMAND zp12_module_host_test)
add_test(NAME zp12_symbol_hygiene
    COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_zp12_symbols.sh $<TARGET_FILE:zp12_core>)

add_executable(tastywaves_module_host_test
    TastywavesModuleHostTest.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/tastywaves/TastywavesModuleHost.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
)
target_include_directories(tastywaves_module_host_test PRIVATE ../../main/cpp ../../main/cpp/fm1 ../../main/cpp/tastywaves)
target_link_libraries(tastywaves_module_host_test PRIVATE tastywaves_core soundtouch_host Threads::Threads)
set_target_properties(tastywaves_module_host_test PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_compile_options(tastywaves_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(tastywaves_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(tastywaves_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME tastywaves_module_host COMMAND tastywaves_module_host_test)
add_test(NAME tastywaves_symbol_hygiene
    COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_tastywaves_symbols.sh $<TARGET_FILE:tastywaves_core>)

add_executable(screw_module_host_test
    ScrewModuleHostTest.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/screw/ScrewModuleHost.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
)
target_include_directories(screw_module_host_test PRIVATE ../../main/cpp ../../main/cpp/fm1 ../../main/cpp/screw)
target_link_libraries(screw_module_host_test PRIVATE screw_core soundtouch_host Threads::Threads)
set_target_properties(screw_module_host_test PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_compile_options(screw_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(screw_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(screw_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME screw_module_host COMMAND screw_module_host_test)
add_test(NAME screw_symbol_hygiene
    COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_screw_symbols.sh $<TARGET_FILE:screw_core>)

add_executable(tessera_module_host_test
    TesseraModuleHostTest.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/tessera/TesseraModuleHost.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
)
target_include_directories(tessera_module_host_test PRIVATE ../../main/cpp ../../main/cpp/fm1 ../../main/cpp/tessera)
target_link_libraries(tessera_module_host_test PRIVATE tessera_core soundtouch_host Threads::Threads)
set_target_properties(tessera_module_host_test PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_compile_options(tessera_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(tessera_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(tessera_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME tessera_module_host COMMAND tessera_module_host_test)
add_test(NAME tessera_symbol_hygiene
    COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_tessera_symbols.sh $<TARGET_FILE:tessera_core>)

add_executable(loom_module_host_test
    LoomModuleHostTest.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/loom/LoomModuleHost.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
)
target_include_directories(loom_module_host_test PRIVATE ../../main/cpp ../../main/cpp/fm1 ../../main/cpp/loom)
target_link_libraries(loom_module_host_test PRIVATE loom_core soundtouch_host Threads::Threads)
set_target_properties(loom_module_host_test PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_compile_options(loom_module_host_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(loom_module_host_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(loom_module_host_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME loom_module_host COMMAND loom_module_host_test)
add_test(NAME loom_symbol_hygiene
    COMMAND sh ${CMAKE_CURRENT_LIST_DIR}/check_loom_symbols.sh $<TARGET_FILE:loom_core>)

add_executable(midi_stream_parser_test
    MidiStreamParserTest.cpp
    ../../main/cpp/midi/MidiStreamParser.cpp
)
target_include_directories(midi_stream_parser_test PRIVATE ../../main/cpp)
target_link_libraries(midi_stream_parser_test PRIVATE Threads::Threads)
set_target_properties(midi_stream_parser_test PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_compile_options(midi_stream_parser_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(midi_stream_parser_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(midi_stream_parser_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME midi_stream_parser COMMAND midi_stream_parser_test)

add_executable(transport_scheduler_test
    TransportSchedulerTest.cpp
)
target_include_directories(transport_scheduler_test PRIVATE ../../main/cpp)
set_target_properties(transport_scheduler_test PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_compile_options(transport_scheduler_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(transport_scheduler_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(transport_scheduler_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME transport_scheduler COMMAND transport_scheduler_test)

add_library(audio_engine_host STATIC
    ../../main/cpp/AudioEngine.cpp
    ../../main/cpp/Transport.cpp
    ../../main/cpp/EventQueue.cpp
    ../../main/cpp/AudioRecorder.cpp
    ../../main/cpp/TimeStretchWorker.cpp
    ../../main/cpp/SamplerInstrument.cpp
    ../../main/cpp/SamplerVoice.cpp
    ../../main/cpp/SynthInstrument.cpp
    ../../main/cpp/SynthVoice.cpp
    ../../main/cpp/Oscillator.cpp
    ../../main/cpp/Filter.cpp
    ../../main/cpp/Envelope.cpp
    ../../main/cpp/LFO.cpp
    ../../main/cpp/Reverb.cpp
    ../../main/cpp/Delay.cpp
    ../../main/cpp/Distortion.cpp
    ../../main/cpp/Chorus.cpp
    ../../main/cpp/ModulationMatrix.cpp
    ../../main/cpp/Sequencer.cpp
    ../../main/cpp/MixerChannel.cpp
    ../../main/cpp/Bus.cpp
    ../../main/cpp/MasterBus.cpp
    ../../main/cpp/AudioClipPlayer.cpp
    ../../main/cpp/SampleBuffer.cpp
    ../../main/cpp/WavWriter.cpp
    ../../main/cpp/midi/MidiStreamParser.cpp
    ../../main/cpp/midi/NativeMidiRouter.cpp
    ../../main/cpp/midi/NativeMidiInput.cpp
    ../../main/cpp/felucca/FeluccaSynthHost.cpp
    ../../main/cpp/fm1/Fm1ModuleHost.cpp
    ../../main/cpp/jiant/JiantModuleHost.cpp
    ../../main/cpp/fimba/FimbaModuleHost.cpp
    ../../main/cpp/x0x/X0xModuleHost.cpp
    ../../main/cpp/hortator/HortatorModuleHost.cpp
    ../../main/cpp/dxsloop/DxsloopModuleHost.cpp
    ../../main/cpp/amb/AmbModuleHost.cpp
    ../../main/cpp/fmini/FminiModuleHost.cpp
    ../../main/cpp/coralflower/CoralflowerModuleHost.cpp
    ../../main/cpp/zp12/Zp12ModuleHost.cpp
    ../../main/cpp/tastywaves/TastywavesModuleHost.cpp
    ../../main/cpp/tessera/TesseraModuleHost.cpp
    ../../main/cpp/loom/LoomModuleHost.cpp
    ../../main/cpp/screw/ScrewModuleHost.cpp
)
target_include_directories(audio_engine_host PUBLIC
    ${CMAKE_CURRENT_LIST_DIR}/host_stubs
    ../../main/cpp
    ../../main/cpp/felucca
    ../../main/cpp/fm1
    ../../main/cpp/jiant
    ../../main/cpp/fimba
    ../../main/cpp/x0x
    ../../main/cpp/hortator
    ../../main/cpp/dxsloop
    ../../main/cpp/amb
    ../../main/cpp/fmini
    ../../main/cpp/coralflower
    ../../main/cpp/zp12
    ../../main/cpp/tastywaves
    ../../main/cpp/tessera
    ../../main/cpp/loom
    ../../main/cpp/screw
)
target_link_libraries(audio_engine_host PUBLIC
    soundtouch_host
    felucca_44100 felucca_48000 felucca_96000
    jiant_core fimba_core x0x_core hortator_core dxsloop_core amb_core fmini_core coralflower_core zp12_core tastywaves_core tessera_core screw_core loom_core
    Threads::Threads
)
set_target_properties(audio_engine_host PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_compile_options(audio_engine_host PRIVATE -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(audio_engine_host PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
endif()

add_executable(realtime_safety_test
    RealtimeSafetyTest.cpp
    RealtimeAllocGuard.cpp
)
target_link_libraries(realtime_safety_test PRIVATE audio_engine_host)
set_target_properties(realtime_safety_test PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_compile_options(realtime_safety_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(realtime_safety_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(realtime_safety_test PRIVATE -fsanitize=address,undefined)
else()
    target_link_options(realtime_safety_test PRIVATE -Wl,--wrap=malloc -Wl,--wrap=calloc -Wl,--wrap=realloc)
endif()

add_executable(fm1_multibus_test
    Fm1MultiBusTest.cpp
)
target_link_libraries(fm1_multibus_test PRIVATE audio_engine_host)
set_target_properties(fm1_multibus_test PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_compile_options(fm1_multibus_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(fm1_multibus_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(fm1_multibus_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME Fm1MultiBusTest COMMAND fm1_multibus_test)

add_executable(automation_playback_test
    AutomationPlaybackTest.cpp
)
target_link_libraries(automation_playback_test PRIVATE audio_engine_host)
set_target_properties(automation_playback_test PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_compile_options(automation_playback_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(automation_playback_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(automation_playback_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME automation_playback COMMAND automation_playback_test)
add_test(NAME realtime_safety COMMAND realtime_safety_test)

add_executable(golden_master_render_test
    GoldenMasterRenderTest.cpp
)
target_link_libraries(golden_master_render_test PRIVATE audio_engine_host)
set_target_properties(golden_master_render_test PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_compile_options(golden_master_render_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(golden_master_render_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(golden_master_render_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME golden_master_render COMMAND golden_master_render_test)

add_executable(stereo_metering_test
    StereoMeteringTest.cpp
)
target_link_libraries(stereo_metering_test PRIVATE audio_engine_host)
set_target_properties(stereo_metering_test PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_compile_options(stereo_metering_test PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
if(FELUCCA_SANITIZE)
    target_compile_options(stereo_metering_test PRIVATE -fsanitize=address,undefined -fno-sanitize-recover=all -fno-omit-frame-pointer)
    target_link_options(stereo_metering_test PRIVATE -fsanitize=address,undefined)
endif()
add_test(NAME stereo_metering COMMAND stereo_metering_test)
