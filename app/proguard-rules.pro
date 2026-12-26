# Only unused code is removed. Names stay, so crash reports and the diagnostic log are readable.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# The log prints exception class names, and MediaCandidateResolver.isConnectionProblem checks
# the package of these: do not merge or drop them.
-keepnames class * extends java.lang.Throwable
-keep class okhttp3.internal.http2.StreamResetException
-keep class okhttp3.internal.http2.ConnectionShutdownException
