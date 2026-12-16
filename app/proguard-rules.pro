# The sign-in app's R8 rules. The libraries (Wear Compose) bring their own.

# :system calls Android 11's system API compiled against the framework's headers (owner's D16, as Settings): methods the
# public android.jar R8 sees doesn't have, on classes it does have (CaptivePortal, Network, NetworkCapabilities), so no
# class is missing and nothing needs -dontwarn. Nothing here implements a system-only interface (that would need keeping
# by name: Settings' WifiActionListener lesson).

# Stack traces stay readable enough to report
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Reproducible builds (as the launcher): R8 9.5 narrows the Continuation parameter of these two methods to
# ContinuationImpl in some runs and not in others (a race between its threads), and classes.dex
# changes with it. Kept as written, they come out the same every time.
-keep class kotlinx.coroutines.flow.FlowKt__LimitKt {
    *** *emitAbort*(...);
}
