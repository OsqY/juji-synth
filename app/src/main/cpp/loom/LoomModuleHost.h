#ifndef JUJIDAW_LOOM_MODULE_HOST_H
#define JUJIDAW_LOOM_MODULE_HOST_H

#include "../fm1/Fm1ModuleHost.h"

namespace jujidaw::loom {

class LoomModuleHost final : public jujidaw::fm1::Fm1ModuleHost {
public:
    static constexpr const char* kModuleId = "loom";
    static constexpr int kMaxChannels = 8;
    static constexpr double kNativeSampleRate = 44100.0;

    LoomModuleHost() noexcept;
    ~LoomModuleHost() override = default;
};

}  // namespace jujidaw::loom

#endif  // JUJIDAW_LOOM_MODULE_HOST_H
