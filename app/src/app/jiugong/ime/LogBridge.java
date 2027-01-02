package app.jiugong.ime;

/** Process-local handoff between the Application and the input service. */
final class LogBridge {
    private static volatile LogSink sink;
    static void set(LogSink value) { sink = value; }
    static LogSink current() { return sink; }
}
