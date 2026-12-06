#ifndef JUJIDAW_FIMBA_MODULE_HOST_H
#define JUJIDAW_FIMBA_MODULE_HOST_H

#include "../fm1/Fm1ModuleHost.h"

namespace jujidaw::fimba {

/**
 * Lock-free C++20 SoundModuleHost wrapping the vendored FiMba-1 firmware core.
 * Uses lazy boot (`eagerBootOnInit = false`) so unattached projects keep FiMba-1 at 0% idle CPU.
 */
class FimbaModuleHost final : public jujidaw::fm1::Fm1ModuleHost {
public:
    static constexpr const char* kModuleId = "fimba";
    static constexpr int kMaxChannels = 1;
    static constexpr double kNativeSampleRate = 44100.0;

    FimbaModuleHost() noexcept;
    ~FimbaModuleHost() override = default;
};

}  // namespace jujidaw::fimba

#endif  // JUJIDAW_FIMBA_MODULE_HOST_H
