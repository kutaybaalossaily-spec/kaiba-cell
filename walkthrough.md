# Security Summary

**Reviewed Files**: 22
**Issues Resolved**: 2

### Issues Resolved
| Area | File | Line | What Was Happening | Impact | Status | How It Was Fixed |
|---|---|---|---|---|---|---|
| Null String Coercion in Backup Import | `app/src/main/java/com/example/service/KaibaCellEngine.kt` | 6241 | Backup restore used `optString` for profile fields (`displayName`, `alias`) and subscriber entries (`code`, `label`, `cellKey`), which turns explicit JSON `null` values into the literal string `"null"`. | Low | Fixed | Switched all five backup-import fields to `safeString` (`JsonSafetyExtensions`) so explicit `null` values resolve cleanly to the provided fallbacks. |
| Local Attachment Path Confinement | `app/src/main/java/com/example/data/WorkspaceRepository.kt` | 95 | `copyUriToLocalAttachment` relied on character replacement of the ContentResolver display name without trimming leading/trailing dots, length bounds, or verifying canonical containment under `attachmentsDir`. | Medium | Fixed | Added `.trim('.').take(80).ifBlank { "file" }` normalization and a canonical path prefix check against `attachmentsDir.canonicalPath + File.separator` before writing bytes. |

### Safeguards Verified
| Area | File | How It's Protected |
|---|---|---|
| Encrypted On-Device Secrets | `app/src/main/java/com/example/crypto/SecureStorageCrypto.kt` | Sensitive DataStore records (identity private keys, TURN credentials, contacts, blocked peers, subscriber codes, active cell key) are encrypted with AES-256-GCM backed by Android Keystore and fail closed on tampering. |
| Decentralized Identity & Signature Checks | `app/src/main/java/com/example/signaling/DecentralizedMeshSignaling.kt` | Incoming mesh relay payloads must supply a valid public key matching the SHA-256 `peerId` fingerprint and pass ECDSA signature verification before deduplication or processing. |
| Inbound Transfer Bounds | `app/src/main/java/com/example/webrtc/WebRtcEngine.kt` | Chunked file reassembly enforces cumulative size caps (`MAX_FILE_BYTES`), chunk count bounds, and `InboundPayloadSanitizer` filename sanitization. |
| Lifecycle, Service & Network Teardown | `app/src/main/java/com/example/service/CommunicationKeepAliveService.kt` | Locking the room, destroying the Activity/engine, or stopping keep-alive releases `MediaRecorder`, active alert ringtones, coroutine scopes/jobs, `ConnectivityManager` callbacks, wake/Wi-Fi locks, OkHttp dispatchers/connection pools, and WebRTC watchdogs. |

## PoC Verification

### Null String Coercion in Backup Import

#### Summary
| Field | Value |
|---|---|
| Issue Type | Improper Null Handling in JSON Parsing |
| Impact | Low |
| Affected File | `app/src/main/java/com/example/service/KaibaCellEngine.kt:6241` |
| Test Scenario | Backup JSON payload containing `"displayName": null`, `"alias": null`, and subscriber entry `{"code": null, "label": null, "cellKey": null}` |

#### How It Was Fixed
Replaced all `optString` calls in `importFullBackupJson` with `safeString` from `JsonSafetyExtensions.kt`, which explicitly checks `has(key)`, `isNull(key)`, and `JSONObject.NULL` before returning string values.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Backup JSON with explicit `null` fields is passed to `importFullBackupJson` | `profileObj` and `subscribers` array are parsed into `JSONObject` |
| 2 | Field lookup hits `safeString(...)` at `KaibaCellEngine.kt:6241-6254` | `isNull(key)` / `JSONObject.NULL` check intercepts `null` instead of coercing `"null"` |
| 3 | Fallback values (`_uiState.value.displayName`, `""`) are returned; null subscriber `code` is skipped | **Handled Safely** |

#### Conclusion
**Fix Verified** - Explicit JSON `null` values in backup imports no longer overwrite user names or create `"null"` subscriber records.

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
