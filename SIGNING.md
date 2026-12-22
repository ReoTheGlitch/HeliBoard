# Signing

The debug APKs in `apk/` are signed with the Winter Keyboard key (not in this repository, the owner keeps it).
To build an APK that installs over the existing app, put the key at `~/.android/debug.keystore`
(alias `androiddebugkey`, password `android`), or use the `DEBUG_KEYSTORE_BASE64` secret of the workflow.

Certificate SHA-256 of the key:
`BF:AF:69:86:9C:91:A3:9F:89:B0:04:6C:47:98:A3:EA:ED:69:53:A9:7D:F4:4A:57:1A:A8:77:E9:7F:E3:5D:9F`

Check an APK with `apksigner verify --print-certs <apk>`.
