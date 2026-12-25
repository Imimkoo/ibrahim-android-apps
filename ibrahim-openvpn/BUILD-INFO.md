# Build inputs

- OpenVPN for Android source pinned at `aef23e179b7713ab919c5f904a473f4aa7f2edbe`.
- Variant: `UiOvpn23Release`.
- Application ID: `com.ibrahim.vpn`.
- Release version: `1.0.2`.

- CI task: `assembleUiOvpn23Release` (the upstream source does not expose the previous release unit-test task name).

Hotfix 1.0.2: disable an IPv6 default route for IPv4-only VPNBook profiles, preserve VPNBook DNS as primary, append tunnel-routed IPv4 DNS fallbacks (1.1.1.1 and 8.8.8.8), and retain IP/DNS reachability checks with automatic endpoint/protocol failover.
