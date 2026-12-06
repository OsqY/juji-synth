#ifndef JUJIDAW_HORTATOR_MODULE_HOST_H
#define JUJIDAW_HORTATOR_MODULE_HOST_H

#include "../fm1/Fm1ModuleHost.h"

namespace jujidaw::hortator {

class HortatorModuleHost final : public jujidaw::fm1::Fm1ModuleHost {
public:
    static constexpr const char* kModuleId = "hortator";
    static constexpr int kMaxChannels = 8;
    static constexpr double kNativeSampleRate = 44100.0;

    HortatorModuleHost() noexcept;
};

}  // namespace jujidaw::hortator

#endif  // JUJIDAW_HORTATOR_MODULE_HOST_H
