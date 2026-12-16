# SecondOS Network sign-in

The network sign-in app of SecondOS, a de-Googled operating system for smartwatches built from AOSP: it opens the sign-in page of a network behind a captive portal (a hotel's or a café's Wi-Fi) and closes by itself once the network lets the watch through. It replaces AOSP's CaptivePortalLogin. Kotlin, Jetpack Compose, Compose for Wear OS, Android's WebView. A privileged system app of the SecondOS image (`secondos-vendor`, `apps/portal`), signed with the platform key.

License: GPL-3.0 (`LICENSE`).
