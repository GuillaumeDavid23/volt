#pragma once

#include <algorithm>
#include <cstdint>

namespace df
{
// Volt: chooses between 60 and 30 frames per second while the map follows the car. A steady 30 looks better than an
// irregular 45, and it heats the device less, so 60 is kept only while frames are ready in time.
class FollowFrameRate
{
public:
  static double constexpr kFastFrameSec = 1.0 / 60.0;
  static double constexpr kSlowFrameSec = 1.0 / 30.0;

  double GetFrameTime() const { return m_isFast ? kFastFrameSec : kSlowFrameSec; }

  // |workSec| is the time that the frame took, without the pause that keeps the frame rate.
  void OnFrame(double workSec)
  {
    // One long frame, for example when new tiles come, is not a slow device.
    m_averageSec += (std::min(workSec, 2.0 * kSlowFrameSec) - m_averageSec) / kAveragedFrames;
    ++m_frames;

    if (m_isFast)
    {
      if (m_frames >= kFramesToSlowDown && m_averageSec > kTooSlowSec)
        Switch(false);
    }
    else if (m_frames >= m_framesToSpeedUp && m_averageSec < kEasySec)
    {
      // A device that comes back here soon waits longer and longer before the next attempt.
      m_framesToSpeedUp = std::min(m_framesToSpeedUp * 2, kMaxFramesToSpeedUp);
      Switch(true);
    }
  }

private:
  static uint32_t constexpr kAveragedFrames = 30;
  static uint32_t constexpr kFramesToSlowDown = 90;
  static uint32_t constexpr kMinFramesToSpeedUp = 10 * 30;       // 10 seconds.
  static uint32_t constexpr kMaxFramesToSpeedUp = 10 * 60 * 30;  // 10 minutes.
  // The display makes a frame wait up to 1 / 60 s, so only a longer frame is late.
  static double constexpr kTooSlowSec = 1.25 * kFastFrameSec;
  static double constexpr kEasySec = 0.75 * kFastFrameSec;

  void Switch(bool isFast)
  {
    m_isFast = isFast;
    m_frames = 0;
    m_averageSec = isFast ? 0.0 : kSlowFrameSec;
  }

  bool m_isFast = true;
  double m_averageSec = 0.0;
  uint32_t m_frames = 0;
  uint32_t m_framesToSpeedUp = kMinFramesToSpeedUp;
};
}  // namespace df
