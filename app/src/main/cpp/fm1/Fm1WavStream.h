#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <string>
#include <vector>

namespace jujidaw::fm1 {

inline uint16_t readWavLe16(const uint8_t* p) noexcept {
    return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8);
}

inline uint32_t readWavLe32(const uint8_t* p) noexcept {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[3]) << 24);
}

inline float decodeWavSample(const uint8_t* p, uint16_t audioFormat, uint16_t bitsPerSample) noexcept {
    if (audioFormat == 3u && bitsPerSample == 32u) {
        float f = 0.0f;
        std::memcpy(&f, p, sizeof(f));
        return std::isfinite(f) ? std::clamp(f, -1.0f, 1.0f) : 0.0f;
    }
    if (audioFormat == 1u) {
        if (bitsPerSample == 16u) {
            const int16_t s = static_cast<int16_t>(readWavLe16(p));
            return static_cast<float>(s) / 32768.0f;
        }
        if (bitsPerSample == 8u) {
            return (static_cast<float>(p[0]) - 128.0f) / 128.0f;
        }
        if (bitsPerSample == 24u) {
            int32_t s = static_cast<int32_t>(p[0]) |
                        (static_cast<int32_t>(p[1]) << 8) |
                        (static_cast<int32_t>(p[2]) << 16);
            if ((s & 0x800000) != 0) s |= ~0xFFFFFF;
            return static_cast<float>(s) / 8388608.0f;
        }
        if (bitsPerSample == 32u) {
            const int32_t s = static_cast<int32_t>(readWavLe32(p));
            return static_cast<float>(static_cast<double>(s) / 2147483648.0);
        }
    }
    return 0.0f;
}

inline bool streamWavToMono22050(
    const std::string& path,
    std::vector<int16_t>& outMono,
    size_t maxOutFrames = 10584000u) {
    if (maxOutFrames == 0u) return false;
    std::ifstream in(path, std::ios::binary);
    if (!in.is_open()) return false;

    in.seekg(0, std::ios::end);
    const std::streampos endPos = in.tellg();
    if (endPos < 12) return false;
    const uint64_t fileSize = static_cast<uint64_t>(endPos);
    in.seekg(0, std::ios::beg);

    uint8_t riff[12]{};
    if (!in.read(reinterpret_cast<char*>(riff), sizeof(riff))) return false;
    const bool isRf64 = (std::memcmp(riff, "RF64", 4) == 0);
    if ((!isRf64 && std::memcmp(riff, "RIFF", 4) != 0) || std::memcmp(riff + 8, "WAVE", 4) != 0) {
        return false;
    }

    static constexpr uint8_t kGuidPcm[16] = {
        0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x10, 0x00,
        0x80, 0x00, 0x00, 0xAA, 0x00, 0x38, 0x9B, 0x71
    };
    static constexpr uint8_t kGuidIeeeFloat[16] = {
        0x03, 0x00, 0x00, 0x00, 0x00, 0x00, 0x10, 0x00,
        0x80, 0x00, 0x00, 0xAA, 0x00, 0x38, 0x9B, 0x71
    };

    uint16_t audioFormat = 0u;
    uint16_t channels = 0u;
    uint32_t sampleRate = 0u;
    uint16_t bitsPerSample = 0u;
    uint16_t blockAlign = 0u;
    bool haveFmt = false;
    bool haveData = false;
    bool haveRf64DataSize = false;
    uint64_t rf64DataSize = 0u;
    uint64_t dataBytes = 0u;
    uint64_t dataPosU64 = 0u;

    while (in.good() && !haveData) {
        uint8_t hdr[8]{};
        if (!in.read(reinterpret_cast<char*>(hdr), sizeof(hdr))) break;
        const std::streampos payloadStreamPos = in.tellg();
        if (payloadStreamPos < 0) return false;
        const uint64_t payloadPos = static_cast<uint64_t>(payloadStreamPos);
        const uint32_t chunkSize = readWavLe32(hdr + 4);
        const uint64_t paddedSize = static_cast<uint64_t>(chunkSize) + (chunkSize & 1u);

        if (isRf64 && std::memcmp(hdr, "ds64", 4) == 0) {
            if (chunkSize < 24u || payloadPos > fileSize || chunkSize > fileSize - payloadPos) {
                return false;
            }
            uint8_t ds[24]{};
            if (!in.read(reinterpret_cast<char*>(ds), sizeof(ds))) return false;
            rf64DataSize = static_cast<uint64_t>(readWavLe32(ds + 8)) |
                           (static_cast<uint64_t>(readWavLe32(ds + 12)) << 32);
            haveRf64DataSize = true;
            if (paddedSize > 24u) {
                const uint64_t extra = paddedSize - 24u;
                if (extra > fileSize - (payloadPos + 24u)) return false;
                in.seekg(static_cast<std::streamoff>(extra), std::ios::cur);
            }
        } else if (std::memcmp(hdr, "fmt ", 4) == 0) {
            if (chunkSize < 16u || payloadPos > fileSize || chunkSize > fileSize - payloadPos) {
                return false;
            }
            uint8_t fmt[16]{};
            if (!in.read(reinterpret_cast<char*>(fmt), sizeof(fmt))) return false;
            audioFormat = readWavLe16(fmt);
            channels = readWavLe16(fmt + 2);
            sampleRate = readWavLe32(fmt + 4);
            blockAlign = readWavLe16(fmt + 12);
            bitsPerSample = readWavLe16(fmt + 14);
            uint64_t consumed = 16u;
            if (audioFormat == 0xFFFEu) {
                if (chunkSize < 40u || 40u > fileSize - payloadPos) {
                    return false;
                }
                uint8_t ext[24]{};
                if (!in.read(reinterpret_cast<char*>(ext), sizeof(ext))) return false;
                consumed = 40u;
                if (std::memcmp(ext + 8, kGuidPcm, 16) == 0) {
                    audioFormat = 1u;
                } else if (std::memcmp(ext + 8, kGuidIeeeFloat, 16) == 0) {
                    audioFormat = 3u;
                } else {
                    return false;
                }
            }
            if (paddedSize > consumed) {
                const uint64_t extra = paddedSize - consumed;
                if (extra > fileSize - (payloadPos + consumed)) return false;
                in.seekg(static_cast<std::streamoff>(extra), std::ios::cur);
            }
            haveFmt = true;
        } else if (std::memcmp(hdr, "data", 4) == 0) {
            if (payloadPos > fileSize) return false;
            dataPosU64 = payloadPos;
            const uint64_t rawDataSize = (isRf64 && chunkSize == 0xFFFFFFFFu && haveRf64DataSize)
                ? rf64DataSize
                : static_cast<uint64_t>(chunkSize);
            dataBytes = std::min<uint64_t>(rawDataSize, fileSize - dataPosU64);
            haveData = true;
        } else {
            if (payloadPos > fileSize || paddedSize > fileSize - payloadPos) {
                return false;
            }
            in.seekg(static_cast<std::streamoff>(paddedSize), std::ios::cur);
        }
    }

    if (!haveFmt || !haveData || channels == 0u || channels > 8u || sampleRate == 0u) {
        return false;
    }
    if (!((audioFormat == 1u && (bitsPerSample == 8u || bitsPerSample == 16u ||
                                 bitsPerSample == 24u || bitsPerSample == 32u)) ||
          (audioFormat == 3u && bitsPerSample == 32u))) {
        return false;
    }
    const uint32_t bytesPerSample = bitsPerSample / 8u;
    const uint32_t minFrameStride = static_cast<uint32_t>(channels) * bytesPerSample;
    const uint32_t frameStride = (blockAlign >= minFrameStride) ? blockAlign : minFrameStride;
    if (frameStride == 0u || frameStride > 64u) return false;

    const uint64_t totalFrames = dataBytes / frameStride;
    if (totalFrames == 0u) return false;

    constexpr uint32_t kTargetSr = 22050u;
    const uint32_t safeSr = std::clamp(sampleRate, 8000u, 192000u);
    const double ratio = static_cast<double>(safeSr) / static_cast<double>(kTargetSr);
    const size_t estOutFrames = std::min(
        maxOutFrames,
        std::max<size_t>(1u, static_cast<size_t>(static_cast<double>(totalFrames) / ratio)));

    outMono.clear();
    outMono.reserve(estOutFrames);

    in.seekg(static_cast<std::streamoff>(dataPosU64), std::ios::beg);
    constexpr size_t kChunkFrames = 4096u;
    std::vector<uint8_t> rawBuf(kChunkFrames * frameStride);
    std::vector<float> chunkMono;
    chunkMono.reserve(kChunkFrames);

    uint64_t srcBase = 0u;
    double srcPos = 0.0;
    float prevTail = 0.0f;
    bool hasPrevTail = false;

    while (srcBase < totalFrames && outMono.size() < maxOutFrames) {
        const size_t toRead = static_cast<size_t>(
            std::min<uint64_t>(kChunkFrames, totalFrames - srcBase));
        const std::streamsize wantBytes = static_cast<std::streamsize>(toRead * frameStride);
        in.read(reinterpret_cast<char*>(rawBuf.data()), wantBytes);
        const size_t gotFrames = static_cast<size_t>(in.gcount()) / frameStride;
        if (gotFrames == 0u) break;

        chunkMono.resize(gotFrames);
        const float invCh = 1.0f / static_cast<float>(channels);
        for (size_t f = 0u; f < gotFrames; ++f) {
            const uint8_t* framePtr = rawBuf.data() + f * frameStride;
            float acc = 0.0f;
            for (uint16_t c = 0u; c < channels; ++c) {
                acc += decodeWavSample(framePtr + c * bytesPerSample, audioFormat, bitsPerSample);
            }
            chunkMono[f] = std::clamp(acc * invCh, -1.0f, 1.0f);
        }

        const bool isFinalChunk = (srcBase + gotFrames >= totalFrames) || (gotFrames < toRead);
        const double chunkEnd = isFinalChunk
            ? static_cast<double>(srcBase + gotFrames)
            : static_cast<double>(srcBase + gotFrames - 1u);
        while (srcPos < chunkEnd && outMono.size() < maxOutFrames) {
            const double local = srcPos - static_cast<double>(srcBase);
            float s = 0.0f;
            if (local < 0.0 && hasPrevTail) {
                const float frac = static_cast<float>(local + 1.0);
                s = prevTail + (chunkMono[0] - prevTail) * frac;
            } else {
                const size_t i0 = std::min(
                    static_cast<size_t>(std::max(0.0, local)), gotFrames - 1u);
                const size_t i1 = std::min(i0 + 1u, gotFrames - 1u);
                const float frac = static_cast<float>(std::max(0.0, local) - static_cast<double>(i0));
                s = chunkMono[i0] + (chunkMono[i1] - chunkMono[i0]) * frac;
            }
            outMono.push_back(static_cast<int16_t>(std::clamp(s, -1.0f, 1.0f) * 32767.0f));
            srcPos += ratio;
        }

        prevTail = chunkMono[gotFrames - 1u];
        hasPrevTail = true;
        srcBase += gotFrames;
    }

    return !outMono.empty();
}

}  // namespace jujidaw::fm1
