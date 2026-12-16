#!/usr/bin/env bash
set -euo pipefail

# Hostinger deployment & verification helper for SWI Universal (public_html/)
# Requires environment variables supplied securely at runtime (never hardcoded):
#   HOSTINGER_API_TOKEN  - optional Hostinger API bearer token for domain/account status lookup
#   HOSTINGER_FTP_HOST   - FTP/FTPS host (e.g. ftp.yourdomain.com)
#   HOSTINGER_FTP_USER   - FTP username
#   HOSTINGER_FTP_PASS   - FTP password

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT_DIR"

echo "[1/3] Verifying public_html/ package integrity & BAN list before upload..."
node ./scripts/verify-apk-package.mjs
(cd public_html && sha256sum -c SHA256SUMS.txt)

if [[ -n "${HOSTINGER_API_TOKEN:-}" ]]; then
  echo "[2/3] Querying Hostinger API websites endpoint..."
  HTTP_CODE="$(curl -sS -o /tmp/hostinger_sites.json -w '%{http_code}' \
    -H "Authorization: Bearer ${HOSTINGER_API_TOKEN}" \
    -H "Accept: application/json" \
    "https://developers.hostinger.com/api/hosting/v1/websites" || echo "000")"
  echo "Hostinger API HTTP status: ${HTTP_CODE}"
else
  echo "[2/3] HOSTINGER_API_TOKEN not set; skipping optional Hostinger API preflight."
fi

if [[ -n "${HOSTINGER_FTP_HOST:-}" && -n "${HOSTINGER_FTP_USER:-}" && -n "${HOSTINGER_FTP_PASS:-}" ]]; then
  if command -v lftp >/dev/null 2>&1; then
    echo "[3/3] Mirroring public_html/ to Hostinger via FTPS..."
    lftp -u "${HOSTINGER_FTP_USER},${HOSTINGER_FTP_PASS}" "${HOSTINGER_FTP_HOST}" <<'EOF'
set ssl:verify-certificate yes
mirror -R --delete --verbose public_html /public_html
bye
EOF
  else
    echo "ERROR: lftp is required for automated FTPS upload, or upload public_html/ in Hostinger File Manager." >&2
    exit 1
  fi
else
  echo "[3/3] Upload complete contents of ./public_html/ into your Hostinger domain public_html/ folder (via hPanel File Manager or FTPS)."
fi
