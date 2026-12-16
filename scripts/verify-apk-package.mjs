#!/usr/bin/env node
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

const root = process.cwd();
const refreshMode = process.argv.includes("--refresh");

const publicHtmlDir = path.join(root, "public_html");
const downloadsDir = path.join(publicHtmlDir, "downloads");
const apkPath = path.join(downloadsDir, "swi-universal-latest.apk");
const manifestPath = path.join(publicHtmlDir, "swi-apk-manifest.json");
const banListPath = path.join(publicHtmlDir, "ban-list.json");
const sumsPath = path.join(publicHtmlDir, "SHA256SUMS.txt");

function hashFile(filePath, algo) {
  const h = crypto.createHash(algo);
  const data = fs.readFileSync(filePath);
  h.update(data);
  return { hex: h.digest("hex"), bytes: data.length };
}

if (!fs.existsSync(apkPath)) {
  console.error(`ERROR: APK not found at ${apkPath}. Run ./rebuild.sh or rebuild.bat first.`);
  process.exit(1);
}

const sha256Res = hashFile(apkPath, "sha256");
const sha512Res = hashFile(apkPath, "sha512");

let banList = {
  schema: "swi.ban_list/v1",
  minAllowedVersionCode: 2,
  bannedSha256: [],
  testFixtureBannedSha256: "000000000000000000000000000000000000000000000000000000000000dead"
};
if (fs.existsSync(banListPath)) {
  banList = JSON.parse(fs.readFileSync(banListPath, "utf8"));
}

const isBanned = Array.isArray(banList.bannedSha256) &&
  banList.bannedSha256.some((entry) => {
    const digest = typeof entry === "string" ? entry : entry.sha256;
    return String(digest || "").toLowerCase() === sha256Res.hex.toLowerCase();
  });

if (isBanned) {
  console.error(`REFUSED: APK SHA-256 ${sha256Res.hex} appears in ban-list.json!`);
  process.exit(2);
}

const nowIso = new Date().toISOString();

if (refreshMode || !fs.existsSync(manifestPath)) {
  const manifest = {
    schema: "swi.apk_manifest/v1",
    applicationId: "org.swi.universal",
    appName: "SWI Universal",
    versionName: "0.2.0",
    versionCode: 2,
    buildType: process.env.SWI_BUILD_TYPE || "debug",
    targetDevice: "Samsung SM-A127F (Android 13, arm64-v8a)",
    minSdk: 24,
    targetSdk: 36,
    apkRelativePath: "downloads/swi-universal-latest.apk",
    fileName: "swi-universal-latest.apk",
    byteSize: sha256Res.bytes,
    sha256: sha256Res.hex,
    sha512: sha512Res.hex,
    banListPath: "ban-list.json",
    generatedAtIso: nowIso,
    governanceNotice: "SHA-256 verification and Hostinger delivery never substitute for on-device Camera Verification or human JOE authority."
  };
  fs.writeFileSync(manifestPath, JSON.stringify(manifest, null, 2) + "\n", "utf8");
} else {
  const manifest = JSON.parse(fs.readFileSync(manifestPath, "utf8"));
  if (String(manifest.sha256 || "").toLowerCase() !== sha256Res.hex.toLowerCase()) {
    console.error(`MISMATCH: Expected SHA-256 ${manifest.sha256}, observed ${sha256Res.hex}`);
    process.exit(3);
  }
  if (Number(manifest.versionCode || 0) < Number(banList.minAllowedVersionCode || 1)) {
    console.error(`BAN VIOLATION: versionCode ${manifest.versionCode} < minAllowedVersionCode ${banList.minAllowedVersionCode}`);
    process.exit(4);
  }
}

const filesToHash = [
  "index.html",
  "styles.css",
  "app.js",
  ".htaccess",
  "ban-list.json",
  "swi-apk-manifest.json",
  "downloads/swi-universal-latest.apk"
].filter((rel) => fs.existsSync(path.join(publicHtmlDir, rel)));

const sumsText = filesToHash
  .map((rel) => `${hashFile(path.join(publicHtmlDir, rel), "sha256").hex}  ${rel}`)
  .join("\n") + "\n";

if (refreshMode || !fs.existsSync(sumsPath)) {
  fs.writeFileSync(sumsPath, sumsText, "utf8");
}

console.log(`VERIFIED OK: org.swi.universal APK (${sha256Res.bytes} bytes) sha256=${sha256Res.hex}`);
