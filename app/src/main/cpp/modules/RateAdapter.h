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
 * Oboe / offline render host rates (e.g. 44100, 48000, 96000 Hz) using Catmull-Rom cubic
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
        cacheL_.fill(0.0f);
        cacheR_.fill(0.0f);
        cachePos_ = BlockFrames;
        s0L_ = 0.0f;
        s1L_ = 0.0f;
        s2L_ = 0.0f;
        s3L_ = 0.0f;
        s0R_ = 0.0f;
        s1R_ = 0.0f;
        s2R_ = 0.0f;
        s3R_ = 0.0f;
        phase_ = 1.0;
        primed_ = false;
    }

    bool isResampling() const noexcept { return resampling_; }
    double sourceRate() const noexcept { return sourceRate_; }
    double hostRate() const noexcept { return hostRate_; }

    /**
     * Pull one cubic-interpolated stereo frame `(outL, outR)` at `hostRate_`.
     * `fillStereoBlock` receives `(float* dstL, float* dstR, int frames)` whenever the cache runs dry.
     */
    template <typename FillStereoFn>
    void nextStereoSample(FillStereoFn&& fillStereoBlock, float& outL, float& outR) noexcept {
        if (!resampling_) {
            pullStereoSource(fillStereoBlock, outL, outR);
            return;
        }

        if (!primed_) {
            s0L_ = 0.0f;
            s0R_ = 0.0f;
            pullStereoSource(fillStereoBlock, s1L_, s1R_);
            pullStereoSource(fillStereoBlock, s2L_, s2R_);
            pullStereoSource(fillStereoBlock, s3L_, s3R_);
            phase_ = 0.0;
            primed_ = true;
        }

        while (phase_ >= 1.0) {
            s0L_ = s1L_;
            s1L_ = s2L_;
            s2L_ = s3L_;
            s0R_ = s1R_;
            s1R_ = s2R_;
            s2R_ = s3R_;
            pullStereoSource(fillStereoBlock, s3L_, s3R_);
            phase_ -= 1.0;
        }

        const float t = static_cast<float>(phase_);
        outL = catmullRom(s0L_, s1L_, s2L_, s3L_, t);
        outR = catmullRom(s0R_, s1R_, s2R_, s3R_, t);
        phase_ += step_;
    }

    /**
     * Pull one cubic-interpolated mono sample at `hostRate_`.
     * `fillSourceBlock` receives `(float* dst, int frames)` whenever the cache runs dry.
     */
    template <typename FillFn>
    float nextSample(FillFn&& fillSourceBlock) noexcept {
        float l = 0.0f;
        float r = 0.0f;
        nextStereoSample(
            [&](float* dstL, float* dstR, int frames) {
                fillSourceBlock(dstL, frames);
                for (int i = 0; i < frames; ++i) {
                    dstR[i] = dstL[i];
                }
            },
            l,
            r);
        return l;
    }

private:
    static inline float catmullRom(float s0, float s1, float s2, float s3, float t) noexcept {
        const float a0 = -0.5f * s0 + 1.5f * s1 - 1.5f * s2 + 0.5f * s3;
        const float a1 = s0 - 2.5f * s1 + 2.0f * s2 - 0.5f * s3;
        const float a2 = -0.5f * s0 + 0.5f * s2;
        return ((a0 * t + a1) * t + a2) * t + s1;
    }

    template <typename FillStereoFn>
    void pullStereoSource(FillStereoFn&& fillStereoBlock, float& outL, float& outR) noexcept {
        if (cachePos_ >= BlockFrames) {
            fillStereoBlock(cacheL_.data(), cacheR_.data(), BlockFrames);
            cachePos_ = 0;
        }
        outL = cacheL_[cachePos_];
        outR = cacheR_[cachePos_];
        ++cachePos_;
    }

    std::array<float, BlockFrames> cacheL_{};
    std::array<float, BlockFrames> cacheR_{};
    int cachePos_ = BlockFrames;
    double sourceRate_ = 44100.0;
    double hostRate_ = 48000.0;
    double step_ = 1.0;
    double phase_ = 1.0;
    float s0L_ = 0.0f;
    float s1L_ = 0.0f;
    float s2L_ = 0.0f;
    float s3L_ = 0.0f;
    float s0R_ = 0.0f;
    float s1R_ = 0.0f;
    float s2R_ = 0.0f;
    float s3R_ = 0.0f;
    bool resampling_ = false;
    bool primed_ = false;
};

/**
 * Shared-clock multi-bus stereo sample-rate adapter with fixed storage.
 *
 * Steps the underlying multi-bus renderer once per `BlockFrames` source block
 * and interpolates only the master (if `needMaster`) and buses whose bit is set
 * in `activeBusMask`, sharing one Catmull-Rom phase across all outputs.
 */
template <int BlockFrames = 64, int MaxBuses = 8>
class MultiBusRateAdapter {
public:
    static_assert(BlockFrames >= 1 && BlockFrames <= 1024, "BlockFrames out of bounds");
    static_assert(MaxBuses >= 1 && MaxBuses <= 32, "MaxBuses out of bounds");

    MultiBusRateAdapter() noexcept {
        for (int b = 0; b < MaxBuses; ++b) {
            busPtrL_[b] = busCacheL_[b].data();
            busPtrR_[b] = busCacheR_[b].data();
        }
    }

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
        masterCacheL_.fill(0.0f);
        masterCacheR_.fill(0.0f);
        masterHistL_.fill(0.0f);
        masterHistR_.fill(0.0f);
        for (int b = 0; b < MaxBuses; ++b) {
            busCacheL_[b].fill(0.0f);
            busCacheR_[b].fill(0.0f);
            busHistL_[b].fill(0.0f);
            busHistR_[b].fill(0.0f);
        }
        cachePos_ = BlockFrames;
        phase_ = 1.0;
        primed_ = false;
    }

    bool isResampling() const noexcept { return resampling_; }

    /**
     * Pull one cubic-interpolated stereo frame for master + active buses.
     * `fillFn` receives `(float* masterL, float* masterR, float* const* busL, float* const* busR, int busCount, int frames)`.
     */
    template <typename FillFn>
    void nextMultiBusFrame(
            FillFn&& fillFn,
            int busCount,
            uint32_t activeBusMask,
            bool needMaster,
            float& outMasterL,
            float& outMasterR,
            float* outBusL,
            float* outBusR) noexcept {
        const int clampedBuses = std::clamp(busCount, 1, MaxBuses);

        if (!resampling_) {
            ensureSourceBlock(fillFn, clampedBuses);
            const int idx = cachePos_++;
            outMasterL = needMaster ? masterCacheL_[idx] : 0.0f;
            outMasterR = needMaster ? masterCacheR_[idx] : 0.0f;
            for (int b = 0; b < clampedBuses; ++b) {
                if ((activeBusMask & (1u << b)) != 0u) {
                    outBusL[b] = busCacheL_[b][idx];
                    outBusR[b] = busCacheR_[b][idx];
                } else {
                    outBusL[b] = 0.0f;
                    outBusR[b] = 0.0f;
                }
            }
            return;
        }

        if (!primed_) {
            masterHistL_[0] = 0.0f;
            masterHistR_[0] = 0.0f;
            for (int b = 0; b < clampedBuses; ++b) {
                busHistL_[b][0] = 0.0f;
                busHistR_[b][0] = 0.0f;
            }
            for (int slot = 1; slot <= 3; ++slot) {
                pullSourceFrameToHistory(fillFn, clampedBuses, slot);
            }
            phase_ = 0.0;
            primed_ = true;
        }

        while (phase_ >= 1.0) {
            shiftHistories(clampedBuses);
            pullSourceFrameToHistory(fillFn, clampedBuses, 3);
            phase_ -= 1.0;
        }

        const float t = static_cast<float>(phase_);
        if (needMaster) {
            outMasterL = catmullRom(masterHistL_[0], masterHistL_[1], masterHistL_[2], masterHistL_[3], t);
            outMasterR = catmullRom(masterHistR_[0], masterHistR_[1], masterHistR_[2], masterHistR_[3], t);
        } else {
            outMasterL = 0.0f;
            outMasterR = 0.0f;
        }

        for (int b = 0; b < clampedBuses; ++b) {
            if ((activeBusMask & (1u << b)) != 0u) {
                outBusL[b] = catmullRom(busHistL_[b][0], busHistL_[b][1], busHistL_[b][2], busHistL_[b][3], t);
                outBusR[b] = catmullRom(busHistR_[b][0], busHistR_[b][1], busHistR_[b][2], busHistR_[b][3], t);
            } else {
                outBusL[b] = 0.0f;
                outBusR[b] = 0.0f;
            }
        }
        phase_ += step_;
    }

private:
    static inline float catmullRom(float s0, float s1, float s2, float s3, float t) noexcept {
        const float a0 = -0.5f * s0 + 1.5f * s1 - 1.5f * s2 + 0.5f * s3;
        const float a1 = s0 - 2.5f * s1 + 2.0f * s2 - 0.5f * s3;
        const float a2 = -0.5f * s0 + 0.5f * s2;
        return ((a0 * t + a1) * t + a2) * t + s1;
    }

    template <typename FillFn>
    void ensureSourceBlock(FillFn&& fillFn, int clampedBuses) noexcept {
        if (cachePos_ >= BlockFrames) {
            fillFn(masterCacheL_.data(), masterCacheR_.data(), busPtrL_.data(), busPtrR_.data(), clampedBuses, BlockFrames);
            cachePos_ = 0;
        }
    }

    template <typename FillFn>
    void pullSourceFrameToHistory(FillFn&& fillFn, int clampedBuses, int slot) noexcept {
        ensureSourceBlock(fillFn, clampedBuses);
        const int idx = cachePos_++;
        masterHistL_[slot] = masterCacheL_[idx];
        masterHistR_[slot] = masterCacheR_[idx];
        for (int b = 0; b < clampedBuses; ++b) {
            busHistL_[b][slot] = busCacheL_[b][idx];
            busHistR_[b][slot] = busCacheR_[b][idx];
        }
    }

    void shiftHistories(int clampedBuses) noexcept {
        masterHistL_[0] = masterHistL_[1];
        masterHistL_[1] = masterHistL_[2];
        masterHistL_[2] = masterHistL_[3];
        masterHistR_[0] = masterHistR_[1];
        masterHistR_[1] = masterHistR_[2];
        masterHistR_[2] = masterHistR_[3];
        for (int b = 0; b < clampedBuses; ++b) {
            busHistL_[b][0] = busHistL_[b][1];
            busHistL_[b][1] = busHistL_[b][2];
            busHistL_[b][2] = busHistL_[b][3];
            busHistR_[b][0] = busHistR_[b][1];
            busHistR_[b][1] = busHistR_[b][2];
            busHistR_[b][2] = busHistR_[b][3];
        }
    }

    std::array<float, BlockFrames> masterCacheL_{};
    std::array<float, BlockFrames> masterCacheR_{};
    std::array<std::array<float, BlockFrames>, MaxBuses> busCacheL_{};
    std::array<std::array<float, BlockFrames>, MaxBuses> busCacheR_{};
    std::array<float*, MaxBuses> busPtrL_{};
    std::array<float*, MaxBuses> busPtrR_{};

    std::array<float, 4> masterHistL_{};
    std::array<float, 4> masterHistR_{};
    std::array<std::array<float, 4>, MaxBuses> busHistL_{};
    std::array<std::array<float, 4>, MaxBuses> busHistR_{};

    int cachePos_ = BlockFrames;
    double sourceRate_ = 44100.0;
    double hostRate_ = 48000.0;
    double step_ = 1.0;
    double phase_ = 1.0;
    bool resampling_ = false;
    bool primed_ = false;
};

}  // namespace jujidaw::modules

#endif  // JUJIDAW_MODULES_RATE_ADAPTER_H
