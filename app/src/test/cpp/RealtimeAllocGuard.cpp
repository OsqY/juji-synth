#include "RealtimeAllocGuard.h"

#include <cstddef>
#include <cstdlib>
#include <mutex>
#include <new>

#if defined(__SANITIZE_ADDRESS__)
#define JUJI_ASAN_ENABLED 1
#elif defined(__has_feature)
#if __has_feature(address_sanitizer)
#define JUJI_ASAN_ENABLED 1
#else
#define JUJI_ASAN_ENABLED 0
#endif
#else
#define JUJI_ASAN_ENABLED 0
#endif

namespace {

thread_local int gGuardDepth = 0;
thread_local uint64_t gAllocCount = 0;
thread_local uint64_t gAllocBytes = 0;

inline void recordAlloc(size_t size) noexcept {
    if (gGuardDepth > 0) {
        ++gAllocCount;
        gAllocBytes += static_cast<uint64_t>(size);
    }
}

#if JUJI_ASAN_ENABLED
extern "C" int __sanitizer_install_malloc_and_free_hooks(
    void (*malloc_hook)(const volatile void*, size_t),
    void (*free_hook)(const volatile void*));

void asanMallocHook(const volatile void* /*ptr*/, size_t size) {
    recordAlloc(size);
}

void asanFreeHook(const volatile void* /*ptr*/) {}

std::once_flag gInstallOnce;
void ensureHooksInstalled() {
    std::call_once(gInstallOnce, []() {
        __sanitizer_install_malloc_and_free_hooks(&asanMallocHook, &asanFreeHook);
    });
}
#else
void ensureHooksInstalled() {}
#endif

} // namespace

#if !JUJI_ASAN_ENABLED
extern "C" {
void* __real_malloc(size_t size);
void* __real_calloc(size_t nmemb, size_t size);
void* __real_realloc(void* ptr, size_t size);

void* __wrap_malloc(size_t size) {
    recordAlloc(size);
    return __real_malloc(size);
}

void* __wrap_calloc(size_t nmemb, size_t size) {
    recordAlloc(nmemb * size);
    return __real_calloc(nmemb, size);
}

void* __wrap_realloc(void* ptr, size_t size) {
    recordAlloc(size);
    return __real_realloc(ptr, size);
}
}

void* operator new(size_t size) {
    void* p = std::malloc(size == 0 ? 1 : size);
    if (!p) throw std::bad_alloc();
    return p;
}

void* operator new[](size_t size) {
    return ::operator new(size);
}

void* operator new(size_t size, const std::nothrow_t&) noexcept {
    return std::malloc(size == 0 ? 1 : size);
}

void* operator new[](size_t size, const std::nothrow_t&) noexcept {
    return std::malloc(size == 0 ? 1 : size);
}

void operator delete(void* ptr) noexcept {
    std::free(ptr);
}

void operator delete[](void* ptr) noexcept {
    std::free(ptr);
}

void operator delete(void* ptr, size_t) noexcept {
    std::free(ptr);
}

void operator delete[](void* ptr, size_t) noexcept {
    std::free(ptr);
}
#endif // !JUJI_ASAN_ENABLED

namespace jujidaw::test {

RealtimeAllocGuard::RealtimeAllocGuard() noexcept {
    ensureHooksInstalled();
    startCount_ = gAllocCount;
    startBytes_ = gAllocBytes;
    ++gGuardDepth;
}

RealtimeAllocGuard::~RealtimeAllocGuard() noexcept {
    if (gGuardDepth > 0) {
        --gGuardDepth;
    }
}

uint64_t RealtimeAllocGuard::allocCount() const noexcept {
    return gAllocCount - startCount_;
}

uint64_t RealtimeAllocGuard::allocBytes() const noexcept {
    return gAllocBytes - startBytes_;
}

void RealtimeAllocGuard::resetCount() noexcept {
    startCount_ = gAllocCount;
    startBytes_ = gAllocBytes;
}

} // namespace jujidaw::test
