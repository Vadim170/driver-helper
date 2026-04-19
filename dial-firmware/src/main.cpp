#include <Arduino.h>
#include <M5Dial.h>
#include <NimBLEDevice.h>
#include <Preferences.h>

#include <cmath>
#include <cstring>

#include "ble_protocol.h"
#include "speed_history.h"
#include "speed_logic.h"

namespace {

using driver_helper::AlertEvents;
using driver_helper::ClampSpeed;
using driver_helper::EditTarget;
using driver_helper::TelemetryPacket;
using driver_helper::ThresholdController;

constexpr uint16_t kScreenSize = 240;
constexpr uint16_t kCenterX = kScreenSize / 2;
constexpr uint16_t kCenterY = 120;
constexpr uint16_t kGaugeRadius = 96;
constexpr uint16_t kGaugeInnerRadius = 72;
constexpr uint16_t kButtonY = 170;
constexpr uint16_t kButtonHeight = 36;
constexpr uint16_t kButtonWidth = 76;
constexpr uint16_t kButtonGap = 18;
constexpr uint32_t kTelemetryFreshMs = 5000;
constexpr float kGaugeStartDegrees = -210.0f;
constexpr float kGaugeSweepDegrees = 240.0f;
constexpr uint8_t kSpeakerNormalVolume = 200;
constexpr uint8_t kSpeakerAlertVolume = 255;
constexpr int kEncoderDetentsToToggleView = 5;

inline int32_t EncoderRawDeltaToDetents(int32_t raw_delta) {
  if (raw_delta == 0) {
    return 0;
  }
  if (raw_delta > 0) {
    return (raw_delta + 3) / 4;
  }
  return -((-raw_delta + 3) / 4);
}
constexpr uint8_t kSpeedDigitsTextSize = 6;
constexpr uint8_t kSpeedUnitTextSize = 2;

Preferences g_preferences;
ThresholdController g_thresholds;
TelemetryPacket g_last_packet{};
M5Canvas g_canvas(&M5Dial.Display);
NimBLECharacteristic* g_status_characteristic = nullptr;
uint32_t g_last_packet_received_ms = 0;
bool g_ble_connected = false;
bool g_ui_dirty = true;
bool g_previous_touch_pressed = false;
bool g_last_telemetry_fresh = false;
int32_t g_last_encoder_position = 0;
int32_t g_encoder_view_accum = 0;

enum class SpeedView {
  Gauge,
  Graph,
};

SpeedView g_speed_view = SpeedView::Gauge;
uint32_t g_graph_last_redraw_ms = 0;

struct ThresholdAlertChirp {
  bool pending = false;
  uint8_t total = 0;
  uint8_t index = 0;
  uint16_t frequencies_hz[4] = {};
  uint16_t durations_ms[4] = {};
  uint32_t gap_after_ms = 50;
  uint32_t next_tone_at_ms = 0;
  uint8_t volume_before = kSpeakerNormalVolume;
};

ThresholdAlertChirp g_threshold_alert_chirp;

enum class ScreenMode {
  Menu,
  SpeedAlert,
};

ScreenMode g_screen_mode = ScreenMode::Menu;

struct Rect {
  int16_t x;
  int16_t y;
  int16_t w;
  int16_t h;

  bool Contains(int16_t px, int16_t py) const {
    return px >= x && px <= x + w && py >= y && py <= y + h;
  }
};

const Rect kMinButton{static_cast<int16_t>(kButtonGap), static_cast<int16_t>(kButtonY),
                      static_cast<int16_t>(kButtonWidth), static_cast<int16_t>(kButtonHeight)};
const Rect kMaxButton{static_cast<int16_t>(kScreenSize - kButtonGap - kButtonWidth),
                      static_cast<int16_t>(kButtonY), static_cast<int16_t>(kButtonWidth),
                      static_cast<int16_t>(kButtonHeight)};

constexpr int16_t kGraphPlotLeft = 26;
constexpr int16_t kGraphPlotRight = 214;
constexpr int16_t kGraphPlotTop = 28;
constexpr int16_t kGraphPlotBottom = 78;

float SpeedToAngle(float speed_kph) {
  const float normalized = ClampSpeed(speed_kph) / driver_helper::kSpeedLimitMax;
  return kGaugeStartDegrees + normalized * kGaugeSweepDegrees;
}

float DegreesToRadians(float degrees) {
  return degrees * static_cast<float>(M_PI) / 180.0f;
}

void DrawNeedle(float speed_kph, uint16_t color, uint16_t outer_radius, uint16_t inner_radius) {
  const float radians = DegreesToRadians(SpeedToAngle(speed_kph));
  const int16_t x1 = kCenterX + static_cast<int16_t>(std::cos(radians) * inner_radius);
  const int16_t y1 = kCenterY + static_cast<int16_t>(std::sin(radians) * inner_radius);
  const int16_t x2 = kCenterX + static_cast<int16_t>(std::cos(radians) * outer_radius);
  const int16_t y2 = kCenterY + static_cast<int16_t>(std::sin(radians) * outer_radius);
  g_canvas.drawLine(x1, y1, x2, y2, color);
}

bool TelemetryIsFresh() {
  return g_last_packet_received_ms > 0 &&
         (millis() - g_last_packet_received_ms) <= kTelemetryFreshMs;
}

float CurrentSpeedKph() {
  if (!TelemetryIsFresh()) {
    return 0.0f;
  }
  return ClampSpeed(g_last_packet.speed_kph);
}

void Beep(uint16_t frequency = 7600, uint16_t duration_ms = 60) {
  M5Dial.Speaker.tone(frequency, duration_ms);
}

void QueueThresholdAlertChirp(bool crossed_max) {
  g_threshold_alert_chirp.volume_before = M5Dial.Speaker.getVolume();
  M5Dial.Speaker.setVolume(kSpeakerAlertVolume);

  g_threshold_alert_chirp.pending = true;
  g_threshold_alert_chirp.index = 0;
  g_threshold_alert_chirp.gap_after_ms = 52;
  g_threshold_alert_chirp.next_tone_at_ms = millis();
  g_threshold_alert_chirp.total = 4;

  if (crossed_max) {
    const uint16_t f[] = {7800, 9200, 10200, 10800};
    const uint16_t d[] = {105, 105, 105, 130};
    for (int i = 0; i < 4; ++i) {
      g_threshold_alert_chirp.frequencies_hz[i] = f[i];
      g_threshold_alert_chirp.durations_ms[i] = d[i];
    }
  } else {
    const uint16_t f[] = {4000, 5000, 5800, 5000};
    const uint16_t d[] = {100, 100, 100, 115};
    for (int i = 0; i < 4; ++i) {
      g_threshold_alert_chirp.frequencies_hz[i] = f[i];
      g_threshold_alert_chirp.durations_ms[i] = d[i];
    }
  }
}

void TickThresholdAlertChirp() {
  if (!g_threshold_alert_chirp.pending) {
    return;
  }
  if (millis() < g_threshold_alert_chirp.next_tone_at_ms) {
    return;
  }

  const uint8_t i = g_threshold_alert_chirp.index;
  M5Dial.Speaker.tone(
      g_threshold_alert_chirp.frequencies_hz[i],
      g_threshold_alert_chirp.durations_ms[i]);
  g_threshold_alert_chirp.index++;

  if (g_threshold_alert_chirp.index >= g_threshold_alert_chirp.total) {
    g_threshold_alert_chirp.pending = false;
    M5Dial.Speaker.setVolume(g_threshold_alert_chirp.volume_before);
  } else {
    g_threshold_alert_chirp.next_tone_at_ms =
        millis() + g_threshold_alert_chirp.durations_ms[i] + g_threshold_alert_chirp.gap_after_ms;
  }
}

void SaveThresholds() {
  g_preferences.putFloat("min", g_thresholds.min_kph());
  g_preferences.putFloat("max", g_thresholds.max_kph());
}

void NotifyStatus(const String& text) {
  if (g_status_characteristic == nullptr) {
    return;
  }
  g_status_characteristic->setValue(text.c_str());
  g_status_characteristic->notify();
}

String ConnectionStatusText() {
  if (!g_ble_connected) {
    return "BT: waiting phone";
  }
  if (!TelemetryIsFresh()) {
    return "BT: connected, waiting GPS";
  }
  return "BT: connected";
}

void RenderMenu() {
  g_canvas.clear(TFT_BLACK);
  g_canvas.setTextColor(TFT_WHITE, TFT_BLACK);
  g_canvas.setTextDatum(top_center);
  g_canvas.setTextSize(1);
  g_canvas.drawString(ConnectionStatusText(), kCenterX, 14);

  g_canvas.fillRoundRect(24, 82, 192, 76, 20, TFT_DARKCYAN);
  g_canvas.drawRoundRect(24, 82, 192, 76, 20, TFT_WHITE);
  g_canvas.setTextDatum(middle_center);
  g_canvas.setTextSize(2);
  g_canvas.drawString("Speed Alert", kCenterX, 112);
}

void DrawButton(const Rect& rect, const String& label, int value, uint16_t fill, uint16_t outline) {
  g_canvas.fillRoundRect(rect.x, rect.y, rect.w, rect.h, 12, fill);
  g_canvas.drawRoundRect(rect.x, rect.y, rect.w, rect.h, 12, outline);
  g_canvas.setTextColor(TFT_WHITE, fill);
  g_canvas.setTextDatum(top_center);
  g_canvas.setTextSize(1);
  g_canvas.drawString(label, rect.x + rect.w / 2, rect.y + 6);
  g_canvas.setTextDatum(bottom_center);
  g_canvas.drawString(String(value), rect.x + rect.w / 2, rect.y + rect.h - 6);
}

float SpeedToGraphY(float speed_kph) {
  const float t = ClampSpeed(speed_kph) / driver_helper::kSpeedLimitMax;
  const float plot_h = static_cast<float>(kGraphPlotBottom - kGraphPlotTop);
  return static_cast<float>(kGraphPlotBottom) - t * plot_h;
}

void DrawSpeedAlertCommonChrome(float display_value, bool editing_min, bool editing_max, int speed_text_y,
                                int km_h_y) {
  g_canvas.setTextDatum(top_center);
  g_canvas.setTextSize(1);
  g_canvas.setTextColor(TFT_WHITE, TFT_BLACK);
  g_canvas.drawString(ConnectionStatusText(), kCenterX, 12);

  g_canvas.setTextDatum(middle_center);
  g_canvas.setTextSize(kSpeedDigitsTextSize);
  g_canvas.drawString(String(static_cast<int>(std::round(display_value))), kCenterX, speed_text_y);
  g_canvas.setTextSize(kSpeedUnitTextSize);
  g_canvas.drawString("km/h", kCenterX, km_h_y);

  DrawButton(kMinButton, editing_min ? "MIN *" : "MIN",
             static_cast<int>(std::round(g_thresholds.min_kph())),
             editing_min ? TFT_BLUE : TFT_NAVY, TFT_SKYBLUE);
  DrawButton(kMaxButton, editing_max ? "MAX *" : "MAX",
             static_cast<int>(std::round(g_thresholds.max_kph())),
             editing_max ? TFT_MAROON : 0x7800, TFT_RED);
}

void RenderSpeedGaugeView() {
  const float current_speed = CurrentSpeedKph();
  const float display_value = g_thresholds.DisplayValueKph();
  const bool editing_min = g_thresholds.edit_target() == EditTarget::Min;
  const bool editing_max = g_thresholds.edit_target() == EditTarget::Max;

  g_canvas.clear(TFT_BLACK);
  g_canvas.setTextColor(TFT_WHITE, TFT_BLACK);
  g_canvas.drawCircle(kCenterX, kCenterY, kGaugeRadius, TFT_DARKGREY);
  g_canvas.drawCircle(kCenterX, kCenterY, kGaugeInnerRadius, TFT_DARKGREY);

  for (int tick = 0; tick <= 150; tick += 30) {
    DrawNeedle(static_cast<float>(tick), TFT_DARKGREY, kGaugeRadius, kGaugeRadius - 10);
  }

  DrawNeedle(g_thresholds.displayed_min_kph(), TFT_SKYBLUE, kGaugeRadius + 2, kGaugeInnerRadius - 4);
  DrawNeedle(g_thresholds.displayed_max_kph(), TFT_RED, kGaugeRadius + 2, kGaugeInnerRadius - 4);
  DrawNeedle(current_speed, TFT_GREENYELLOW, kGaugeRadius - 6, 14);
  g_canvas.fillCircle(kCenterX, kCenterY, 5, TFT_WHITE);

  DrawSpeedAlertCommonChrome(display_value, editing_min, editing_max, kCenterY, kCenterY + 44);
}

void RenderSpeedGraphView() {
  using driver_helper::SpeedHistoryCount;
  using driver_helper::SpeedHistoryLiveKph;
  using driver_helper::SpeedHistoryOldestOffset;

  const float display_value = g_thresholds.DisplayValueKph();
  const bool editing_min = g_thresholds.edit_target() == EditTarget::Min;
  const bool editing_max = g_thresholds.edit_target() == EditTarget::Max;
  const float min_k = g_thresholds.displayed_min_kph();
  const float max_k = g_thresholds.displayed_max_kph();

  g_canvas.clear(TFT_BLACK);
  g_canvas.setTextColor(TFT_WHITE, TFT_BLACK);
  g_canvas.drawCircle(kCenterX, kCenterY, kGaugeRadius, TFT_DARKGREY);

  const int16_t plot_w = kGraphPlotRight - kGraphPlotLeft;
  const int16_t plot_h = kGraphPlotBottom - kGraphPlotTop;

  g_canvas.setClipRect(kGraphPlotLeft, kGraphPlotTop, plot_w, plot_h);
  g_canvas.fillRect(kGraphPlotLeft, kGraphPlotTop, plot_w, plot_h, 0x0841);

  for (int g = 30; g < static_cast<int>(driver_helper::kSpeedLimitMax); g += 30) {
    const int16_t gy = static_cast<int16_t>(SpeedToGraphY(static_cast<float>(g)) + 0.5f);
    if (gy > kGraphPlotTop && gy < kGraphPlotBottom) {
      g_canvas.drawFastHLine(kGraphPlotLeft, gy, plot_w, 0x2966);
    }
  }

  const float y_min = SpeedToGraphY(min_k);
  const float y_max = SpeedToGraphY(max_k);
  if (y_min >= static_cast<float>(kGraphPlotTop) && y_min <= static_cast<float>(kGraphPlotBottom)) {
    g_canvas.drawFastHLine(kGraphPlotLeft, static_cast<int16_t>(y_min + 0.5f), plot_w, TFT_SKYBLUE);
  }
  if (y_max >= static_cast<float>(kGraphPlotTop) && y_max <= static_cast<float>(kGraphPlotBottom)) {
    g_canvas.drawFastHLine(kGraphPlotLeft, static_cast<int16_t>(y_max + 0.5f), plot_w, TFT_RED);
  }

  const size_t hist_n = SpeedHistoryCount();
  const float live = SpeedHistoryLiveKph();

  if (hist_n > 0) {
    for (size_t i = 0; i < hist_n; ++i) {
      const float s0 = SpeedHistoryOldestOffset(i);
      const float s1 = (i + 1 < hist_n) ? SpeedHistoryOldestOffset(i + 1) : live;
      const float denom = static_cast<float>(hist_n);
      const float fx0 =
          static_cast<float>(kGraphPlotLeft) + (static_cast<float>(i) / denom) * static_cast<float>(plot_w - 1);
      const float fx1 = static_cast<float>(kGraphPlotLeft) +
                        (static_cast<float>(i + 1) / denom) * static_cast<float>(plot_w - 1);
      const float fy0 = SpeedToGraphY(s0);
      const float fy1 = SpeedToGraphY(s1);
      g_canvas.drawLine(static_cast<int16_t>(fx0 + 0.5f), static_cast<int16_t>(fy0 + 0.5f),
                        static_cast<int16_t>(fx1 + 0.5f), static_cast<int16_t>(fy1 + 0.5f),
                        TFT_GREENYELLOW);
    }
  } else {
    const float fy = SpeedToGraphY(live);
    g_canvas.drawFastHLine(kGraphPlotLeft, static_cast<int16_t>(fy + 0.5f), plot_w, TFT_GREENYELLOW);
  }

  g_canvas.clearClipRect();

  g_canvas.setTextDatum(top_left);
  g_canvas.setTextSize(1);
  g_canvas.setTextColor(0xC618, TFT_BLACK);
  g_canvas.drawString("1h", kGraphPlotLeft + 2, kGraphPlotTop + 2);
  g_canvas.setTextDatum(top_right);
  g_canvas.drawString("0", kGraphPlotLeft + plot_w - 4, kGraphPlotBottom - 12);
  g_canvas.drawString("150", kGraphPlotRight - 2, kGraphPlotTop + 2);

  DrawSpeedAlertCommonChrome(display_value, editing_min, editing_max, 108, 138);
}

void RenderSpeedAlert() {
  if (g_speed_view == SpeedView::Gauge) {
    RenderSpeedGaugeView();
  } else {
    RenderSpeedGraphView();
  }
}

void RenderUi() {
  if (g_screen_mode == ScreenMode::Menu) {
    RenderMenu();
  } else {
    RenderSpeedAlert();
  }
  g_canvas.pushSprite(0, 0);
  g_ui_dirty = false;
}

void HandleTouch() {
  const auto touch = M5Dial.Touch.getDetail();
  const bool pressed = touch.isPressed();
  const bool just_pressed = pressed && !g_previous_touch_pressed;
  g_previous_touch_pressed = pressed;

  if (!just_pressed) {
    return;
  }

  if (g_screen_mode == ScreenMode::Menu) {
    g_screen_mode = ScreenMode::SpeedAlert;
    g_ui_dirty = true;
    return;
  }

  if (kMinButton.Contains(touch.x, touch.y)) {
    g_thresholds.BeginEdit(EditTarget::Min);
    g_ui_dirty = true;
    Beep(6200, 24);
  } else if (kMaxButton.Contains(touch.x, touch.y)) {
    g_thresholds.BeginEdit(EditTarget::Max);
    g_ui_dirty = true;
    Beep(6200, 24);
  }
}

void ToggleGaugeGraphView() {
  g_speed_view = (g_speed_view == SpeedView::Gauge) ? SpeedView::Graph : SpeedView::Gauge;
  g_encoder_view_accum = 0;
  g_last_encoder_position = M5Dial.Encoder.read();
  Beep(5200, 32);
  g_ui_dirty = true;
}

void HandleEncoder() {
  const int32_t encoder_position = M5Dial.Encoder.read();
  const int32_t delta = encoder_position - g_last_encoder_position;
  g_last_encoder_position = encoder_position;

  if (delta == 0 || g_screen_mode != ScreenMode::SpeedAlert) {
    return;
  }

  if (g_thresholds.edit_target() != EditTarget::None) {
    g_thresholds.Adjust(static_cast<int>(delta));
    g_ui_dirty = true;
    return;
  }

  g_encoder_view_accum += EncoderRawDeltaToDetents(delta);
  if (g_encoder_view_accum >= kEncoderDetentsToToggleView) {
    g_encoder_view_accum -= kEncoderDetentsToToggleView;
    ToggleGaugeGraphView();
  } else if (g_encoder_view_accum <= -kEncoderDetentsToToggleView) {
    g_encoder_view_accum += kEncoderDetentsToToggleView;
    ToggleGaugeGraphView();
  }
}

void HandleButton() {
  if (!M5Dial.BtnA.wasPressed()) {
    return;
  }

  if (g_screen_mode == ScreenMode::Menu) {
    g_screen_mode = ScreenMode::SpeedAlert;
    g_ui_dirty = true;
    return;
  }

  if (g_thresholds.edit_target() != EditTarget::None) {
    g_thresholds.ConfirmEdit();
    SaveThresholds();
    NotifyStatus("MIN=" + String(static_cast<int>(std::round(g_thresholds.min_kph()))) +
                 " MAX=" + String(static_cast<int>(std::round(g_thresholds.max_kph()))));
    g_ui_dirty = true;
    Beep(8800, 60);
    return;
  }

  ToggleGaugeGraphView();
}

void RefreshTelemetryState() {
  const bool is_fresh = TelemetryIsFresh();
  if (is_fresh != g_last_telemetry_fresh) {
    g_last_telemetry_fresh = is_fresh;
    g_ui_dirty = true;
  }
}

class TelemetryCallbacks : public NimBLECharacteristicCallbacks {
 public:
  void onWrite(NimBLECharacteristic* characteristic, NimBLEConnInfo& connInfo) override {
    const auto& value = characteristic->getValue();
    if (value.size() < sizeof(TelemetryPacket)) {
      return;
    }

    TelemetryPacket packet{};
    std::memcpy(&packet, value.data(), sizeof(TelemetryPacket));
    if (packet.version != 1) {
      return;
    }

    g_last_packet = packet;
    g_last_packet_received_ms = millis();
    g_screen_mode = ScreenMode::SpeedAlert;

    driver_helper::SpeedHistoryOnTelemetry(packet.speed_kph);

    const AlertEvents events = g_thresholds.UpdateSpeed(packet.speed_kph);
    if (events.crossed_min || events.crossed_max) {
      QueueThresholdAlertChirp(events.crossed_max);
    }

    NotifyStatus("SEQ " + String(packet.sequence) + " SPD " +
                 String(static_cast<int>(std::round(packet.speed_kph))));
    g_ui_dirty = true;
  }
};

class ServerCallbacks : public NimBLEServerCallbacks {
 public:
  void onConnect(NimBLEServer* server, NimBLEConnInfo& connInfo) override {
    g_ble_connected = true;
    g_ui_dirty = true;
    server->updateConnParams(connInfo.getConnHandle(), 6, 12, 0, 120);
    NimBLEDevice::startSecurity(connInfo.getConnHandle());
    NotifyStatus("CONNECTED");
  }

  void onDisconnect(NimBLEServer* server, NimBLEConnInfo& connInfo, int reason) override {
    g_ble_connected = false;
    g_ui_dirty = true;
    NimBLEDevice::startAdvertising();
  }

  void onAuthenticationComplete(NimBLEConnInfo& connInfo) override {
    NotifyStatus("BONDED");
  }
};

void SetupBle() {
  NimBLEDevice::init(driver_helper::kDeviceName);
  NimBLEDevice::setSecurityAuth(true, false, true);
  NimBLEDevice::setSecurityIOCap(BLE_HS_IO_NO_INPUT_OUTPUT);

  auto* server = NimBLEDevice::createServer();
  server->setCallbacks(new ServerCallbacks());

  auto* service = server->createService(driver_helper::kServiceUuid);
  auto* telemetry_characteristic =
      service->createCharacteristic(driver_helper::kTelemetryRxUuid,
                                    NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_NR);
  telemetry_characteristic->setCallbacks(new TelemetryCallbacks());

  g_status_characteristic =
      service->createCharacteristic(driver_helper::kStatusTxUuid,
                                    NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::NOTIFY);
  g_status_characteristic->setValue("READY");
  NimBLEAdvertising* advertising = NimBLEDevice::getAdvertising();
  advertising->addServiceUUID(driver_helper::kServiceUuid);
  advertising->setName(driver_helper::kDeviceName);
  advertising->enableScanResponse(true);
  advertising->start();
}

void LoadThresholds() {
  g_preferences.begin("speedalert", false);
  const float min_kph = g_preferences.getFloat("min", 40.0f);
  const float max_kph = g_preferences.getFloat("max", 90.0f);
  g_thresholds.SetThresholds(min_kph, max_kph);
}

}  // namespace

void setup() {
  auto cfg = M5.config();
  M5Dial.begin(cfg, true, false);
  M5Dial.Display.setRotation(0);
  M5Dial.Display.setTextSize(1);
  M5Dial.Display.setTextColor(TFT_WHITE, TFT_BLACK);
  M5Dial.Display.setTextDatum(middle_center);
  g_canvas.setColorDepth(16);
  g_canvas.createSprite(kScreenSize, kScreenSize);
  M5Dial.Encoder.write(0);
  g_last_encoder_position = 0;
  g_last_telemetry_fresh = false;
  M5Dial.Speaker.setVolume(kSpeakerNormalVolume);

  LoadThresholds();
  driver_helper::SpeedHistoryInit();
  SetupBle();
  RenderUi();
}

void loop() {
  M5Dial.update();
  HandleTouch();
  HandleEncoder();
  HandleButton();
  RefreshTelemetryState();
  TickThresholdAlertChirp();
  driver_helper::SpeedHistoryTick(millis());

  if (g_screen_mode == ScreenMode::SpeedAlert && g_speed_view == SpeedView::Graph) {
    const uint32_t m = millis();
    if (m - g_graph_last_redraw_ms >= 120) {
      g_graph_last_redraw_ms = m;
      g_ui_dirty = true;
    }
  }

  if (g_ui_dirty) {
    RenderUi();
  }

  delay(16);
}
