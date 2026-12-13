#ifndef JUJIDAW_TRIPLE_BUFFER_H
#define JUJIDAW_TRIPLE_BUFFER_H

#include <array>
#include <atomic>
#include <cstdint>

namespace jujidaw {

/**
 * Wait-free 3-slot triple buffer for single-writer (or externally mutex-serialized writer)
 * to single-reader (audio/MIDI thread) snapshot handoff without locks or allocations.
 */
template <typename T>
class TripleBuffer {
public:
    TripleBuffer() = default;

    /** Writer: acquire the current back-buffer slot to populate. */
    T& acquireWriteBuffer() {
        return slots_[writeIdx_];
    }

    /** Writer: publish the populated back-buffer slot atomically. */
    void publishWriteBuffer() {
        const uint8_t prev = sharedIdx_.exchange(
            static_cast<uint8_t>(writeIdx_ | kDirtyBit),
            std::memory_order_acq_rel);
        writeIdx_ = static_cast<int>(prev & kIndexMask);
    }

    /** Reader: swap in the latest published slot if dirty. Returns true if swapped. */
    bool swapReadBufferIfDirty() {
        const uint8_t shared = sharedIdx_.load(std::memory_order_acquire);
        if ((shared & kDirtyBit) == 0u) {
            return false;
        }
        const uint8_t prev = sharedIdx_.exchange(
            static_cast<uint8_t>(readIdx_),
            std::memory_order_acq_rel);
        readIdx_ = static_cast<int>(prev & kIndexMask);
        return true;
    }

    /** Reader: access the current active read slot. */
    const T& readBuffer() const {
        return slots_[readIdx_];
    }

private:
    static constexpr uint8_t kDirtyBit = 0x80u;
    static constexpr uint8_t kIndexMask = 0x03u;

    std::array<T, 3> slots_{};
    int writeIdx_ = 0;
    int readIdx_ = 1;
    std::atomic<uint8_t> sharedIdx_{2};
};

} // namespace jujidaw

#endif // JUJIDAW_TRIPLE_BUFFER_H
