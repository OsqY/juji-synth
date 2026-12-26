#include "SampleBuffer.h"
#include <cstring>
#include <fstream>
#include <algorithm>
#include <cmath>
#ifdef __ANDROID__
#include <android/log.h>
#define LOG_TAG "JujiSampleBuffer"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#else
#define LOGE(...) ((void)0)
#endif
#include "SoundTouch.h"

SampleBuffer::SampleBuffer(std::vector<float> samples, int sampleRate, int channels)
    : samples_(std::move(samples)), sampleRate_(sampleRate), channels_(channels) {}

std::shared_ptr<SampleBuffer> SampleBuffer::createTimeStretched(
    double tempoChangePercent,
    double pitchSemiTones,
    double rateChangePercent) const {

    if (!isLoaded() || channels_ <= 0 || channels_ > 2) {
        return nullptr;
    }

    soundtouch::SoundTouch st;
    st.setSampleRate(static_cast<uint>(sampleRate_));
    st.setChannels(static_cast<uint>(channels_));
    st.setTempoChange(tempoChangePercent);
    st.setPitchSemiTones(pitchSemiTones);
    st.setRateChange(rateChangePercent);

    const size_t inputFrames = getNumFrames();

    // Feed input in chunks to avoid large temporary allocations.
    constexpr size_t chunkFrames = 4096;
    size_t frameOffset = 0;
    while (frameOffset < inputFrames) {
        size_t frames = std::min(chunkFrames, inputFrames - frameOffset);
        st.putSamples(samples_.data() + frameOffset * channels_, static_cast<uint>(frames));
        frameOffset += frames;
    }

    st.flush();

    // Estimate output size. SoundTouch ratio gives input/output duration ratio.
    double ratio = st.getInputOutputSampleRatio();
    if (ratio <= 0.0) ratio = 1.0;
    size_t estimatedOutputFrames = static_cast<size_t>(static_cast<double>(inputFrames) / ratio + 0.5);
    estimatedOutputFrames = std::max(estimatedOutputFrames, inputFrames); // safety

    std::vector<float> output;
    output.reserve(estimatedOutputFrames * channels_);

    std::vector<float> receiveBuffer(chunkFrames * channels_);
    uint received = 0;
    do {
        received = st.receiveSamples(receiveBuffer.data(), static_cast<uint>(chunkFrames));
        if (received > 0) {
            output.insert(output.end(), receiveBuffer.begin(), receiveBuffer.begin() + received * channels_);
        }
    } while (received > 0);

    if (output.empty()) {
        return nullptr;
    }

    return std::make_shared<SampleBuffer>(std::move(output), sampleRate_, channels_);
}

bool SampleBuffer::loadFromWav(const char* path) {
    if (path == nullptr) {
        return false;
    }
    std::ifstream file(path, std::ios::binary);
    if (!file.is_open()) {
        LOGE("Failed to open WAV file: %s", path);
        return false;
    }

    file.seekg(0, std::ios::end);
    const std::streampos endPos = file.tellg();
    if (endPos < 12) {
        LOGE("WAV file too small: %s", path);
        return false;
    }
    const uint64_t fileSize = static_cast<uint64_t>(endPos);
    file.seekg(0, std::ios::beg);

    struct WavHeader {
        char riff[4];
        uint32_t fileSize;
        char wave[4];
    } header{};

    if (!file.read(reinterpret_cast<char*>(&header), sizeof(header))) {
        LOGE("Failed to read WAV header: %s", path);
        return false;
    }
    if (std::strncmp(header.riff, "RIFF", 4) != 0 || std::strncmp(header.wave, "WAVE", 4) != 0) {
        LOGE("Invalid WAV header for: %s", path);
        return false;
    }

    int formatChannels = 1;
    int formatSampleRate = 44100;
    int bitsPerSample = 16;
    int audioFormat = 1; // 1 = PCM
    bool isFloat = false;
    bool haveFmt = false;

    while (file.good()) {
        char chunkId[4]{};
        uint32_t chunkSize = 0u;
        if (!file.read(chunkId, 4) || !file.read(reinterpret_cast<char*>(&chunkSize), 4)) {
            break;
        }
        const std::streampos payloadStreamPos = file.tellg();
        if (payloadStreamPos < 0) {
            return false;
        }
        const uint64_t payloadPos = static_cast<uint64_t>(payloadStreamPos);
        const uint64_t paddedSize = static_cast<uint64_t>(chunkSize) + (chunkSize & 1u);

        if (std::strncmp(chunkId, "fmt ", 4) == 0) {
            if (chunkSize < 16u || payloadPos > fileSize || chunkSize > fileSize - payloadPos) {
                LOGE("Invalid fmt chunk size %u in: %s", chunkSize, path);
                return false;
            }
            uint16_t af = 0u;
            file.read(reinterpret_cast<char*>(&af), 2);
            audioFormat = af;

            if (audioFormat != 1 && audioFormat != 3 && audioFormat != 0xFFFE) {
                LOGE("Unsupported WAV format tag %d in: %s", audioFormat, path);
                return false;
            }

            uint16_t numChannels = 0u;
            file.read(reinterpret_cast<char*>(&numChannels), 2);
            formatChannels = numChannels;

            uint32_t sampleRate = 0u;
            file.read(reinterpret_cast<char*>(&sampleRate), 4);
            formatSampleRate = static_cast<int>(sampleRate);

            uint32_t byteRate = 0u;
            file.read(reinterpret_cast<char*>(&byteRate), 4);

            uint16_t blockAlign = 0u;
            file.read(reinterpret_cast<char*>(&blockAlign), 2);

            uint16_t bps = 0u;
            file.read(reinterpret_cast<char*>(&bps), 2);
            bitsPerSample = bps;
            if (!file.good()) {
                LOGE("Truncated fmt chunk in: %s", path);
                return false;
            }
            if (formatChannels < 1 || formatChannels > 8 || sampleRate == 0u) {
                LOGE("Invalid fmt channel/rate (%d ch, %u Hz) in: %s", formatChannels, sampleRate, path);
                return false;
            }
            isFloat = (audioFormat == 3) || (bps == 32 && audioFormat == 0xFFFE);
            uint64_t bytesRead = 16u;

            // WAVEFORMATEXTENSIBLE: read sub-format GUID to determine float vs PCM.
            if (audioFormat == 0xFFFE && chunkSize >= 40u) {
                uint16_t cbSize = 0u;
                uint16_t validBitsPerSample = 0u;
                uint32_t channelMask = 0u;
                char subFormat[16]{};
                file.read(reinterpret_cast<char*>(&cbSize), 2);
                file.read(reinterpret_cast<char*>(&validBitsPerSample), 2);
                file.read(reinterpret_cast<char*>(&channelMask), 4);
                file.read(subFormat, 16);
                if (!file.good()) {
                    LOGE("Truncated extensible fmt chunk in: %s", path);
                    return false;
                }
                bytesRead += 24u;
                // KSDATAFORMAT_SUBTYPE_IEEE_FLOAT: 00000003-0000-0010-8000-00AA00389B71
                // KSDATAFORMAT_SUBTYPE_PCM:       00000001-0000-0010-8000-00AA00389B71
                if (subFormat[0] == (char)0x03 && subFormat[1] == (char)0x00 && subFormat[2] == (char)0x00 && subFormat[3] == (char)0x00 &&
                    subFormat[4] == (char)0x00 && subFormat[5] == (char)0x00 && subFormat[6] == (char)0x10 && subFormat[7] == (char)0x00 &&
                    subFormat[8] == (char)0x80 && subFormat[9] == (char)0x00 && subFormat[10] == (char)0x00 && subFormat[11] == (char)0xAA &&
                    subFormat[12] == (char)0x00 && subFormat[13] == (char)0x38 && subFormat[14] == (char)0x9B && subFormat[15] == (char)0x71) {
                    isFloat = true;
                } else {
                    isFloat = false;
                }
            }

            if (paddedSize > bytesRead) {
                const uint64_t skipBytes = paddedSize - bytesRead;
                if (skipBytes > fileSize - (payloadPos + bytesRead)) {
                    return false;
                }
                file.seekg(static_cast<std::streamoff>(skipBytes), std::ios::cur);
            }
            haveFmt = true;
        } else if (std::strncmp(chunkId, "data", 4) == 0) {
            if (!haveFmt) {
                LOGE("WAV data chunk appeared before fmt chunk: %s", path);
                return false;
            }
            if (bitsPerSample != 8 && bitsPerSample != 16 && bitsPerSample != 24 && bitsPerSample != 32) {
                LOGE("Unsupported bits per sample %d in WAV: %s", bitsPerSample, path);
                return false;
            }
            if (isFloat && bitsPerSample != 32) {
                LOGE("Unsupported float bits per sample %d in WAV: %s", bitsPerSample, path);
                return false;
            }
            if (payloadPos > fileSize) {
                return false;
            }
            constexpr uint64_t kMaxDataBytes = 256ull * 1024ull * 1024ull;
            const uint64_t availBytes = std::min<uint64_t>(chunkSize, fileSize - payloadPos);
            if (availBytes == 0u || availBytes > kMaxDataBytes) {
                LOGE("Invalid WAV data size %llu in: %s", static_cast<unsigned long long>(availBytes), path);
                return false;
            }

            const size_t bytesPerSample = static_cast<size_t>(bitsPerSample / 8);
            const size_t frameBytes = bytesPerSample * static_cast<size_t>(formatChannels);
            const size_t frames = static_cast<size_t>(availBytes / frameBytes);
            if (frames == 0u) {
                return false;
            }

            sampleRate_ = formatSampleRate;
            channels_ = formatChannels;
            const size_t totalSamples = frames * static_cast<size_t>(channels_);
            const size_t readBytes = frames * frameBytes;
            samples_.clear();
            samples_.reserve(totalSamples);

            if (isFloat && bitsPerSample == 32) {
                std::vector<float> raw(totalSamples);
                file.read(reinterpret_cast<char*>(raw.data()), static_cast<std::streamsize>(readBytes));
                const size_t read = static_cast<size_t>(file.gcount());
                const size_t gotFrames = read / frameBytes;
                if (gotFrames == 0u) return false;
                const size_t gotSamples = gotFrames * static_cast<size_t>(channels_);
                samples_.resize(gotSamples);
                for (size_t i = 0; i < gotSamples; i++) {
                    samples_[i] = std::isfinite(raw[i]) ? std::clamp(raw[i], -1.0f, 1.0f) : 0.0f;
                }
                return true;
            } else if (bitsPerSample == 8) {
                std::vector<uint8_t> raw(readBytes);
                file.read(reinterpret_cast<char*>(raw.data()), static_cast<std::streamsize>(readBytes));
                const size_t read = static_cast<size_t>(file.gcount());
                const size_t gotFrames = read / frameBytes;
                if (gotFrames == 0u) return false;
                const size_t gotSamples = gotFrames * static_cast<size_t>(channels_);
                samples_.resize(gotSamples);
                for (size_t i = 0; i < gotSamples; i++) {
                    samples_[i] = (static_cast<float>(raw[i]) - 128.0f) / 128.0f;
                }
                return true;
            } else if (bitsPerSample == 16) {
                std::vector<int16_t> raw(totalSamples);
                file.read(reinterpret_cast<char*>(raw.data()), static_cast<std::streamsize>(readBytes));
                const size_t read = static_cast<size_t>(file.gcount());
                if (read != static_cast<size_t>(chunkSize)) {
                    LOGE("WAV data chunk size mismatch: header says %u bytes, "
                         "but only %zu bytes on disk — audio may be truncated. "
                         "Source: %s", chunkSize, read, path);
                }
                const size_t gotFrames = read / frameBytes;
                if (gotFrames == 0u) return false;
                const size_t gotSamples = gotFrames * static_cast<size_t>(channels_);
                samples_.resize(gotSamples);
                for (size_t i = 0; i < gotSamples; i++) {
                    samples_[i] = raw[i] / 32768.0f;
                }
                return true;
            } else if (bitsPerSample == 24) {
                std::vector<uint8_t> raw(readBytes);
                file.read(reinterpret_cast<char*>(raw.data()), static_cast<std::streamsize>(readBytes));
                const size_t read = static_cast<size_t>(file.gcount());
                const size_t gotFrames = read / frameBytes;
                if (gotFrames == 0u) return false;
                const size_t gotSamples = gotFrames * static_cast<size_t>(channels_);
                samples_.resize(gotSamples);
                for (size_t i = 0; i < gotSamples; i++) {
                    uint32_t uval = static_cast<uint32_t>(raw[i * 3]) |
                                    (static_cast<uint32_t>(raw[i * 3 + 1]) << 8) |
                                    (static_cast<uint32_t>(raw[i * 3 + 2]) << 16);
                    if ((uval & 0x800000u) != 0u) {
                        uval |= 0xFF000000u;
                    }
                    samples_[i] = static_cast<int32_t>(uval) / 8388608.0f;
                }
                return true;
            } else {
                std::vector<int32_t> raw(totalSamples);
                file.read(reinterpret_cast<char*>(raw.data()), static_cast<std::streamsize>(readBytes));
                const size_t read = static_cast<size_t>(file.gcount());
                const size_t gotFrames = read / frameBytes;
                if (gotFrames == 0u) return false;
                const size_t gotSamples = gotFrames * static_cast<size_t>(channels_);
                samples_.resize(gotSamples);
                for (size_t i = 0; i < gotSamples; i++) {
                    samples_[i] = raw[i] / 2147483648.0f;
                }
                return true;
            }
        } else {
            if (payloadPos > fileSize || paddedSize > fileSize - payloadPos) {
                break;
            }
            file.seekg(static_cast<std::streamoff>(paddedSize), std::ios::cur);
        }
    }

    LOGE("Missing 'data' chunk in WAV: %s", path);
    return false;
}

int SampleBuffer::getNumFrames() const {
    return channels_ > 0 ? static_cast<int>(samples_.size()) / channels_ : 0;
}

float SampleBuffer::getSample(int frame, int channel) const {
    if (frame < 0 || frame >= getNumFrames() || channel < 0 || channel >= channels_) {
        return 0.0f;
    }
    return samples_[frame * channels_ + channel];
}

float SampleBuffer::getSampleInterpolated(float frame, int channel) const {
    const int numFrames = getNumFrames();
    if (!std::isfinite(frame) || frame < 0.0f || frame >= static_cast<float>(numFrames)) {
        return 0.0f;
    }
    const int frameInt = static_cast<int>(frame);
    const float frac = frame - static_cast<float>(frameInt);
    const float s0 = getSample(frameInt, channel);
    const float s1 = getSample(frameInt + 1, channel);
    return s0 + frac * (s1 - s0);
}
