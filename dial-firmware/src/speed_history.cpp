#include "speed_history.h"

#include <Arduino.h>
#include <cstring>

#include "speed_logic.h"

namespace driver_helper {

namespace {

constexpr size_t kBuckets = 3600;

float g_buf[kBuckets]{};
uint16_t g_head = 0;
uint16_t g_count = 0;
uint32_t g_last_commit_ms = 0;
float g_sec_sum = 0.0f;
int g_sec_samples = 0;
float g_live_kph = 0.0f;

void RingPush(float v) {
  v = ClampSpeed(v);
  g_buf[g_head] = v;
  g_head = static_cast<uint16_t>((g_head + 1U) % kBuckets);
  if (g_count < kBuckets) {
    g_count++;
  }
}

}  // namespace

void SpeedHistoryInit() {
  std::memset(g_buf, 0, sizeof(g_buf));
  g_head = 0;
  g_count = 0;
  g_last_commit_ms = 0;
  g_sec_sum = 0.0f;
  g_sec_samples = 0;
  g_live_kph = 0.0f;
}

void SpeedHistoryOnTelemetry(float speed_kph) {
  g_live_kph = ClampSpeed(speed_kph);
  g_sec_sum += g_live_kph;
  g_sec_samples++;
}

void SpeedHistoryTick(uint32_t now_ms) {
  if (g_last_commit_ms == 0) {
    g_last_commit_ms = now_ms;
    return;
  }

  while (now_ms - g_last_commit_ms >= 1000) {
    const float v =
        (g_sec_samples > 0) ? (g_sec_sum / static_cast<float>(g_sec_samples)) : g_live_kph;
    RingPush(v);
    g_sec_sum = 0.0f;
    g_sec_samples = 0;
    g_last_commit_ms += 1000;
  }
}

size_t SpeedHistoryCount() {
  return g_count;
}

float SpeedHistoryOldestOffset(size_t k) {
  if (k >= g_count) {
    return 0.0f;
  }
  if (g_count < kBuckets) {
    return ClampSpeed(g_buf[k]);
  }
  return ClampSpeed(g_buf[(static_cast<size_t>(g_head) + k) % kBuckets]);
}

float SpeedHistoryLiveKph() {
  return g_live_kph;
}

}  // namespace driver_helper
