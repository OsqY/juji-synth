#ifndef JUJIDAW_JIANT_MODULE_HOST_H
#define JUJIDAW_JIANT_MODULE_HOST_H

#include "../fm1/Fm1ModuleHost.h"

namespace jujidaw::jiant {

/**
 * SoundModuleHost wrapping JIANT's C firmware core on top of the shared
 * lock-free [jujidaw::fm1::Fm1ModuleHost] platform.
 */
class JiantModuleHost final : public jujidaw::fm1::Fm1ModuleHost {
public:
    static constexpr int kMaxChannels = 6;
    static constexpr double kNativeSampleRate = 44100.0;

    JiantModuleHost() noexcept;
    ~JiantModuleHost() override = default;

    JiantModuleHost(const JiantModuleHost&) = delete;
    JiantModuleHost& operator=(const JiantModuleHost&) = delete;
};

}  // namespace jujidaw::jiant

#endif  // JUJIDAW_JIANT_MODULE_HOST_H
