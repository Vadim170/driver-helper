#pragma once

namespace driver_helper {

constexpr float kSpeedLimitMin = 0.0f;
constexpr float kSpeedLimitMax = 150.0f;

enum class EditTarget {
  None,
  Min,
  Max,
};

struct AlertEvents {
  bool crossed_min = false;
  bool crossed_max = false;
};

inline float ClampSpeed(float value) {
  if (value < kSpeedLimitMin) {
    return kSpeedLimitMin;
  }
  if (value > kSpeedLimitMax) {
    return kSpeedLimitMax;
  }
  return value;
}

class ThresholdController {
 public:
  ThresholdController(float min_kph = 40.0f, float max_kph = 90.0f) {
    SetThresholds(min_kph, max_kph);
  }

  void SetThresholds(float min_kph, float max_kph) {
    min_kph_ = ClampSpeed(min_kph);
    max_kph_ = ClampSpeed(max_kph);
    if (min_kph_ > max_kph_) {
      min_kph_ = max_kph_;
    }
    if (edit_target_ == EditTarget::Min) {
      preview_kph_ = min_kph_;
    } else if (edit_target_ == EditTarget::Max) {
      preview_kph_ = max_kph_;
    } else {
      preview_kph_ = min_kph_;
    }
  }

  void BeginEdit(EditTarget target) {
    edit_target_ = target;
    if (target == EditTarget::Min) {
      preview_kph_ = min_kph_;
    } else if (target == EditTarget::Max) {
      preview_kph_ = max_kph_;
    }
  }

  void Adjust(int steps) {
    if (edit_target_ == EditTarget::None || steps == 0) {
      return;
    }

    preview_kph_ = ClampSpeed(preview_kph_ + static_cast<float>(steps));
    if (edit_target_ == EditTarget::Min && preview_kph_ > max_kph_) {
      preview_kph_ = max_kph_;
    }
    if (edit_target_ == EditTarget::Max && preview_kph_ < min_kph_) {
      preview_kph_ = min_kph_;
    }
  }

  void ConfirmEdit() {
    if (edit_target_ == EditTarget::Min) {
      min_kph_ = preview_kph_;
    } else if (edit_target_ == EditTarget::Max) {
      max_kph_ = preview_kph_;
    }
    edit_target_ = EditTarget::None;
  }

  AlertEvents UpdateSpeed(float speed_kph) {
    last_speed_kph_ = ClampSpeed(speed_kph);

    AlertEvents events;
    if (last_speed_kph_ < min_kph_) {
      if (min_rearmed_) {
        events.crossed_min = true;
        min_rearmed_ = false;
      }
    } else {
      min_rearmed_ = true;
    }

    if (last_speed_kph_ > max_kph_) {
      if (max_rearmed_) {
        events.crossed_max = true;
        max_rearmed_ = false;
      }
    } else {
      max_rearmed_ = true;
    }

    return events;
  }

  float min_kph() const { return min_kph_; }
  float max_kph() const { return max_kph_; }
  float preview_kph() const { return preview_kph_; }
  float last_speed_kph() const { return last_speed_kph_; }
  float DisplayValueKph() const {
    return edit_target_ == EditTarget::None ? last_speed_kph_ : preview_kph_;
  }
  float displayed_min_kph() const {
    return edit_target_ == EditTarget::Min ? preview_kph_ : min_kph_;
  }
  float displayed_max_kph() const {
    return edit_target_ == EditTarget::Max ? preview_kph_ : max_kph_;
  }
  EditTarget edit_target() const { return edit_target_; }

 private:
  float min_kph_ = 40.0f;
  float max_kph_ = 90.0f;
  float preview_kph_ = 40.0f;
  float last_speed_kph_ = 0.0f;
  bool min_rearmed_ = true;
  bool max_rearmed_ = true;
  EditTarget edit_target_ = EditTarget::None;
};

}  // namespace driver_helper
