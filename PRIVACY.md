# Privacy: Shomer Files

This document applies to the Shomer build of Files (`com.shomer.files`), a
fork of Material Files for keypad phones. It does not describe the upstream
app or other apps in the Shomer ROM.

## Analytics and crash reporting

This build does not include Firebase Analytics, Firebase Crashlytics, or the
upstream Google Play services check. Files does not send analytics or crash
reports to the Shomer project. Device logs and third-party services you
connect are separate from that.

## Files and saved connections

- Files reads and writes the local files you browse, edit, copy, or open.
  Local browsing is limited to shared user storage and attached storage
  volumes. The app needs storage access for this work and does not require root.
- Files stores preferences and saved server connection details on the device.
  Depending on the connection, these details can include hostnames, usernames,
  and authentication material. Remove saved connections you no longer need.
  Android backup is permitted for the app; actual backup behavior depends on
  your device and backup settings.
- When you open a saved remote location, Files talks to that server. The server
  can receive connection and authentication information and the data you
  transfer. Opening a remote folder or preview can also make network requests.
- The built-in FTP server makes the configured directory available to network
  clients while it is running. Plain FTP is unencrypted. When the server is
  started with fresh defaults, it allows anonymous login and writes. See
  [network safety guidance](SECURITY.md#network-safety).
- If you open or share a file with another app, that app may receive access to
  it. If you explicitly copy an FTP password, it goes to the system clipboard.

## Questions and reports

For a general question about the Shomer build, use the
[Shomer Files repository](https://github.com/Shomer-TCL/MaterialFiles). Do not
post files, passwords, keys, private paths, or full device logs publicly. For a
possible vulnerability, see [private reporting](SECURITY.md#reporting-a-vulnerability).
