# Preserve enum names/valueOf for SQLite persistence (EventType / SessionKind).
-keepclassmembers enum com.wuyi.jianzhi.core.engine.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

