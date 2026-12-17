#ifndef JUJIDAW_TASTYWAVES_MODULE_HOST_H
#define JUJIDAW_TASTYWAVES_MODULE_HOST_H

#include "fm1/Fm1ModuleHost.h"

namespace jujidaw::tastywaves {

class TastywavesModuleHost final : public jujidaw::fm1::Fm1ModuleHost {
public:
    static constexpr const char* kModuleId = "tastywaves";
    static constexpr int kMaxChannels = 1;
    static constexpr double kNativeSampleRate = 44100.0;

    TastywavesModuleHost() noexcept;
};

}  // namespace jujidaw::tastywaves

#endif  // JUJIDAW_TASTYWAVES_MODULE_HOST_H
