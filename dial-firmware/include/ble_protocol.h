#pragma once

#include <stdint.h>

namespace driver_helper {

constexpr char kDeviceName[] = "DriverHelper Dial";
constexpr char kServiceUuid[] = "7f22f28a-2b7b-4a6b-9d4b-91f2f4937d10";
constexpr char kTelemetryRxUuid[] = "7f22f28a-2b7b-4a6b-9d4b-91f2f4937d11";
constexpr char kStatusTxUuid[] = "7f22f28a-2b7b-4a6b-9d4b-91f2f4937d12";

enum TelemetryFlags : uint8_t {
  kHasFix = 1 << 0,
  kIsMock = 1 << 1,
};

#pragma pack(push, 1)
struct TelemetryPacket {
  uint8_t version;
  uint8_t flags;
  uint16_t reserved;
  int32_t sequence;
  int64_t timestamp_ms;
  double latitude;
  double longitude;
  float accuracy_m;
  float speed_mps;
  float speed_kph;
  float bearing_deg;
};
#pragma pack(pop)

static_assert(sizeof(TelemetryPacket) == 48, "TelemetryPacket must match Android payload");

}  // namespace driver_helper
