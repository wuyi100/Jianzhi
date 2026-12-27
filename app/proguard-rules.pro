# Keep enum names/valueOf used for SQLite text persistence in core:engine / core:data.
-keepclassmembers enum com.wuyi.jianzhi.core.engine.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep model classes referenced cleanly under R8 fullMode.
-keep class com.wuyi.jianzhi.core.engine.EventType { *; }
-keep class com.wuyi.jianzhi.core.engine.SessionKind { *; }

# Suppress optional ML Kit / Play Services missing class warnings if any.
-dontwarn com.google.errorprone.annotations.**

