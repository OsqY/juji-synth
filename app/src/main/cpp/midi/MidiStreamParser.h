#ifndef JUJIDAW_MIDI_STREAM_PARSER_H
#define JUJIDAW_MIDI_STREAM_PARSER_H

#include <cstddef>
#include <cstdint>
#include <type_traits>

namespace jujidaw::midi {

enum class MidiMessageKind : uint8_t {
    NoteOn = 0,
    NoteOff = 1,
    ControlChange = 2,
    ProgramChange = 3,
    PitchBend = 4,
    ChannelPressure = 5,
    PolyAftertouch = 6,
    Clock = 7,
    Start = 8,
    Continue = 9,
    Stop = 10,
    TuneRequest = 11,
    SongSelect = 12,
    Mmc = 13,
    SysEx = 14,
};

struct MidiMessage {
    MidiMessageKind kind = MidiMessageKind::NoteOn;
    uint8_t channel = 0;
    uint8_t data1 = 0;
    uint8_t data2 = 0;
    uint8_t status = 0;
    uint8_t sysExLen = 0;
    uint8_t sysEx[32]{};
    int16_t pitchBend14 = 8192;
};

/**
 * Zero-allocation MIDI 1.0 byte-stream framer supporting multi-message USB packets,
 * running status, split packets, interleaved system real-time bytes (0xF8..0xFF),
 * MMC SysEx, compact SysEx (<= 32 bytes), and Song Select.
 */
class MidiStreamParser {
public:
    using MessageCallback = void (*)(const MidiMessage& msg, void* userData);

    void reset();

    void feed(const uint8_t* bytes, size_t count, MessageCallback callback, void* userData);

    template <typename Fn>
    void feed(const uint8_t* bytes, size_t count, Fn&& fn) {
        struct Adapter {
            std::remove_reference_t<Fn>* fnPtr;
            static void invoke(const MidiMessage& m, void* ud) {
                (*static_cast<Adapter*>(ud)->fnPtr)(m);
            }
        } adapter{&fn};
        feed(bytes, count, &Adapter::invoke, &adapter);
    }

private:
    static int expectedDataCountForStatus(uint8_t status);
    static bool buildChannelMessage(uint8_t status, uint8_t d1, uint8_t d2, MidiMessage& out);

    uint8_t runningStatus_ = 0;
    uint8_t activeStatus_ = 0;
    int expectedDataBytes_ = 0;
    int collectedCount_ = 0;
    uint8_t data0_ = 0;
    bool inSysEx_ = false;
    uint8_t sysExBuf_[32]{};
    uint8_t sysExLen_ = 0;
    bool sysExOverflow_ = false;
    uint8_t pendingCommonStatus_ = 0;
    int skipCommonBytes_ = 0;
};

} // namespace jujidaw::midi

#endif // JUJIDAW_MIDI_STREAM_PARSER_H
