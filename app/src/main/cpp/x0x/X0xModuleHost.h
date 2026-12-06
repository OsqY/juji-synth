#ifndef JUJIDAW_X0X_MODULE_HOST_H
#define JUJIDAW_X0X_MODULE_HOST_H

#include "../fm1/Fm1ModuleHost.h"

namespace jujidaw::x0x {

/**
 * Lock-free C++20 SoundModuleHost wrapping the vendored X0X groovebox core
 * (909 drums, 808 drums, 303 A, 303 B, Breakbeat slicer).
 * Uses lazy boot (`eagerBootOnInit = false`) so unattached projects keep X0X at 0% idle CPU.
 */
class X0xModuleHost final : public jujidaw::fm1::Fm1ModuleHost {
public:
    static constexpr const char* kModuleId = "x0x";
    static constexpr int kMaxChannels = 5;
    static constexpr double kNativeSampleRate = 44100.0;

    X0xModuleHost() noexcept;
    ~X0xModuleHost() override = default;
};

}  // namespace jujidaw::x0x

#endif  // JUJIDAW_X0X_MODULE_HOST_H
