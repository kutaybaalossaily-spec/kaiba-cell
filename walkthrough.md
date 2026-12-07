# Security Summary

**Reviewed Files**: 26
**Issues Resolved**: 5

### Issues Resolved
| Area | File | Line | What Was Happening | Impact | Status | How It Was Fixed |
|---|---|---|---|---|---|---|
| Plaintext Fallback in Encrypted DataStore | `app/src/main/java/com/example/data/DecentralizedRepository.kt` | 444 | `encryptNonEmpty` fell back to `.ifBlank { plaintext }` if encryption returned empty, and private key / TURN credential writes could store empty strings on failure. | High | Fixed | Replaced plaintext fallback with fail-closed `requireEncrypted` checks in both `DecentralizedRepository` and `SubscriberRepository` so sensitive DataStore transactions abort rather than writing unencrypted or blank secrets. |
| Cloud Backup & Device Transfer Exposure | `app/src/main/res/xml/backup_rules.xml` | 8 | Backup rules and Android 12+ data extraction rules left sensitive DataStore preference files and local media directories eligible for cloud backup and device transfer. | Medium | Fixed | Added explicit `<exclude>` directives for `datastore/mirsal_decentralized.preferences_pb`, `datastore/mirsal_subscribers.preferences_pb`, `.kaiba_storage_master.key`, `mirsal_workspace.json`, `mirsal_workspace.tmp`, `attachments`, `voice_notes`, and `group_avatars` across `backup_rules.xml` and `data_extraction_rules.xml`. |
| Unvalidated LAN WebSocket Upgrade Headers | `app/src/main/java/com/example/signaling/SignalingTransport.kt` | 1102 | `LocalLanWebSocketServer.performHandshake` checked only `Sec-WebSocket-Key` without verifying the `GET` request line, `Upgrade: websocket`, `Connection: Upgrade`, or non-blank key bounds. | Low | Fixed | Enforced explicit HTTP `GET` request-line validation, `Upgrade: websocket`, `Connection: upgrade`, and non-blank bounded `Sec-WebSocket-Key` verification before returning HTTP 101. |
| Null String Coercion & Unbounded Backup Import | `app/src/main/java/com/example/service/KaibaCellEngine.kt` | 6241 | Backup restore previously allowed arbitrary-size JSON input, unchecked array lengths, raw `optBoolean`, and `optString` fields that turned JSON `null` into `"null"`. | Low | Fixed | Enforced a 25 MB backup payload cap, bounded subscriber restoration to 1,000 entries, and switched all profile and subscriber fields to `safeString` and `safeBoolean`. |
| Local Attachment Path Confinement | `app/src/main/java/com/example/data/WorkspaceRepository.kt` | 95 | `copyUriToLocalAttachment` relied on character replacement of the ContentResolver display name without trimming leading/trailing dots, length bounds, or verifying canonical containment under `attachmentsDir`. | Medium | Fixed | Added `.trim('.').take(80).ifBlank { "file" }` normalization and a canonical path prefix check against `attachmentsDir.canonicalPath + File.separator` before writing bytes. |

### Safeguards Verified
| Area | File | How It's Protected |
|---|---|---|
| Encrypted On-Device Secrets | `app/src/main/java/com/example/crypto/SecureStorageCrypto.kt` | Sensitive DataStore records (identity private keys, TURN credentials, contacts, blocked peers, PIN hashes, subscriber codes, active cell key) are encrypted with AES-256-GCM backed by Android Keystore (with invalidated-alias regeneration and private `noBackupFilesDir` AES-256 fallback) and fail closed on tampering or cipher errors. |
| Decentralized Identity & Signature Checks | `app/src/main/java/com/example/signaling/DecentralizedMeshSignaling.kt` | Incoming mesh relay payloads must supply a valid public key matching the SHA-256 `peerId` fingerprint and pass ECDSA signature verification before deduplication or processing, with bounded 1 MB packet / 2 MB buffer caps. |
| Inbound Transfer Bounds | `app/src/main/java/com/example/webrtc/WebRtcEngine.kt` | Chunked file reassembly enforces cumulative size caps (`MAX_FILE_BYTES`), chunk count bounds, `JsonSafetyExtensions` null-safe parsing, and `InboundPayloadSanitizer` filename sanitization. |
| Lifecycle, Service & Watchdog Teardown | `app/src/main/java/com/example/service/CommunicationKeepAliveService.kt` | Locking the room, destroying the Activity/engine, or stopping keep-alive cancels active coroutine timers, dismisses floating call overlays, stops the foreground service cleanly without polling wakeups, and releases WebRTC audio/wake/Wi-Fi locks. |

## PoC Verification

### Plaintext Fallback in Encrypted DataStore

#### Summary
| Field | Value |
|---|---|
| Issue Type | Fail-Open Credential Persistence |
| Impact | High |
| Affected Files | `app/src/main/java/com/example/data/DecentralizedRepository.kt:444`, `app/src/main/java/com/example/data/SubscriberRepository.kt:235` |
| Test Scenario | Repository write attempted when AES-256-GCM cipher initialization fails (`SecretKey` unavailable) |

#### How It Was Fixed
Replaced `encryptNonEmpty`'s `.ifBlank { plaintext }` fallback and raw `crypto.encrypt(...)` calls across both `DecentralizedRepository` and `SubscriberRepository` with `requireEncrypted(...)`, which asserts ciphertext non-emptiness and `ENCv1:` envelope framing before DataStore mutation commits.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Caller invokes `saveAppLockSettings`, `upsertContact`, `getOrCreateIdentity`, or `resetDefaults` | Plaintext secret enters `requireEncrypted` |
| 2 | Simulated Keystore failure returns empty ciphertext from `crypto.encrypt(...)` | `check(encrypted.isNotBlank() && crypto.isEncrypted(encrypted))` triggers `IllegalStateException` |
| 3 | DataStore transaction aborts prior to persisting any preference key | **Handled Safely (No Plaintext Written)** |

#### Conclusion
**Fix Verified** - Verified by Robolectric unit test `repositories fail closed instead of storing plaintext secrets when encryption fails` in `MirsalCoreTest.kt`.

### Cloud Backup & Device Transfer Exclusion

#### Summary
| Field | Value |
|---|---|
| Issue Type | Sensitive Storage Backup Exposure |
| Impact | Medium |
| Affected Files | `app/src/main/res/xml/backup_rules.xml`, `app/src/main/res/xml/data_extraction_rules.xml` |
| Test Scenario | Android Auto Backup or Device-to-Device transfer inspects app `filesDir` and DataStore artifacts |

#### How It Was Fixed
Configured explicit `<exclude domain="file" ... />` entries for both encrypted DataStore files (`mirsal_decentralized.preferences_pb`, `mirsal_subscribers.preferences_pb`), workspace snapshots, and media folders (`attachments`, `voice_notes`, `group_avatars`) across `<full-backup-content>`, `<cloud-backup>`, and `<device-transfer>`.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | System backup agent evaluates `AndroidManifest.xml` `fullBackupContent` and `dataExtractionRules` | Loads `backup_rules.xml` and `data_extraction_rules.xml` |
| 2 | Rules match `datastore/mirsal_*.preferences_pb`, `mirsal_workspace.json`, and local media directories | Files are excluded from cloud backup and device transfer bundles |

#### Conclusion
**Fix Verified** - Device-bound private keys, credentials, and conversation media remain strictly on-device.

### Unvalidated LAN WebSocket Upgrade Headers

#### Summary
| Field | Value |
|---|---|
| Issue Type | Missing Protocol Upgrade Header Validation |
| Impact | Low |
| Affected File | `app/src/main/java/com/example/signaling/SignalingTransport.kt:1102` |
| Test Scenario | Non-WebSocket HTTP request or forged empty `Sec-WebSocket-Key` sent to `LocalLanWebSocketServer` |

#### How It Was Fixed
Added strict validation requiring a `GET ... HTTP/...` request line, `Upgrade: websocket`, `Connection: upgrade`, and a non-blank bounded `Sec-WebSocket-Key` header before upgrading the socket with HTTP 101.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Client opens TCP connection to `LocalLanWebSocketServer` and sends HTTP headers | `performHandshake` parses header lines safely within 64-line / 4096-byte bounds |
| 2 | Missing `Upgrade: websocket`, `Connection: upgrade`, `GET`, or empty key is checked | Function returns `false` and closes the socket immediately |

#### Conclusion
**Fix Verified** - Invalid HTTP requests cannot complete a WebSocket upgrade handshake.

### Null String Coercion & Unbounded Backup Import

#### Summary
| Field | Value |
|---|---|
| Issue Type | Improper Null Handling & Unbounded Import Decoding |
| Impact | Low |
| Affected File | `app/src/main/java/com/example/service/KaibaCellEngine.kt:6241` |
| Test Scenario | Oversized backup JSON or JSON containing `"displayName": null` and `{"code": null, "isVip": null}` |

#### How It Was Fixed
Added a 25 MB input guard, capped subscriber array restoration to 1,000 items, and replaced `optString`/`optBoolean` calls in `importFullBackupJson` with `safeString` and `safeBoolean`.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Oversized backup payload enters `importFullBackupJson` | Rejected immediately before JSON parsing |
| 2 | Valid-size backup with explicit `null` fields hits `safeString(...)` / `safeBoolean(...)` | `isNull(key)` / `JSONObject.NULL` check intercepts `null` cleanly without `"null"` coercion |

#### Conclusion
**Fix Verified** - Verified by `MirsalCoreTest.kt` `json safety accessors return fallbacks instead of literal null strings`.

### Local Attachment Path Confinement

#### Summary
| Field | Value |
|---|---|
| Issue Type | Unbounded Filename & Missing Path Confinement |
| Impact | Medium |
| Affected File | `app/src/main/java/com/example/data/WorkspaceRepository.kt:95` |
| Test Scenario | Picked `Uri` whose `OpenableColumns.DISPLAY_NAME` contains traversal dots or slashes such as `../../../../..hidden.png` |

#### How It Was Fixed
Normalized `safeName` with regex filtering, `.trim('.')`, `.take(80)`, and `.ifBlank { "file" }`, and enforced that `destFile.canonicalPath` starts with `baseDir.canonicalPath + File.separator` before writing to disk.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | `copyUriToLocalAttachment` reads `DISPLAY_NAME` from `ContentResolver` | Untrusted display name enters sanitizer |
| 2 | Filename is stripped to safe characters, dot-trimmed, and bounded at `WorkspaceRepository.kt:95-98` | Path separators and leading/trailing dots are removed |
| 3 | `destFile.canonicalPath` is verified inside `attachmentsDir` at `WorkspaceRepository.kt:101` before `writeBytes` | **Handled Safely** |

#### Conclusion
**Fix Verified** - Local attachment copies cannot escape the application's dedicated `attachments` directory regardless of URI metadata.
