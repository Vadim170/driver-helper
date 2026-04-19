#include <unity.h>

#include "speed_logic.h"

using driver_helper::AlertEvents;
using driver_helper::EditTarget;
using driver_helper::ThresholdController;

void test_max_alert_fires_once_until_speed_returns_below_threshold() {
  ThresholdController controller(30.0f, 80.0f);

  AlertEvents first = controller.UpdateSpeed(60.0f);
  AlertEvents crossing = controller.UpdateSpeed(85.0f);
  AlertEvents repeated = controller.UpdateSpeed(90.0f);
  AlertEvents rearmed = controller.UpdateSpeed(70.0f);
  AlertEvents second_crossing = controller.UpdateSpeed(82.0f);

  TEST_ASSERT_FALSE(first.crossed_max);
  TEST_ASSERT_TRUE(crossing.crossed_max);
  TEST_ASSERT_FALSE(repeated.crossed_max);
  TEST_ASSERT_FALSE(rearmed.crossed_max);
  TEST_ASSERT_TRUE(second_crossing.crossed_max);
}

void test_min_alert_fires_once_until_speed_returns_above_threshold() {
  ThresholdController controller(35.0f, 90.0f);

  controller.UpdateSpeed(60.0f);
  AlertEvents crossing = controller.UpdateSpeed(30.0f);
  AlertEvents repeated = controller.UpdateSpeed(25.0f);
  controller.UpdateSpeed(40.0f);
  AlertEvents second_crossing = controller.UpdateSpeed(20.0f);

  TEST_ASSERT_TRUE(crossing.crossed_min);
  TEST_ASSERT_FALSE(repeated.crossed_min);
  TEST_ASSERT_TRUE(second_crossing.crossed_min);
}

void test_editing_clamps_thresholds_to_valid_range_and_commits() {
  ThresholdController controller(25.0f, 60.0f);

  controller.BeginEdit(EditTarget::Min);
  controller.Adjust(100);
  controller.ConfirmEdit();
  TEST_ASSERT_EQUAL_FLOAT(60.0f, controller.min_kph());

  controller.BeginEdit(EditTarget::Max);
  controller.Adjust(-200);
  controller.ConfirmEdit();
  TEST_ASSERT_EQUAL_FLOAT(60.0f, controller.max_kph());
}

void test_display_value_switches_to_preview_while_editing() {
  ThresholdController controller(25.0f, 60.0f);

  controller.UpdateSpeed(88.0f);
  TEST_ASSERT_EQUAL_FLOAT(88.0f, controller.DisplayValueKph());

  controller.BeginEdit(EditTarget::Max);
  controller.Adjust(5);
  TEST_ASSERT_EQUAL_FLOAT(65.0f, controller.DisplayValueKph());

  controller.ConfirmEdit();
  TEST_ASSERT_EQUAL_FLOAT(88.0f, controller.DisplayValueKph());
}

int main(int argc, char** argv) {
  UNITY_BEGIN();
  RUN_TEST(test_max_alert_fires_once_until_speed_returns_below_threshold);
  RUN_TEST(test_min_alert_fires_once_until_speed_returns_above_threshold);
  RUN_TEST(test_editing_clamps_thresholds_to_valid_range_and_commits);
  RUN_TEST(test_display_value_switches_to_preview_while_editing);
  return UNITY_END();
}
