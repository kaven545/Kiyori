/*
 * Host-only FFmpegKit bridge harness.
 *
 * The Android field failure happens only after FFmpeg 9 starts its scheduler
 * workers. This executable keeps the r3 fftools9 bridge and worker binding
 * unchanged while replacing JNI/session-map dependencies with deterministic
 * host stubs. If it fails under ASan/UBSan, the native bridge itself is enough
 * to reproduce the process death; if it passes, Android/JNI-specific state
 * remains necessary to explain the field crash.
 */

#include <stdarg.h>
#include <stdatomic.h>

#include "libavutil/log.h"

#include "ffmpegkit_bridge.h"

__thread long globalSessionId;
atomic_int redirectionEnabled;

void cancelSession(long session_id);
int cancelRequested(long session_id);
void ffmpegkit_log_callback_function(void *ptr,
                                     int level,
                                     const char *format,
                                     va_list vargs);

void cancelSession(long session_id)
{
    (void)session_id;
}

int cancelRequested(long session_id)
{
    (void)session_id;
    return 0;
}

void ffmpegkit_log_callback_function(void *ptr,
                                     int level,
                                     const char *format,
                                     va_list vargs)
{
    av_log_default_callback(ptr, level, format, vargs);
}

void show_help_default_ffprobe(const char *opt, const char *arg)
{
    (void)opt;
    (void)arg;
}

int main(int argc, char **argv)
{
    globalSessionId = 1;
    return ffmpeg_execute(argc, argv);
}
