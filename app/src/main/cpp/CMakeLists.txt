cmake_minimum_required(VERSION 3.22)
project("jujisynth" LANGUAGES C CXX)

# Oboe audio library (local copy)
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/oboe oboe)

# SoundTouch pitch/time library (local copy)
set(SOUNDTOUCH_SOURCES
    soundtouch/source/AAFilter.cpp
    soundtouch/source/BPMDetect.cpp
    soundtouch/source/FIFOSampleBuffer.cpp
    soundtouch/source/FIRFilter.cpp
    soundtouch/source/InterpolateCubic.cpp
    soundtouch/source/InterpolateLinear.cpp
    soundtouch/source/InterpolateShannon.cpp
    soundtouch/source/PeakFinder.cpp
    soundtouch/source/RateTransposer.cpp
    soundtouch/source/SoundTouch.cpp
    soundtouch/source/TDStretch.cpp
    soundtouch/source/cpu_detect_x86.cpp
    soundtouch/source/mmx_optimized.cpp
    soundtouch/source/sse_optimized.cpp
)

add_library(soundtouch STATIC ${SOUNDTOUCH_SOURCES})

target_include_directories(soundtouch PUBLIC
    ${CMAKE_CURRENT_SOURCE_DIR}/soundtouch/include
    ${CMAKE_CURRENT_SOURCE_DIR}/soundtouch/source
)

target_compile_definitions(soundtouch PRIVATE SOUNDTOUCH_FLOAT_SAMPLES)
target_compile_options(soundtouch PRIVATE -O3 -ffast-math -Wno-unused-parameter)
target_compile_features(soundtouch PRIVATE cxx_std_20)

# Enable ARM Neon when building for ARMv7/ARM64
if(CMAKE_ANDROID_ARCH_ABI STREQUAL "armeabi-v7a" OR CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a")
    target_compile_definitions(soundtouch PRIVATE SOUNDTOUCH_USE_NEON)
    if(CMAKE_ANDROID_ARCH_ABI STREQUAL "armeabi-v7a")
        target_compile_options(soundtouch PRIVATE -mfpu=neon)
    endif()
endif()

# Felucca-Engines (MIT): the six engines are vendored under third_party/ and compiled as three
# static banks, one per supported sample rate (see felucca/felucca.cmake and felucca_bank.h).
include(${CMAKE_CURRENT_SOURCE_DIR}/felucca/felucca.cmake)
foreach(FELUCCA_RATE 44100 48000 96000)
    felucca_add_variant(${FELUCCA_RATE})
endforeach()

# JIANT (GPL-3.0-only): headless M-VAVE FM-1 C core isolated into libjiant_core.a
include(${CMAKE_CURRENT_SOURCE_DIR}/jiant/jiant.cmake)

# FiMba-1 (GPL-3.0-only): modal kalimba & granular cloud isolated into libfimba_core.a
include(${CMAKE_CURRENT_SOURCE_DIR}/fimba/fimba.cmake)

# X0X (GPL-3.0-only): 909/808/303/Breakbeat groovebox isolated into libx0x_core.a
include(${CMAKE_CURRENT_SOURCE_DIR}/x0x/x0x.cmake)

# Hortator (GPL-3.0-only): 8-track drum & ACID groovebox isolated into libhortator_core.a
include(${CMAKE_CURRENT_SOURCE_DIR}/hortator/hortator.cmake)

# sloopDX (GPL-3.0-only): 3x DX7 + 16-sound FM drums isolated into libdxsloop_core.a
include(${CMAKE_CURRENT_SOURCE_DIR}/dxsloop/dxsloop.cmake)

# AMB-1 (MPL-2.0): generative ambient machine isolated into libamb_core.a
include(${CMAKE_CURRENT_SOURCE_DIR}/amb/amb.cmake)

# FMini-1 (GPL-3.0-only): Minimoog 12-voice synth isolated into libfmini_core.a
include(${CMAKE_CURRENT_SOURCE_DIR}/fmini/fmini.cmake)

# CoralFlower (GPL-3.0-only): chord & botanical FM-1 instrument isolated into libcoralflower_core.a
include(${CMAKE_CURRENT_SOURCE_DIR}/coralflower/coralflower.cmake)

# ZP-12 (GPL-3.0-only): 12-bit sampling drum machine isolated into libzp12_core.a
include(${CMAKE_CURRENT_SOURCE_DIR}/zp12/zp12.cmake)

include(${CMAKE_CURRENT_SOURCE_DIR}/tastywaves/tastywaves.cmake)
include(${CMAKE_CURRENT_SOURCE_DIR}/tessera/tessera.cmake)
include(${CMAKE_CURRENT_SOURCE_DIR}/loom/loom.cmake)
include(${CMAKE_CURRENT_SOURCE_DIR}/screw/screw.cmake)

set(SOURCES
    AudioEngine.cpp
    Oscillator.cpp
    Filter.cpp
    Envelope.cpp
    LFO.cpp
    Reverb.cpp
    Delay.cpp
    Distortion.cpp
    Chorus.cpp
    ModulationMatrix.cpp
    Sequencer.cpp
    SynthVoice.cpp
    MixerChannel.cpp
    Bus.cpp
    MasterBus.cpp
    SampleBuffer.cpp
    SamplerVoice.cpp
    SamplerInstrument.cpp
    SynthInstrument.cpp
    AudioRecorder.cpp
    TimeStretchWorker.cpp
    WavWriter.cpp
    EventQueue.cpp
    Transport.cpp
    AudioClipPlayer.cpp
    JniBridge.cpp
    midi/MidiStreamParser.cpp
    midi/NativeMidiRouter.cpp
    midi/NativeMidiInput.cpp
    felucca/FeluccaSynthHost.cpp
    felucca/FeluccaJni.cpp
    fm1/Fm1ModuleHost.cpp
    fm1/Fm1Jni.cpp
    jiant/JiantModuleHost.cpp
    jiant/JiantJni.cpp
    fimba/FimbaModuleHost.cpp
    x0x/X0xModuleHost.cpp
    hortator/HortatorModuleHost.cpp
    dxsloop/DxsloopModuleHost.cpp
    amb/AmbModuleHost.cpp
    fmini/FminiModuleHost.cpp
    coralflower/CoralflowerModuleHost.cpp
    zp12/Zp12ModuleHost.cpp
    tastywaves/TastywavesModuleHost.cpp
    tessera/TesseraModuleHost.cpp
    loom/LoomModuleHost.cpp
    screw/ScrewModuleHost.cpp
)

set(HEADERS
    AudioEngine.h
    Instrument.h
    MixerCommand.h
    MixerChannel.h
    Bus.h
    MasterBus.h
    SampleBuffer.h
    SamplerVoice.h
    SamplerInstrument.h
    SynthInstrument.h
    AudioRecorder.h
    TimeStretchWorker.h
    WavWriter.h
    ScheduledEvent.h
    EventQueue.h
    Transport.h
    ArrangementSchedule.h
    TripleBuffer.h
    AudioClipPlayer.h
    midi/MidiStreamParser.h
    midi/MidiTelemetryRing.h
    midi/NativeMidiRouter.h
    midi/NativeMidiInput.h
    Oscillator.h
    Filter.h
    Envelope.h
    LFO.h
    Reverb.h
    Delay.h
    Distortion.h
    Chorus.h
    ModulationMatrix.h
    Sequencer.h
    SynthVoice.h
    SynthEngine.h
    SynthParams.h
    felucca/SpscRing.h
    felucca/FeluccaSynthHost.h
    felucca/felucca_bank.h
    fm1/Fm1CoreOps.h
    fm1/Fm1ModuleHost.h
    jiant/JiantModuleHost.h
    jiant/jiant_bridge.h
    fimba/FimbaModuleHost.h
    fimba/fimba_bridge.h
    x0x/X0xModuleHost.h
    x0x/x0x_bridge.h
    hortator/HortatorModuleHost.h
    hortator/hortator_bridge.h
    dxsloop/DxsloopModuleHost.h
    dxsloop/dxsloop_bridge.h
    amb/AmbModuleHost.h
    amb/amb_bridge.h
    fmini/FminiModuleHost.h
    fmini/fmini_bridge.h
    coralflower/CoralflowerModuleHost.h
    coralflower/coralflower_bridge.h
    zp12/Zp12ModuleHost.h
    zp12/zp12_bridge.h
    tastywaves/TastywavesModuleHost.h
    tastywaves/tastywaves_bridge.h
    tessera/TesseraModuleHost.h
    tessera/tessera_bridge.h
    loom/LoomModuleHost.h
    loom/loom_bridge.h
    screw/ScrewModuleHost.h
    screw/screw_bridge.h
    modules/MidiEventRing.h
    modules/RateAdapter.h
    modules/SoundModuleHost.h
)

add_library(jujisynth SHARED ${SOURCES} ${HEADERS})

target_include_directories(jujisynth PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/oboe/include
    ${CMAKE_CURRENT_SOURCE_DIR}/soundtouch/include
)

target_link_libraries(jujisynth oboe soundtouch amidi felucca_44100 felucca_48000 felucca_96000 dl log)

target_compile_definitions(jujisynth PRIVATE JUJI_FM1_DYNAMIC_CORES=1)
target_compile_options(jujisynth PRIVATE -O2 -g -Wall -Wno-unused-parameter)
target_compile_features(jujisynth PRIVATE cxx_std_20)

target_compile_options(soundtouch PRIVATE -Wno-unused-parameter)
target_compile_features(soundtouch PRIVATE cxx_std_20)

function(juji_add_fm1_plugin plugin_name host_cpp core_target)
    add_library(${plugin_name} SHARED ${host_cpp})
    target_include_directories(${plugin_name} PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
    target_compile_definitions(${plugin_name} PRIVATE
        JUJI_FM1_DYNAMIC_CORES=1
        JUJI_FM1_BUILD_PLUGIN=1
    )
    target_compile_options(${plugin_name} PRIVATE
        -O2
        -g
        -fvisibility=hidden
        -Wall
        -Wno-unused-parameter
    )
    target_compile_features(${plugin_name} PRIVATE cxx_std_20)
    target_link_options(${plugin_name} PRIVATE -Wl,--exclude-libs,ALL)
    target_link_libraries(${plugin_name} PRIVATE ${core_target} m)
endfunction()

juji_add_fm1_plugin(fm1_jiant jiant/JiantModuleHost.cpp jiant_core)
juji_add_fm1_plugin(fm1_fimba fimba/FimbaModuleHost.cpp fimba_core)
juji_add_fm1_plugin(fm1_x0x x0x/X0xModuleHost.cpp x0x_core)
juji_add_fm1_plugin(fm1_hortator hortator/HortatorModuleHost.cpp hortator_core)
juji_add_fm1_plugin(fm1_dxsloop dxsloop/DxsloopModuleHost.cpp dxsloop_core)
juji_add_fm1_plugin(fm1_amb amb/AmbModuleHost.cpp amb_core)
juji_add_fm1_plugin(fm1_fmini fmini/FminiModuleHost.cpp fmini_core)
juji_add_fm1_plugin(fm1_coralflower coralflower/CoralflowerModuleHost.cpp coralflower_core)
juji_add_fm1_plugin(fm1_zp12 zp12/Zp12ModuleHost.cpp zp12_core)
juji_add_fm1_plugin(fm1_tastywaves tastywaves/TastywavesModuleHost.cpp tastywaves_core)
juji_add_fm1_plugin(fm1_tessera tessera/TesseraModuleHost.cpp tessera_core)
juji_add_fm1_plugin(fm1_loom loom/LoomModuleHost.cpp loom_core)
juji_add_fm1_plugin(fm1_screw screw/ScrewModuleHost.cpp screw_core)
