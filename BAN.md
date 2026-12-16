# SWI Universal Ban & Revocation Policy (`org.swi.universal`)

**Governing Rule:** `PROVEN != SEALED != AUTHORIZED`. A banned, downgraded, unsigned, or hash-mismatched APK or Web asset must be refused at both the Hostinger edge (`.htaccess`) and client browser (`ban-list.json` checked via `window.crypto.subtle`).

## 1. Client Web Cryptography Ban Checks (`public_html/ban-list.json`)
1. **Downgrade Ban (`minAllowedVersionCode`)**: Any APK with `versionCode < 2` is banned from installation prompts on the Hostinger portal.
2. **Digest Ban (`bannedSha256`)**: Any APK whose `SHA-256` matches an entry in `bannedSha256` is marked `BANNED_REFUSED` and blocked from verified download.
3. **Manifest Mismatch**: If the live downloaded `.apk` bytes do not match `swi-apk-manifest.json`'s `sha256` and `sha512` computed via `crypto.subtle.digest`, the installer refuses verification.
4. **Revoked Signing Certificate Ban**: Untrusted or compromised certificate fingerprints listed in `bannedSignerSha256` are flagged as compromised.

## 2. Hostinger Web Edge Ban Rules (`public_html/.htaccess`)
- Blocks all HTTP access to `.env*`, `.git*`, `*.keystore*`, `*.jks`, `*.bak`, `*.sql`, `*.log`, `node_modules`, and secret configuration paths (`403 Forbidden`).
- Disables directory browsing (`Options -Indexes`).
- Enforces HTTPS, HSTS, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, and Content Security Policy (`default-src 'self'`).
- Sets strict `.apk` MIME type (`AddType application/vnd.android.package-archive .apk`) so Android browsers download `swi-universal-latest.apk` directly without `.zip` mangling.
- Blocks automated exploit scanners (`sqlmap`, `nikto`, `nessus`, `acunetix`, `masscan`, `zgrab`, `dirbuster`) at Apache rewrite level (`403 Forbidden`).
