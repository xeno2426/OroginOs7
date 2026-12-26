# Fixed Debug Keystore

`debug.keystore` is intentionally committed to this **private** repository so every Codespace build signs the sideloaded APK with the exact same certificate. That allows upgrading over previous installs on the Redmi 9i without uninstalling or losing launcher layout/settings.

- **Alias**: `lumenhome-debug`
- **Store / Key Password**: `lumenhome-debug`
- **Warning**: Do **not** use this keystore for public Play Store or production releases.
