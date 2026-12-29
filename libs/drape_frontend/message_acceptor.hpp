#pragma once

#include "drape_frontend/message_queue.hpp"

#include "drape/pointers.hpp"

#ifdef DRAPE_QUEUE_TRACE
#include "base/timer.hpp"

#include <string>
#include <string_view>
#include <vector>
#endif

namespace df
{
class Message;

// Volt: each waiting tile keeps its graphics memory. Without a limit, a slow renderer reaches the maximal number of
// memory blocks of the device and the app stops.
inline size_t constexpr kMaxWaitingMessages = 500;

#ifdef DRAPE_QUEUE_TRACE
// Keep individual log records below Android's logcat limit while preserving a complete snapshot.
std::vector<std::string> FormatMessageQueueTrace(MessageQueue::TraceSnapshot const & trace, std::string_view renderer,
                                                 uint64_t sample);
#endif

class MessageAcceptor
{
protected:
  MessageAcceptor() = default;
  virtual ~MessageAcceptor() = default;

  virtual void AcceptMessage(ref_ptr<Message> message) = 0;

  /// Must be called by subclass on message target thread
  bool ProcessSingleMessage(bool waitForMessage = true);

  /// Volt: accepts the messages, in their order, up to the last one of this type that waits now.
  void ProcessMessagesUpTo(Message::Type type);
  /// Volt: accepts the oldest messages until no more than this number waits.
  void ProcessMessagesOver(size_t maxWaiting);

  void CancelMessageWaiting();

  void CloseQueue();

#ifdef DEBUG_MESSAGE_QUEUE
  bool IsQueueEmpty() const;
  size_t GetQueueSize() const;
#endif

  void PostMessage(drape_ptr<Message> && message, MessagePriority priority);

  void EnableMessageFiltering(MessageQueue::FilterMessageFn && filter);
  void DisableMessageFiltering();
  void InstantMessageFilter(MessageQueue::FilterMessageFn && filter);

#ifdef DRAPE_QUEUE_TRACE
  // Called on the receiving thread; reports cumulative counters at most once per second.
  void TraceMessageQueue(std::string_view renderer);
#endif

private:
  friend class ThreadsCommutator;

  MessageQueue m_messageQueue;
#ifdef DRAPE_QUEUE_TRACE
  base::Timer m_queueTraceTimer;
  uint64_t m_queueTraceSample = 0;
#endif
};
}  // namespace df
