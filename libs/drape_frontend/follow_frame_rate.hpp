#pragma once

#include <algorithm>
#include <cstdint>

namespace df
{
// Volt: keeps the map smooth while it follows the car. A device that is late first loses the decorative effects, then
// goes from 60 to 30 frames per second: a steady 30 looks better than an irregular 45, and it heats the device less.
class FollowFrameRate
{
public:
  static double constexpr kFastFrameSec = 1.0 / 60.0;
  static double constexpr kSlowFrameSec = 1.0 / 30.0;

  double GetFrameTime() const { return GetFrameTime(m_level); }
  bool HasShadows() const { return m_level == Level::Full; }
  // From 0 (hidden) to 1: the buildings leave and come back progressively, because a town that vanishes in one frame
  // looks like a defect.
  double GetBuildingsVisibility() const { return m_buildingsVisibility; }
  bool AreBuildingsChanging() const { return m_buildingsVisibility != GetTargetVisibility(); }

  // |workSec| is the time that the frame took, without the pause that keeps the frame rate.
  void OnFrame(double workSec)
  {
    // One long frame, for example when new tiles come, is not a slow device.
    m_averageSec += (std::min(workSec, 2.0 * kSlowFrameSec) - m_averageSec) / kAveragedFrames;
    ++m_frames;

    double const step = std::max(workSec, GetFrameTime()) / kBuildingsChangeSec;
    m_buildingsVisibility = GetTargetVisibility() > 0.0 ? std::min(m_buildingsVisibility + step, 1.0)
                                                        : std::max(m_buildingsVisibility - step, 0.0);

    // The display makes a frame wait until its refresh, so only a longer frame is late.
    if (m_level != Level::Minimal && m_frames >= kFramesToSlowDown && m_averageSec > 1.25 * GetFrameTime())
      Switch(static_cast<Level>(static_cast<int>(m_level) + 1));
    else if (m_level != Level::Full && m_frames >= m_framesToSpeedUp && HasTimeForMore())
    {
      // A device that comes back here soon waits longer and longer before the next attempt.
      m_framesToSpeedUp = std::min(m_framesToSpeedUp * 2, kMaxFramesToSpeedUp);
      Switch(static_cast<Level>(static_cast<int>(m_level) - 1));
    }
  }

private:
  enum class Level
  {
    Full,
    NoShadows,
    SlowFrames,
    Minimal  // Without buildings.
  };

  static uint32_t constexpr kAveragedFrames = 30;
  static uint32_t constexpr kFramesToSlowDown = 90;
  static uint32_t constexpr kMinFramesToSpeedUp = 10 * 30;       // 10 seconds at 30 frames per second.
  static uint32_t constexpr kMaxFramesToSpeedUp = 10 * 60 * 30;  // 10 minutes.

  static double constexpr kBuildingsChangeSec = 0.6;

  double GetTargetVisibility() const { return m_level == Level::Minimal ? 0.0 : 1.0; }

  static double GetFrameTime(Level level) { return level < Level::SlowFrames ? kFastFrameSec : kSlowFrameSec; }

  bool HasTimeForMore() const
  {
    // At 60 frames per second the wait for the display hides the free time, so the only way to know is to try.
    return m_level == Level::NoShadows ||
           m_averageSec < (m_level == Level::SlowFrames ? 0.75 * kFastFrameSec : 0.6 * kSlowFrameSec);
  }

  void Switch(Level level)
  {
    m_level = level;
    m_frames = 0;
    m_averageSec = GetFrameTime();
  }

  Level m_level = Level::Full;
  double m_averageSec = 0.0;
  double m_buildingsVisibility = 1.0;
  uint32_t m_frames = 0;
  uint32_t m_framesToSpeedUp = kMinFramesToSpeedUp;
};
}  // namespace df
