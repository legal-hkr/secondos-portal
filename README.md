# SecondOS Network sign-in

The network sign-in app of SecondOS, a de-Googled operating system for smartwatches built from AOSP. When a Wi-Fi network requires signing in on a web page (a captive portal, common in hotels and cafés), the app opens that page on the watch and closes on its own once the network grants access. It replaces AOSP’s CaptivePortalLogin.

Written in Kotlin, with screens in Jetpack Compose (Compose for Wear OS) and Android’s WebView for the page. It is a privileged system app of the SecondOS image (`secondos-vendor`, `apps/portal`), signed with the platform key.

License: GPL-3.0 (`LICENSE`).
