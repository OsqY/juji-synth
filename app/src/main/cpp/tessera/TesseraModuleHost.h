#ifndef JUJIDAW_TESSERA_MODULE_HOST_H
#define JUJIDAW_TESSERA_MODULE_HOST_H

#include "fm1/Fm1ModuleHost.h"

namespace jujidaw::tessera {

class TesseraModuleHost final : public jujidaw::fm1::Fm1ModuleHost {
public:
    static constexpr const char* kModuleId = "tessera";
    static constexpr int kMaxChannels = 4;
    static constexpr double kNativeSampleRate = 44100.0;

    TesseraModuleHost() noexcept;
};

}  // namespace jujidaw::tessera

#endif  // JUJIDAW_TESSERA_MODULE_HOST_H
