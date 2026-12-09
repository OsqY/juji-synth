#ifndef JUJIDAW_CORALFLOWER_MODULE_HOST_H
#define JUJIDAW_CORALFLOWER_MODULE_HOST_H

#include "../fm1/Fm1ModuleHost.h"

namespace jujidaw::coralflower {

class CoralflowerModuleHost final : public jujidaw::fm1::Fm1ModuleHost {
public:
    static constexpr const char* kModuleId = "coralflower";
    static constexpr int kMaxChannels = 4;
    static constexpr double kNativeSampleRate = 44100.0;

    CoralflowerModuleHost() noexcept;
};

}  // namespace jujidaw::coralflower

#endif  // JUJIDAW_CORALFLOWER_MODULE_HOST_H
