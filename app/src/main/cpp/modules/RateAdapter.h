#ifndef JUJIDAW_MODULES_RATE_ADAPTER_H
#define JUJIDAW_MODULES_RATE_ADAPTER_H

#include <algorithm>
#include <array>
#include <cmath>

namespace jujidaw::modules {

/**
 * Zero-allocation real-time sample-rate adapter and fixed-block pull cache.
 *
 * Bridges fixed-rate firmware renderers (e.g. JIANT at 44100 Hz) to arbitrary
 * Oboe / offline render host rates (e.g. 44100, 48000, 96000 Hz) using linear
 * interpolation when source != host and direct pass-through when matched.
 */
template <int BlockFrames = 64>
class RateAdapter {
public:
    static_assert(BlockFrames >= 1 && BlockFrames <= 1024, "BlockFrames out of bounds");

    void init(double sourceRate, double hostRate) noexcept {
        sourceRate_ = (std::isfinite(sourceRate) && sourceRate > 0.0) ? sourceRate : 44100.0;
        hostRate_ = (std::isfinite(hostRate) && hostRate > 0.0) ? hostRate : 48000.0;
        resampling_ = std::abs(sourceRate_ - hostRate_) >= 1.0;
        if (resampling_) {
            step_ = std::clamp(sourceRate_ / hostRate_, 0.01, 16.0);
        } else {
            step_ = 1.0;
        }
        reset();
    }

    void reset() noexcept {
        cache_.fill(0.0f);
        cachePos_ = BlockFrames;
        prevSample_ = 0.0f;
        currSample_ = 0.0f;
        phase_ = 1.0;
        primed_ = false;
    }

    bool isResampling() const noexcept { return resampling_; }
    double sourceRate() const noexcept { return sourceRate_; }
    double hostRate() const noexcept { return hostRate_; }

    /**
     * Pull one interpolated sample at `hostRate_`.
     * `fillSourceBlock` receives `(float* dst, int frames)` whenever the cache runs dry.
     */
    template <typename FillFn>
    float nextSample(FillFn&& fillSourceBlock) noexcept {
        if (!resampling_) {
            return pullSource(fillSourceBlock);
        }

        if (!primed_) {
            prevSample_ = pullSource(fillSourceBlock);
            currSample_ = pullSource(fillSourceBlock);
            phase_ = 0.0;
            primed_ = true;
        }

        while (phase_ >= 1.0) {
            prevSample_ = currSample_;
            currSample_ = pullSource(fillSourceBlock);
            phase_ -= 1.0;
        }

        const float frac = static_cast<float>(phase_);
        const float out = prevSample_ + (currSample_ - prevSample_) * frac;
        phase_ += step_;
        return out;
    }

private:
    template <typename FillFn>
    float pullSource(FillFn&& fillSourceBlock) noexcept {
        if (cachePos_ >= BlockFrames) {
            fillSourceBlock(cache_.data(), BlockFrames);
            cachePos_ = 0;
        }
        return cache_[cachePos_++];
    }

    std::array<float, BlockFrames> cache_{};
    int cachePos_ = BlockFrames;
    double sourceRate_ = 44100.0;
    double hostRate_ = 48000.0;
    double step_ = 1.0;
    double phase_ = 1.0;
    float prevSample_ = 0.0f;
    float currSample_ = 0.0f;
    bool resampling_ = false;
    bool primed_ = false;
};

}  // namespace jujidaw::modules

#endif  // JUJIDAW_MODULES_RATE_ADAPTER_H
