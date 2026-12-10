# Security: Shomer Files

This document applies to Shomer Files (`com.shomer.files`), not the upstream
Material Files release. When reporting a problem, include the Shomer Files
version and the Android or Shomer ROM version. Check whether it still occurs
on the newest available Shomer build.

## Network safety

- For sensitive transfers, prefer **WebDAV over HTTPS** with a certificate you
  trust for the server's hostname. Do not install an unfamiliar certificate
  authority to make a connection work. This build retains Android's system and
  user-installed certificate authorities for compatibility.
- **SFTP** encrypts traffic, but this build does not verify the server's SSH
  host key. Use it only over a trusted network or trusted VPN. Do not rely on
  it alone to confirm a server's identity.
- **Plain FTP and HTTP** do not encrypt passwords or file contents. Use them
  only on a trusted private network with non-sensitive files; avoid public
  Wi-Fi. Do not reuse an important account password for plain FTP.

### Built-in FTP server

The server is intended for legacy transfers on a trusted local network. The
default settings allow **anonymous login and writes when the server is
started**. They do not mean the server is always running. To reduce exposure:

1. Choose a dedicated folder containing only the files you intend to share.
2. Before starting the server, turn off anonymous login and write access unless
   the transfer needs them. If authentication is needed, use a unique password
   and remember that plain FTP still does not encrypt it.
3. Keep the server off public networks, do not expose it through router port
   forwarding, and stop it when the transfer is finished.

## Reporting a vulnerability

Use the repository's
[Security tab](https://github.com/Shomer-TCL/MaterialFiles/security) to find
**Report a vulnerability**, if private reporting is enabled. If it is not
available, ask the Shomer maintainer for a private reporting channel before
sharing details. Do not open a public issue containing the vulnerability or
sensitive data.

Include the affected version, device and Android version, which feature or
protocol is involved, the impact, and the minimum information needed to
understand the issue. Redact credentials, keys, private addresses, filenames,
and file contents from any screenshots or logs.
