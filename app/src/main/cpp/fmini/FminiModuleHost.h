#ifndef JUJIDAW_FMINI_MODULE_HOST_H
#define JUJIDAW_FMINI_MODULE_HOST_H

#include "../fm1/Fm1ModuleHost.h"

namespace jujidaw::fmini {

class FminiModuleHost final : public jujidaw::fm1::Fm1ModuleHost {
public:
    static constexpr const char* kModuleId = "fmini";
    static constexpr int kMaxChannels = 1;
    static constexpr double kNativeSampleRate = 44100.0;

    FminiModuleHost() noexcept;
};

}  // namespace jujidaw::fmini

#endif  // JUJIDAW_FMINI_MODULE_HOST_H
