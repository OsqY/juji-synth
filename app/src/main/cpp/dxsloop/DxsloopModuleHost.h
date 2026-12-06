#ifndef JUJIDAW_DXSLOOP_MODULE_HOST_H
#define JUJIDAW_DXSLOOP_MODULE_HOST_H

#include "../fm1/Fm1ModuleHost.h"

namespace jujidaw::dxsloop {

class DxsloopModuleHost final : public jujidaw::fm1::Fm1ModuleHost {
public:
    static constexpr const char* kModuleId = "dxsloop";
    static constexpr int kMaxChannels = 4;
    static constexpr double kNativeSampleRate = 44100.0;

    DxsloopModuleHost() noexcept;
};

}  // namespace jujidaw::dxsloop

#endif  // JUJIDAW_DXSLOOP_MODULE_HOST_H
