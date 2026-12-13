#include "MidiStreamParser.h"

#include <cstring>

namespace jujidaw::midi {

void MidiStreamParser::reset() {
    runningStatus_ = 0;
    activeStatus_ = 0;
    expectedDataBytes_ = 0;
    collectedCount_ = 0;
    data0_ = 0;
    inSysEx_ = false;
    std::memset(sysExBuf_, 0, sizeof(sysExBuf_));
    sysExLen_ = 0;
    sysExOverflow_ = false;
    pendingCommonStatus_ = 0;
    skipCommonBytes_ = 0;
}

int MidiStreamParser::expectedDataCountForStatus(uint8_t status) {
    switch (status & 0xF0u) {
        case 0xC0u:
        case 0xD0u:
            return 1;
        default:
            return 2;
    }
}

bool MidiStreamParser::buildChannelMessage(uint8_t status, uint8_t d1, uint8_t d2, MidiMessage& out) {
    const uint8_t cmd = status & 0xF0u;
    const uint8_t ch = status & 0x0Fu;
    out = MidiMessage{};
    out.channel = ch;
    out.status = status;
    out.data1 = d1 & 0x7Fu;
    out.data2 = d2 & 0x7Fu;

    switch (cmd) {
        case 0x90u:
            if (out.data2 > 0) {
                out.kind = MidiMessageKind::NoteOn;
            } else {
                out.kind = MidiMessageKind::NoteOff;
            }
            return true;
        case 0x80u:
            out.kind = MidiMessageKind::NoteOff;
            return true;
        case 0xA0u:
            out.kind = MidiMessageKind::PolyAftertouch;
            return true;
        case 0xB0u:
            out.kind = MidiMessageKind::ControlChange;
            return true;
        case 0xC0u:
            out.kind = MidiMessageKind::ProgramChange;
            return true;
        case 0xD0u:
            out.kind = MidiMessageKind::ChannelPressure;
            return true;
        case 0xE0u:
            out.kind = MidiMessageKind::PitchBend;
            out.pitchBend14 = static_cast<int16_t>((static_cast<int>(out.data2) << 7) | out.data1);
            return true;
        default:
            return false;
    }
}

void MidiStreamParser::feed(const uint8_t* bytes, size_t count, MessageCallback callback, void* userData) {
    if (bytes == nullptr || count == 0 || callback == nullptr) return;

    for (size_t i = 0; i < count; ++i) {
        const uint8_t b = bytes[i];

        if (b >= 0xF8u) {
            // Single-byte system real-time message; leave running status & partial state intact.
            MidiMessage msg{};
            msg.status = b;
            if (b == 0xF8u) {
                msg.kind = MidiMessageKind::Clock;
                callback(msg, userData);
            } else if (b == 0xFAu) {
                msg.kind = MidiMessageKind::Start;
                callback(msg, userData);
            } else if (b == 0xFBu) {
                msg.kind = MidiMessageKind::Continue;
                callback(msg, userData);
            } else if (b == 0xFCu) {
                msg.kind = MidiMessageKind::Stop;
                callback(msg, userData);
            }
            continue;
        }

        if (b == 0xF0u) {
            inSysEx_ = true;
            sysExLen_ = 0;
            sysExOverflow_ = false;
            runningStatus_ = 0;
            activeStatus_ = 0;
            expectedDataBytes_ = 0;
            collectedCount_ = 0;
            pendingCommonStatus_ = 0;
            skipCommonBytes_ = 0;
            continue;
        }

        if (b == 0xF7u) {
            if (inSysEx_) {
                if (!sysExOverflow_ && sysExLen_ >= 4 && sysExBuf_[0] == 0x7Fu && sysExBuf_[2] == 0x06u) {
                    MidiMessage msg{};
                    msg.kind = MidiMessageKind::Mmc;
                    msg.status = 0xF0u;
                    msg.data1 = sysExBuf_[3] & 0x7Fu;
                    callback(msg, userData);
                } else if (!sysExOverflow_ && sysExLen_ >= 1 && sysExLen_ <= sizeof(sysExBuf_)) {
                    MidiMessage msg{};
                    msg.kind = MidiMessageKind::SysEx;
                    msg.status = 0xF0u;
                    msg.sysExLen = sysExLen_;
                    std::memcpy(msg.sysEx, sysExBuf_, sysExLen_);
                    callback(msg, userData);
                }
            }
            inSysEx_ = false;
            sysExLen_ = 0;
            sysExOverflow_ = false;
            runningStatus_ = 0;
            activeStatus_ = 0;
            expectedDataBytes_ = 0;
            collectedCount_ = 0;
            pendingCommonStatus_ = 0;
            skipCommonBytes_ = 0;
            continue;
        }

        if (b >= 0x80u) {
            inSysEx_ = false;
            sysExLen_ = 0;
            sysExOverflow_ = false;
            activeStatus_ = 0;
            expectedDataBytes_ = 0;
            collectedCount_ = 0;
            if (b >= 0xF0u) {
                runningStatus_ = 0;
                if (b == 0xF6u) {
                    MidiMessage msg{};
                    msg.kind = MidiMessageKind::TuneRequest;
                    msg.status = 0xF6u;
                    callback(msg, userData);
                    pendingCommonStatus_ = 0;
                    skipCommonBytes_ = 0;
                } else if (b == 0xF3u) {
                    pendingCommonStatus_ = 0xF3u;
                    skipCommonBytes_ = 0;
                } else {
                    pendingCommonStatus_ = 0;
                    skipCommonBytes_ = (b == 0xF1u) ? 1 : (b == 0xF2u ? 2 : 0);
                }
            } else {
                pendingCommonStatus_ = 0;
                skipCommonBytes_ = 0;
                runningStatus_ = b;
                activeStatus_ = b;
                expectedDataBytes_ = expectedDataCountForStatus(b);
            }
            continue;
        }

        // Data byte (< 0x80)
        if (inSysEx_) {
            if (sysExLen_ < sizeof(sysExBuf_)) {
                sysExBuf_[sysExLen_++] = b;
            } else {
                sysExOverflow_ = true;
            }
            continue;
        }

        if (pendingCommonStatus_ == 0xF3u) {
            MidiMessage msg{};
            msg.kind = MidiMessageKind::SongSelect;
            msg.status = 0xF3u;
            msg.data1 = b & 0x7Fu;
            callback(msg, userData);
            pendingCommonStatus_ = 0;
            continue;
        }

        if (skipCommonBytes_ > 0) {
            --skipCommonBytes_;
            continue;
        }

        if (activeStatus_ == 0) {
            if (runningStatus_ >= 0x80u && runningStatus_ <= 0xEFu) {
                activeStatus_ = runningStatus_;
                expectedDataBytes_ = expectedDataCountForStatus(runningStatus_);
                collectedCount_ = 0;
            } else {
                continue;
            }
        }

        if (expectedDataBytes_ == 1) {
            MidiMessage msg{};
            if (buildChannelMessage(activeStatus_, b, 0, msg)) {
                callback(msg, userData);
            }
            activeStatus_ = 0;
            collectedCount_ = 0;
        } else if (expectedDataBytes_ == 2) {
            if (collectedCount_ == 0) {
                data0_ = b;
                collectedCount_ = 1;
            } else {
                MidiMessage msg{};
                if (buildChannelMessage(activeStatus_, data0_, b, msg)) {
                    callback(msg, userData);
                }
                activeStatus_ = 0;
                collectedCount_ = 0;
            }
        }
    }
}

} // namespace jujidaw::midi
