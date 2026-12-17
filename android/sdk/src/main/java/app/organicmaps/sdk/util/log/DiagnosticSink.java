package app.organicmaps.sdk.util.log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/// Volt: local crash diagnostics hook. Receives the native log lines (WARNING and above) and the rendering
/// lifecycle events, so the cause of a native abort is kept on the phone. Without a receiver every call is a
/// no-op. The receiver runs on the logging thread right before a Debug native abort: it must be fast,
/// thread-safe and never throw.
public final class DiagnosticSink
{
  public interface Receiver
  {
    void onNativeLog(int priority, @NonNull String thread, @NonNull String message);

    void onEvent(@NonNull String event);

    void onState(@NonNull String key, @NonNull String value);
  }

  @Nullable
  private static volatile Receiver sReceiver;

  private DiagnosticSink() {}

  public static void setReceiver(@Nullable Receiver receiver)
  {
    sReceiver = receiver;
  }

  static void nativeLog(int priority, @NonNull String message)
  {
    final Receiver receiver = sReceiver;
    if (receiver != null)
      receiver.onNativeLog(priority, Thread.currentThread().getName(), message);
  }

  public static void event(@NonNull String event)
  {
    final Receiver receiver = sReceiver;
    if (receiver != null)
      receiver.onEvent(event);
  }

  public static void state(@NonNull String key, @NonNull String value)
  {
    final Receiver receiver = sReceiver;
    if (receiver != null)
      receiver.onState(key, value);
  }
}
