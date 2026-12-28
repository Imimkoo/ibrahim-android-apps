# Ibrahim Android Apps

Public workspace for Ibrahim's Android customizations and reproducible build pipelines.

## Ibrahim Android Lab

- **Lab guide:** [android-lab/README.md](android-lab/README.md)
- **Automated workflow:** [Android Lab — Build, install and smoke test](.github/workflows/android-lab.yml)
- Every new job JSON under `android-lab/jobs/` triggers a build/install/launch smoke test on an Android emulator.
- Successful tests publish a downloadable APK prerelease with SHA-256 and emulator diagnostics; failed runs upload logs and screenshots as workflow artifacts.

## Ibrahim VPN — current Android release

- **Installable APK:** [Ibrahim VPN 1.0.2](https://github.com/Imimkoo/ibrahim-android-apps/releases/download/ibrahim-vpn-v1.0.2/Ibrahim-VPN-1.0.2-Android.apk)
- **Release page:** https://github.com/Imimkoo/ibrahim-android-apps/releases/tag/ibrahim-vpn-v1.0.2
- **Source/integration:** `ibrahim-openvpn/`
- **Engine:** OpenVPN for Android, pinned source revision `aef23e179b7713ab919c5f904a473f4aa7f2edbe`
- **Package:** `com.ibrahim.vpn`
- **SHA-256:** `1b6a9579563ba85f56347ade53c78d5eb825527956fd4985fdbe50fcdd5d1b2f`

This app integrates the OpenVPN engine and a minimal Arabic UI. Server profiles and current public VPNBook credentials are fetched at connection time. Version 1.0.2 disables the IPv6 default route for IPv4-only profiles and retains VPNBook DNS as primary while appending IPv4 DNS fallbacks inside the tunnel. The public shared servers can be busy or have upstream egress limitations; a successful build or tunnel handshake cannot guarantee every server will pass Internet traffic.

## VK project

The VK project is maintained separately under `vk-zen/`, based on [PerfLite/VK-Zen](https://github.com/PerfLite/VK-Zen) v1.2.4 and licensed under GPL-3.0. Upstream notices and license are preserved. Custom changes are tracked separately from the upstream baseline.
