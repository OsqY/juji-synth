#ifndef JUJIDAW_TEST_REALTIME_ALLOC_GUARD_H
#define JUJIDAW_TEST_REALTIME_ALLOC_GUARD_H

#include <cstdint>

namespace jujidaw::test {

/**
 * Thread-local RAII guard that counts heap allocations on the current thread.
 * - Under ASan (-DFELUCCA_SANITIZE=ON): uses __sanitizer_install_malloc_and_free_hooks.
 * - Under non-ASan (-DFELUCCA_SANITIZE=OFF): uses global operator new/new[] + --wrap=malloc/calloc/realloc.
 */
class RealtimeAllocGuard {
public:
    RealtimeAllocGuard() noexcept;
    ~RealtimeAllocGuard() noexcept;

    RealtimeAllocGuard(const RealtimeAllocGuard&) = delete;
    RealtimeAllocGuard& operator=(const RealtimeAllocGuard&) = delete;

    uint64_t allocCount() const noexcept;
    uint64_t allocBytes() const noexcept;
    void resetCount() noexcept;

private:
    uint64_t startCount_ = 0;
    uint64_t startBytes_ = 0;
};

} // namespace jujidaw::test

#endif // JUJIDAW_TEST_REALTIME_ALLOC_GUARD_H
