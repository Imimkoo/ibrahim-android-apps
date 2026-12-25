# Ibrahim Android Apps

A private workspace for Ibrahim's Android customizations and reproducible build pipelines.

## Ibrahim VPN — current Android release

- **Installable APK:** [Ibrahim VPN 1.0.0](https://github.com/Imimkoo/ibrahim-android-apps/releases/download/ibrahim-vpn-v1.0.0/Ibrahim-VPN-1.0.0-Android.apk)
- **Release page:** https://github.com/Imimkoo/ibrahim-android-apps/releases/tag/ibrahim-vpn-v1.0.0
- **Source/integration:** `ibrahim-openvpn/`
- **Engine:** OpenVPN for Android, pinned source revision `aef23e179b7713ab919c5f904a473f4aa7f2edbe`
- **Package:** `com.ibrahim.vpn`
- **SHA-256:** `5182c964cb0115c6794081d3970cb1ee82e18b743426e7555560a7e8904dc191`

This app integrates the OpenVPN engine and a minimal Arabic UI. Server profiles and the current public VPNBook credentials are fetched at connection time. The public shared servers can be busy and may be blocked by individual websites; the app cannot guarantee that a service will accept a VPN exit IP.

## VK project

The VK project is maintained separately under `vk-zen/`, based on [PerfLite/VK-Zen](https://github.com/PerfLite/VK-Zen) v1.2.4 and licensed under GPL-3.0. Upstream notices and license are preserved. Custom changes are tracked separately from the upstream baseline.
