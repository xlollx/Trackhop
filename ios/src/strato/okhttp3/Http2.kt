package okhttp3.internal.http2

/** OkHttp's own words of HTTP/2: never thrown here, the engine only asks whether one was. */
class ConnectionShutdownException : java.io.IOException()
enum class ErrorCode { NO_ERROR, REFUSED_STREAM, CANCEL }
class StreamResetException(val errorCode: ErrorCode) : java.io.IOException("stream was reset: $errorCode")
