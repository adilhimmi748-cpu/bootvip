# BootVIP Vision — Shizuku Next connection update

This update adds a real Shizuku API integration:
- ShizukuProvider registered in the manifest.
- Shizuku Next Binder received/dead listeners.
- Live Binder check with `pingBinder()`.
- Permission state check and request callback.
- Status refresh when the Binder reconnects.

Dependency: Shizuku API/provider 13.1.5. Shizuku Next must expose the compatible Shizuku API.
The permission is granted/revoked by Shizuku Next; this app cannot force an "always allow" choice.
If the manager offers a persistent/always authorization option, choose it in that manager's prompt.

The existing YOLO capture pipeline remains detection-only. This build does not inject taps or
automated target-following swipes into other apps/games. For a game you own, implement an
in-process input/gameplay bridge inside that game rather than global touch injection.

Build:
`gradle --no-daemon :app:assembleDebug`
