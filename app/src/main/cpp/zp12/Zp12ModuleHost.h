#ifndef JUJIDAW_ZP12_MODULE_HOST_H
#define JUJIDAW_ZP12_MODULE_HOST_H

#include "../fm1/Fm1ModuleHost.h"

namespace jujidaw::zp12 {

/** ZP-12 (zvenson/zp12, GPL-3.0-only): 12-bit sampling drum machine for the M-VAVE FM-1. */
class Zp12ModuleHost : public jujidaw::fm1::Fm1ModuleHost {
public:
    static constexpr const char* kModuleId = "zp12";
    static constexpr int kMaxChannels = 1;
    static constexpr double kNativeSampleRate = 44100.0;

    Zp12ModuleHost() noexcept;
};

}  // namespace jujidaw::zp12

#endif  // JUJIDAW_ZP12_MODULE_HOST_H
