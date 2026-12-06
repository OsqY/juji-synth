#ifndef JUJIDAW_FELUCCA_SPSC_RING_H
#define JUJIDAW_FELUCCA_SPSC_RING_H

#include <array>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <type_traits>

namespace jujidaw::felucca {

/**
 * Lock-free bounded single-producer, single-consumer ring buffer.
 *
 * Capacity must be a power of two >= 2; usable capacity is (Capacity - 1).
 * Never allocates, locks, or logs. Safe for real-time audio callback consumption.
 */
template <typename T, std::size_t Capacity>
    requires (Capacity >= 2 && (Capacity & (Capacity - 1u)) == 0 && std::is_trivially_copyable_v<T>)
class SpscRing {
public:
    SpscRing() noexcept = default;
    SpscRing(const SpscRing&) = delete;
    SpscRing& operator=(const SpscRing&) = delete;

    bool push(const T& item) noexcept {
        const std::size_t head = head_.load(std::memory_order_relaxed);
        const std::size_t next = (head + 1u) & kMask;
        if (next == tail_.load(std::memory_order_acquire)) {
            dropped_.fetch_add(1u, std::memory_order_relaxed);
            return false;
        }
        buffer_[head] = item;
        head_.store(next, std::memory_order_release);
        return true;
    }

    bool pop(T& out) noexcept {
        const std::size_t tail = tail_.load(std::memory_order_relaxed);
        if (tail == head_.load(std::memory_order_acquire)) {
            return false;
        }
        out = buffer_[tail];
        tail_.store((tail + 1u) & kMask, std::memory_order_release);
        return true;
    }

    bool empty() const noexcept {
        return head_.load(std::memory_order_acquire) == tail_.load(std::memory_order_acquire);
    }

    uint64_t droppedCount() const noexcept {
        return dropped_.load(std::memory_order_relaxed);
    }

private:
    static constexpr std::size_t kMask = Capacity - 1u;

    alignas(64) std::atomic<std::size_t> head_{0};
    alignas(64) std::atomic<std::size_t> tail_{0};
    std::atomic<uint64_t> dropped_{0};
    std::array<T, Capacity> buffer_{};
};

}  // namespace jujidaw::felucca

#endif  // JUJIDAW_FELUCCA_SPSC_RING_H
