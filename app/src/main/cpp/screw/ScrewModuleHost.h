#ifndef JUJIDAW_SCREW_MODULE_HOST_H
#define JUJIDAW_SCREW_MODULE_HOST_H

#include "fm1/Fm1ModuleHost.h"

namespace jujidaw::screw {

class ScrewModuleHost final : public jujidaw::fm1::Fm1ModuleHost {
public:
    static constexpr const char* kModuleId = "screw";
    static constexpr int kMaxChannels = 1;
    static constexpr double kNativeSampleRate = 44100.0;

    ScrewModuleHost() noexcept;
};

}  // namespace jujidaw::screw

#endif  // JUJIDAW_SCREW_MODULE_HOST_H
