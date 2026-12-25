# Ibrahim VPN

A one-screen Android VPN client built on the open-source OpenVPN for Android engine.

## Product behavior

- Choose United States, Canada, United Kingdom, Germany, or France.
- Tap Connect. The app downloads a current OpenVPN profile from VPNBook's published profile endpoint.
- The current shared VPNBook username/password are retrieved at connection time; credentials are not hardcoded into the APK.
- The client tries the country's listed server endpoints and connection transports in order (TCP 443, TCP 80, UDP 53, UDP 25000) when the OpenVPN engine reports an exit before connection.
- OpenVPN's native Android VpnService is embedded; a separate OpenVPN app is not required.
- The profile is stored through the upstream OpenVPN profile manager.

## Important limits

This first integrated build uses VPNBook public shared servers. They can be busy, their addresses and credentials can change, and websites may classify their IP ranges as VPN/datacenter addresses. A successful tunnel does not guarantee that TextNow or another service will accept the address or registration. No application can promise universal VPN invisibility.

The app does not include an independent paid/private server network. VPNBook is the network operator for the included public endpoints; it can observe connection metadata and any traffic that is not protected by end-to-end encryption. This client itself does not add advertisements or third-party analytics.

The app attempts to use IPv6 default routing and Cloudflare DNS in the OpenVPN profile. Android's system-level "Block connections without VPN" lockdown is controlled by Android and must be enabled by the user in system VPN settings if strict fail-closed behavior is required.

## Source and licensing

The OpenVPN engine is based on [OpenVPN for Android](https://github.com/schwabe/ics-openvpn), distributed under GPL-2.0 with additional terms. The original upstream license and notices are preserved in the upstream source checkout used by the build workflow. The Ibrahim UI/provider integration is in `overlay/MainActivity.kt`.

## Build

GitHub Actions checks out the OpenVPN source and its submodules, applies the Ibrahim overlay and builds the `UiOvpn23` release APK. The APK is published as a GitHub Release asset.

## 1.0.1 connectivity hotfix

- Do not hard-code Cloudflare DNS; preserve DNS pushed by the selected VPNBook server.
- Explicitly keep full IPv4 routing and server-pushed routes enabled.
- Include both published server hosts for each supported country.
- Refresh rotating VPNBook credentials from its current static page, with the main page as fallback.
- After the OpenVPN handshake, probe both an IP route and DNS resolution. If data or DNS fails, automatically disconnect and try the next server/transport rather than reporting a healthy connection.
