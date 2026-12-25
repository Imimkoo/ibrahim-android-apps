# Build inputs

- OpenVPN for Android source pinned at `aef23e179b7713ab919c5f904a473f4aa7f2edbe`.
- Variant: `UiOvpn23Release`.
- Application ID: `com.ibrahim.vpn`.
- Release version: `1.0.1`.

- CI task: `assembleUiOvpn23Release` (the upstream source does not expose the previous release unit-test task name).

Hotfix 1.0.1: respect VPNBook pushed DNS, add all published country endpoints, and run an IP/DNS reachability check with automatic endpoint/protocol failover.
