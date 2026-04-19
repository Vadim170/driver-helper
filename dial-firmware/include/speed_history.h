#pragma once

#include <cstddef>
#include <cstdint>

namespace driver_helper {

void SpeedHistoryInit();

void SpeedHistoryOnTelemetry(float speed_kph);

void SpeedHistoryTick(uint32_t now_ms);

size_t SpeedHistoryCount();

float SpeedHistoryOldestOffset(size_t k);

float SpeedHistoryLiveKph();

}  // namespace driver_helper
