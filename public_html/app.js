(() => {
  "use strict";

  const state = {
    manifest: null,
    banList: null,
    verifiedApkSha256: null,
    ecdsaKeyPair: null,
    lastAttestationPayload: null,
    lastAttestationSignatureB64: null,
    lastSealedEnvelope: null
  };

  const el = (id) => document.getElementById(id);

  function setBadge(id, text, tone) {
    const node = el(id);
    if (!node) return;
    node.textContent = text;
    node.className = `badge badge-${tone}`;
  }

  function bytesToHex(buffer) {
    const view = new Uint8Array(buffer);
    let out = "";
    for (let i = 0; i < view.length; i++) {
      out += view[i].toString(16).padStart(2, "0");
    }
    return out;
  }

  function bytesToBase64(bytes) {
    let bin = "";
    const arr = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
    for (let i = 0; i < arr.length; i++) {
      bin += String.fromCharCode(arr[i]);
    }
    return btoa(bin);
  }

  function base64ToBytes(b64) {
    const bin = atob(b64);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) {
      out[i] = bin.charCodeAt(i);
    }
    return out;
  }

  function randomHexNonce(byteLen = 16) {
    const buf = new Uint8Array(byteLen);
    crypto.getRandomValues(buf);
    return bytesToHex(buf);
  }

  async function computeDigests(arrayBuffer) {
    const [sha256Buf, sha512Buf] = await Promise.all([
      crypto.subtle.digest("SHA-256", arrayBuffer),
      crypto.subtle.digest("SHA-512", arrayBuffer)
    ]);
    return {
      sha256: bytesToHex(sha256Buf),
      sha512: bytesToHex(sha512Buf),
      byteSize: arrayBuffer.byteLength
    };
  }

  function evaluateBanAndManifest(sha256Hex, sha512Hex, byteSize) {
    const banList = state.banList || {};
    const manifest = state.manifest || {};
    const normalizedSha256 = String(sha256Hex || "").toLowerCase();

    const bannedEntries = Array.isArray(banList.bannedSha256) ? banList.bannedSha256 : [];
    const banHit = bannedEntries.find((entry) => {
      const digest = typeof entry === "string" ? entry : entry.sha256;
      return String(digest || "").toLowerCase() === normalizedSha256;
    });
    if (banHit) {
      return {
        ok: false,
        verdict: "BANNED_REFUSED",
        reason: typeof banHit === "string" ? "Digest listed in ban-list.json" : (banHit.reason || "Digest listed in ban-list.json")
      };
    }

    const minCode = Number(banList.minAllowedVersionCode || 1);
    if (manifest.versionCode && Number(manifest.versionCode) < minCode) {
      return {
        ok: false,
        verdict: "BANNED_DOWNGRADE_REFUSED",
        reason: `Manifest versionCode ${manifest.versionCode} < minAllowedVersionCode ${minCode}`
      };
    }

    if (Array.isArray(banList.bannedPackageIds) && banList.bannedPackageIds.includes(manifest.applicationId)) {
      return {
        ok: false,
        verdict: "BANNED_PACKAGE_ID",
        reason: `Application ID ${manifest.applicationId} is banned.`
      };
    }

    if (!manifest.sha256 || manifest.sha256.toLowerCase() !== normalizedSha256) {
      return {
        ok: false,
        verdict: "TAMPER_OR_MISMATCH",
        reason: `SHA-256 mismatch: expected ${manifest.sha256 || "unknown"}, observed ${normalizedSha256}`
      };
    }

    if (manifest.sha512 && sha512Hex && manifest.sha512.toLowerCase() !== sha512Hex.toLowerCase()) {
      return {
        ok: false,
        verdict: "SHA512_MISMATCH",
        reason: "SHA-512 verification failed."
      };
    }

    return {
      ok: true,
      verdict: "VERIFIED_NOT_BANNED",
      reason: `Matched manifest SHA-256 & SHA-512 (${byteSize.toLocaleString()} bytes) and cleared ban-list.json.`
    };
  }

  async function loadMetadata() {
    const hasSubtle = Boolean(window.crypto && window.crypto.subtle && window.isSecureContext !== false);
    if (window.crypto && window.crypto.subtle) {
      setBadge("webcryptoSupportBadge", "WEBCRYPTO_AVAILABLE", "ok");
    } else {
      setBadge("webcryptoSupportBadge", "WEBCRYPTO_REQUIRES_HTTPS", "danger");
    }

    try {
      const [manifestResp, banResp] = await Promise.all([
        fetch("swi-apk-manifest.json", { cache: "no-store" }),
        fetch("ban-list.json", { cache: "no-store" })
      ]);
      if (!manifestResp.ok) throw new Error(`Manifest HTTP ${manifestResp.status}`);
      if (!banResp.ok) throw new Error(`Ban list HTTP ${banResp.status}`);
      state.manifest = await manifestResp.json();
      state.banList = await banResp.json();

      el("factAppId").textContent = state.manifest.applicationId || "org.swi.universal";
      el("factVersion").textContent = `${state.manifest.versionName} (code ${state.manifest.versionCode}, ${state.manifest.buildType})`;
      el("factDevice").textContent = state.manifest.targetDevice || "Android 13 arm64-v8a";
      el("factSize").textContent = `${Number(state.manifest.byteSize || 0).toLocaleString()} bytes`;
      el("factSha256").textContent = state.manifest.sha256 || "UNKNOWN";
      el("factSha512").textContent = state.manifest.sha512 || "UNKNOWN";
      el("factMinVer").textContent = String(state.banList.minAllowedVersionCode ?? "UNKNOWN");

      setBadge("banStatusBadge", `MIN_VER_${state.banList.minAllowedVersionCode}_ACTIVE`, "ok");
      void hasSubtle;
    } catch (err) {
      el("hostedVerifyOutput").textContent = `Metadata fetch error: ${err.message}`;
      setBadge("banStatusBadge", "METADATA_UNAVAILABLE", "danger");
    }
  }

  async function verifyHostedApk() {
    if (!window.crypto || !window.crypto.subtle) {
      el("hostedVerifyOutput").textContent = "ERROR: window.crypto.subtle requires HTTPS (or localhost). Serve on Hostinger over HTTPS.";
      return;
    }
    const apkRel = state.manifest?.apkRelativePath || "downloads/swi-universal-latest.apk";
    const btn = el("verifyHostedApkBtn");
    btn.disabled = true;
    el("hostedVerifyOutput").textContent = `Fetching ${apkRel} and running WebCrypto SHA-256 / SHA-512...`;

    try {
      const resp = await fetch(apkRel, { cache: "no-store" });
      if (!resp.ok) throw new Error(`APK fetch failed with HTTP ${resp.status}`);
      const buf = await resp.arrayBuffer();
      const digests = await computeDigests(buf);
      const check = evaluateBanAndManifest(digests.sha256, digests.sha512, digests.byteSize);

      if (check.ok) {
        state.verifiedApkSha256 = digests.sha256;
        setBadge("apkVerifyBadge", "VERIFIED_NOT_BANNED", "ok");
        const link = el("verifiedDownloadLink");
        link.classList.remove("is-disabled");
        link.setAttribute("aria-disabled", "false");
        link.setAttribute("download", `swi-universal-v${state.manifest.versionName || "0.2.0"}.apk`);
      } else {
        setBadge("apkVerifyBadge", check.verdict, "danger");
      }

      el("hostedVerifyOutput").textContent = [
        `VERDICT : ${check.verdict}`,
        `DETAIL  : ${check.reason}`,
        `BYTES   : ${digests.byteSize}`,
        `SHA-256 : ${digests.sha256}`,
        `SHA-512 : ${digests.sha512}`
      ].join("\n");
    } catch (err) {
      setBadge("apkVerifyBadge", "FETCH_FAILED", "danger");
      el("hostedVerifyOutput").textContent = `Verification failed: ${err.message}`;
    } finally {
      btn.disabled = false;
    }
  }

  async function inspectLocalApkFile(event) {
    const file = event.target.files?.[0];
    if (!file) return;
    if (!window.crypto || !window.crypto.subtle) {
      el("localVerifyOutput").textContent = "ERROR: window.crypto.subtle requires HTTPS.";
      return;
    }
    setBadge("localApkBadge", "HASHING...", "warn");
    try {
      const buf = await file.arrayBuffer();
      const digests = await computeDigests(buf);
      const check = evaluateBanAndManifest(digests.sha256, digests.sha512, digests.byteSize);
      setBadge("localApkBadge", check.verdict, check.ok ? "ok" : "danger");
      if (check.ok) {
        state.verifiedApkSha256 = digests.sha256;
      }
      el("localVerifyOutput").textContent = [
        `FILE    : ${file.name} (${digests.byteSize.toLocaleString()} bytes)`,
        `VERDICT : ${check.verdict}`,
        `DETAIL  : ${check.reason}`,
        `SHA-256 : ${digests.sha256}`,
        `SHA-512 : ${digests.sha512}`
      ].join("\n");
    } catch (err) {
      setBadge("localApkBadge", "READ_ERROR", "danger");
      el("localVerifyOutput").textContent = `Local read error: ${err.message}`;
    }
  }

  function runBanGateSelfTest() {
    const fixtureHash = state.banList?.testFixtureBannedSha256 || "000000000000000000000000000000000000000000000000000000000000dead";
    const check = evaluateBanAndManifest(fixtureHash, "", 0);
    setBadge("localApkBadge", check.verdict, "danger");
    el("localVerifyOutput").textContent = [
      `TEST    : Synthetic Ban-List Fixture`,
      `INPUT   : ${fixtureHash}`,
      `VERDICT : ${check.verdict}`,
      `REASON  : ${check.reason}`
    ].join("\n");
  }

  async function generateAndSignAttestation() {
    if (!window.crypto || !window.crypto.subtle) {
      el("ecdsaOutput").textContent = "ERROR: window.crypto.subtle unavailable.";
      return;
    }
    try {
      const keyPair = await crypto.subtle.generateKey(
        { name: "ECDSA", namedCurve: "P-256" },
        true,
        ["sign", "verify"]
      );
      const pubJwk = await crypto.subtle.exportKey("jwk", keyPair.publicKey);
      const payloadObj = {
        schema: "swi.webcrypto.attestation/v1",
        applicationId: state.manifest?.applicationId || "org.swi.universal",
        apkSha256: state.verifiedApkSha256 || state.manifest?.sha256 || "UNVERIFIED",
        apkSha256VerifiedInBrowser: Boolean(state.verifiedApkSha256),
        operatorId: el("operatorInput").value.trim() || "operator@trustsmotion",
        targetDevice: el("deviceInput").value.trim() || "Samsung SM-A127F",
        nonce: randomHexNonce(16),
        issuedAtIso: new Date().toISOString()
      };
      const canonicalText = JSON.stringify(payloadObj);
      const encoded = new TextEncoder().encode(canonicalText);
      const sigBuf = await crypto.subtle.sign(
        { name: "ECDSA", hash: { name: "SHA-256" } },
        keyPair.privateKey,
        encoded
      );

      state.ecdsaKeyPair = keyPair;
      state.lastAttestationPayload = canonicalText;
      state.lastAttestationSignatureB64 = bytesToBase64(sigBuf);
      el("ecdsaVerifyBtn").disabled = false;
      setBadge("cryptoLabBadge", "ECDSA_SIGNED", "ok");

      el("ecdsaOutput").textContent = JSON.stringify({
        status: "SIGNED_CLIENT_SIDE",
        algorithm: "ECDSA-P256-SHA256",
        publicJwk: pubJwk,
        signatureBase64: state.lastAttestationSignatureB64,
        payload: payloadObj
      }, null, 2);
    } catch (err) {
      el("ecdsaOutput").textContent = `ECDSA signing error: ${err.message}`;
    }
  }

  async function verifyEcdsaAttestation() {
    if (!state.ecdsaKeyPair || !state.lastAttestationPayload || !state.lastAttestationSignatureB64) return;
    try {
      const valid = await crypto.subtle.verify(
        { name: "ECDSA", hash: { name: "SHA-256" } },
        state.ecdsaKeyPair.publicKey,
        base64ToBytes(state.lastAttestationSignatureB64),
        new TextEncoder().encode(state.lastAttestationPayload)
      );
      setBadge("cryptoLabBadge", valid ? "ECDSA_VERIFIED" : "ECDSA_INVALID", valid ? "ok" : "danger");
      el("ecdsaOutput").textContent = `INDEPENDENT VERIFICATION: ${valid ? "PASS (valid ECDSA P-256 SHA-256 signature)" : "FAIL"}\n\n` +
        el("ecdsaOutput").textContent;
    } catch (err) {
      el("ecdsaOutput").textContent = `ECDSA verify error: ${err.message}`;
    }
  }

  async function deriveAesKeyFromPassphrase(passphrase, saltBytes) {
    const keyMaterial = await crypto.subtle.importKey(
      "raw",
      new TextEncoder().encode(passphrase),
      { name: "PBKDF2" },
      false,
      ["deriveKey"]
    );
    return crypto.subtle.deriveKey(
      {
        name: "PBKDF2",
        salt: saltBytes,
        iterations: 100000,
        hash: "SHA-256"
      },
      keyMaterial,
      { name: "AES-GCM", length: 256 },
      false,
      ["encrypt", "decrypt"]
    );
  }

  async function sealEvidenceBundle() {
    const pass = el("sealPassphrase").value;
    if (!pass || pass.length < 8) {
      el("aesOutput").textContent = "Enter a passphrase of at least 8 characters to derive an AES-256-GCM key.";
      return;
    }
    try {
      const salt = crypto.getRandomValues(new Uint8Array(16));
      const iv = crypto.getRandomValues(new Uint8Array(12));
      const key = await deriveAesKeyFromPassphrase(pass, salt);
      const plaintextObj = {
        schema: "swi.hostinger.sealed_evidence/v1",
        applicationId: "org.swi.universal",
        apkSha256: state.verifiedApkSha256 || state.manifest?.sha256 || "UNKNOWN",
        operatorId: el("operatorInput").value.trim() || "operator@trustsmotion",
        sealedAtIso: new Date().toISOString()
      };
      const cipherBuf = await crypto.subtle.encrypt(
        { name: "AES-GCM", iv },
        key,
        new TextEncoder().encode(JSON.stringify(plaintextObj))
      );
      state.lastSealedEnvelope = {
        alg: "PBKDF2-SHA256-100K + AES-256-GCM",
        saltB64: bytesToBase64(salt),
        ivB64: bytesToBase64(iv),
        ciphertextB64: bytesToBase64(cipherBuf)
      };
      el("aesUnsealBtn").disabled = false;
      el("aesOutput").textContent = JSON.stringify(state.lastSealedEnvelope, null, 2);
    } catch (err) {
      el("aesOutput").textContent = `AES-GCM seal error: ${err.message}`;
    }
  }

  async function unsealEvidenceBundle() {
    if (!state.lastSealedEnvelope) return;
    const pass = el("sealPassphrase").value;
    try {
      const env = state.lastSealedEnvelope;
      const key = await deriveAesKeyFromPassphrase(pass, base64ToBytes(env.saltB64));
      const plainBuf = await crypto.subtle.decrypt(
        { name: "AES-GCM", iv: base64ToBytes(env.ivB64) },
        key,
        base64ToBytes(env.ciphertextB64)
      );
      const decoded = new TextDecoder().decode(plainBuf);
      el("aesOutput").textContent = `UNSEALED OK:\n${JSON.stringify(JSON.parse(decoded), null, 2)}`;
    } catch (err) {
      el("aesOutput").textContent = `Unseal failed (wrong passphrase or tampered ciphertext): ${err.message || "OperationError"}`;
    }
  }

  async function checkKelronmosGitHub() {
    const out = el("kelronmosOutput");
    out.textContent = "Querying https://api.github.com/users/Kelronmos/repos ...";
    try {
      const resp = await fetch("https://api.github.com/users/Kelronmos/repos?per_page=20&sort=updated", {
        headers: { Accept: "application/vnd.github+json" }
      });
      if (!resp.ok) throw new Error(`GitHub HTTP ${resp.status}`);
      const repos = await resp.json();
      const lines = repos.slice(0, 10).map(
        (r) => `${r.full_name} [${r.default_branch}] (${r.language || "Multi"}) updated ${r.updated_at}`
      );
      out.textContent = `Observed ${repos.length} public Kelronmos repo(s):\n` + lines.join("\n");
    } catch (err) {
      out.textContent = `GitHub query unreachable or rate-limited: ${err.message}`;
    }
  }

  document.addEventListener("DOMContentLoaded", () => {
    void loadMetadata();
    el("verifyHostedApkBtn").addEventListener("click", verifyHostedApk);
    el("localApkInput").addEventListener("change", inspectLocalApkFile);
    el("testBanGateBtn").addEventListener("click", runBanGateSelfTest);
    el("ecdsaSignBtn").addEventListener("click", generateAndSignAttestation);
    el("ecdsaVerifyBtn").addEventListener("click", verifyEcdsaAttestation);
    el("aesSealBtn").addEventListener("click", sealEvidenceBundle);
    el("aesUnsealBtn").addEventListener("click", unsealEvidenceBundle);
    el("checkKelronmosBtn").addEventListener("click", checkKelronmosGitHub);
  });
})();
