#ifndef JUJIDAW_AMB_MODULE_HOST_H
#define JUJIDAW_AMB_MODULE_HOST_H

#include "../fm1/Fm1ModuleHost.h"

namespace jujidaw::amb {

class AmbModuleHost final : public jujidaw::fm1::Fm1ModuleHost {
public:
    static constexpr const char* kModuleId = "amb";
    static constexpr int kMaxChannels = 1;
    static constexpr double kNativeSampleRate = 44100.0;

    AmbModuleHost() noexcept;
};

}  // namespace jujidaw::amb

#endif  // JUJIDAW_AMB_MODULE_HOST_H
