# No reflection, no serialization, no JNI: the default optimize rules are sufficient.
# Strip all android.util.Log calls from release builds so that file names can
# never end up in logcat.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
}
