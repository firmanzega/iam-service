# Changelog

Semua perubahan penting pada proyek ini dicatat di berkas ini.

Format-nya mengikuti [Keep a Changelog](https://keepachangelog.com/id/1.1.0/),
dan proyek ini memakai [semantik versi](https://semver.org/lang/bahasa/).

---

## [1.3.1] - 2026-12-04

Rilis publik pertama Package B di `https://api.fzsolution.my.id` (Cloudflare Tunnel ke `127.0.0.1:9090`, PostgreSQL 17 di host Debian, image `iam-service:1.3.1`).

Admin MFA disable (US-B1-04, Package B): `POST /v1/users/{id}/mfa/disable` (ADMIN only) menonaktifkan TOTP MFA pada pengguna lain dalam tenant yang sama, mencabut seluruh sesi dan token refresh target, dan mencatat `MFA_DISABLED_BY_ADMIN` ke audit log. Service-level method `MfaService.disableMfaForUser()` kini diekspos lewat endpoint dengan matcher `hasRole("ADMIN")` eksplisit di `SecurityConfig`.

### Keamanan
- G-MFA-001 (ditemukan Tahap 6 QA): endpoint di atas mengembalikan **403** untuk target user yang tidak dikenal, sedangkan `docs/04-API-SPEC.yaml` menjanjikan **404**. Root cause: `findByUserId()` kosong baik untuk "user tidak ada" maupun "MFA tidak aktif". Diperbaiki via Option A: service sekarang memeriksa `userRepository.findById(targetUserId, tenantId)` terlebih dahulu → `USER_NOT_FOUND` → HTTP 404 untuk user tidak dikenal; `FORBIDDEN_ACTION` → HTTP 403 hanya bila MFA tidak aktif atau target ada di tenant lain. Gap telah ditutup; kode cocok dengan API spec.
- Security audit Tahap 7 selesai: OWASP Top 10, IDOR, kebocoran secret, dan dependensi ditinjau; tidak ada High/Critical baru. Risiko residu SEC-01, SEC-02, access token 15-min window, rate limiter per instance, 401 actor tracing, dan hash chain diterima dan didokumentasikan di `docs/07-DEPLOYMENT.md` §9.

### Konfigurasi
- PostgreSQL tidak lagi dijalankan lewat Docker di dev maupun prod. `docker-compose.yml` hanya memuat layanan aplikasi; database dikelola sendiri di Debian (dev `192.168.18.200:5432/iam_service_dev`, prod `host.docker.internal:5432/iam_service_prod`). Bawaan `POSTGRES_PORT` menjadi `5432` (sebelumnya `5433`), `scripts/backup-postgres.sh` dan `scripts/restore-postgres.sh` memakai koneksi host sebagai jalur utama, dan README, onboarding, manual-testing, runbook, deployment, serta SEC-01 di `docs/07-DEPLOYMENT.md` diselaraskan dengan kondisi baru.

### Rilis
- Terpasang di production `2026-12-04` sebagai `iam-service:1.3.1`, terbuka ke internet lewat `https://api.fzsolution.my.id` (Cloudflare Tunnel; container hanya listen di `127.0.0.1:9090`, restart policy `unless-stopped`).
- Smoke test dari jaringan seluler: `health=200`, `roles=401`, `swagger=404`, `prometheus=403`.
- **SEC-01 dan SEC-02 ditutup.** SEC-01: PostgreSQL tidak lagi dipublikasikan lewat Docker; UFW membatasi port 5432 ke LAN dan bridge Docker. SEC-02: WAF Custom Rule di zona `fzsolution.my.id` memblokir seluruh path `/actuator` kecuali `/actuator/health`. Catatan: penegakan SEC-02 berada di edge, jadi setiap perubahan route tunnel wajib diuji ulang.
- Risiko yang dibawa: Redis belum ada (rate limiter fail-open; health indicator Redis dimatikan via `MANAGEMENT_HEALTH_REDIS_ENABLED=false`), email `log-only` (Brevo belum dikonfigurasi), backup harian belum dikonfirmasi berjalan, single instance, secret TOTP plaintext di database. Rincian di `docs/07-DEPLOYMENT.md` §20.

### Verifikasi
- `mvn verify`: **448 test hijau** (ditambah `UserMfaDisableIntegrationTest` 5 kasus dan tes mutasi `disableMfaForUser_unknownTargetUser_throwsNotFound`), 0 Checkstyle, 0 SpotBugs, JaCoCo lolos, SBOM CycloneDX 1.6.
- Tes mutasi BUGB-PB-001/002 dan G-MFA-001 membuktikan suite mendeteksi regresi (bukan hijau permanen).

---

## [1.3.0] - 2026-11-30 (tidak dirilis terpisah; digabung ke 1.3.1)

Paket enhancement IAM (Package B): MFA TOTP, self-registration + email verification,
forgot-password, distributed rate limiting, dan access token blocklist. Empat migrasi
database (V14/V16/V17/V18), dependency baru: Spring Data Redis, kontrak API: additive
(field opsional `mfaRequired`/`challengeToken` pada `TokenResponse`, `challengeToken`
pada `MfaVerifyRequest`, endpoint baru) — tidak ada breaking change.

### Fitur

- **B1 MFA (TOTP)** — `POST /v1/auth/mfa/enroll`, `/verify`, `/disable`, `/backup-codes`. Login dengan MFA aktif mengembalikan `mfaRequired=true` + `challengeToken` (JWT 5 menit); `mfa/verify` dengan challenge + OTP menghasilkan token pair. 8 backup code single-use, hash SHA-256 di database (ADR-0027).
- **B2 Self-registration** — `POST /v1/auth/register` + `GET /v1/auth/register/verify`. Invite 24 jam, single-use, email verifikasi via `NotificationPort` (adapter saat ini log-only; SendGrid sebagai provider terpilih) (ADR-0028).
- **B3 Forgot password** — `POST /v1/auth/forgot-password` + `/reset-password`. Token 1 jam, single-use, respons anti-enumerasi, semua sesi dicabut saat reset (ADR-0029).
- **B4 Distributed rate limiting** — Redis-backed counter (Lua INCR+EXPIRE atomik), fail-open saat Redis mati (ADR-0030).
- **B5 Access token blocklist** — `DELETE /v1/auth/tokens/revoke` dan `DELETE /v1/admin/users/{id}/tokens/revoke`; filter cek `jti` sebelum validasi Bearer (ADR-0031).

### Keamanan

- SEC-PB-001 diperbaiki: endpoint publik Package B kini `permitAll` eksplisit (sebelumnya jatuh ke `hasRole("ADMIN")`).
- SEC-PB-002 diperbaiki: backup code plain dihasilkan sekaligus dengan hash saat enroll (sebelumnya yang dikembalikan adalah potongan hash).
- BUG-PB-001 diperbaiki: `RedisRateLimiter` didaftarkan via `@Bean` factory (primitive `long` tidak bisa di-autowire).
- BUG-PB-002 diperbaiki: MFA benar-benar menghalangi login; tenant binding pada challenge token.
- Risiko residu: secret TOTP plaintext di DB, SMTP log-only, Redis fail-open, challenge replay 5 menit (lihat `docs/security.md` §4b).

### Verifikasi

- `mvn verify`: **441 test hijau**, 0 Checkstyle, 0 SpotBugs, JaCoCo lolos, SBOM CycloneDX 1.6.
- Test baru: `MfaServiceTest` (13), `MfaChallengeTokenTest` (4), `AuthServiceTest` +4, `RegistrationServiceTest`, `PasswordResetServiceTest`, `PackageBEntityTest`, `PackageBAdapterTest`, `RedisRateLimiterTest`, `RevokedAccessTokenFilterTest`, `PackageBControllerTest`, `PackageBDtoTest`, `RedisConfigTest`, `SecurityConfigTest`, `SmtpNotificationAdapterTest`.
- Dokumen: `01-PRD.md` §3.11, `03-ARCHITECTURE.md`, `04-API-SPEC.yaml`, `06-TEST-PLAN.md` §17, `07-DEPLOYMENT.md` §19, `security.md` §4b, ADR-0027–0031.

---

## [1.2.1] - 2026-11-26 (belum dirilis)

Menambahkan korelasi `requestId` pada rantai hash audit sesuai ADR-0026 / CR-2. Satu migrasi database (V13), dependency baru: tidak ada, kontrak API: additive (field `requestId` nullable pada `AuditLogResponse`).

### Audit chain requestId correlation (CR-2 / ADR-0026)

- **Migration V13** menambah `audit_logs.request_id` (nullable, indexed) agar baris audit bisa dihubungkan persis ke baris log operasional dari request HTTP yang sama.
- Fungsi hash `audit_log_hash_v2` menambahkan `| COALESCE(request_id, '')` pada payload, membuat `request_id` terverifikasi melalui `GET /v1/audit-logs/verify`.
- Trigger `audit_logs_assign_hash()` memanggil v2 dan menyimpan `NEW.request_id`.
- Backfill sequential menghitung ulang `prev_hash`/`entry_hash` seluruh baris di bawah freeze window (ADR-0025); baris lama tetap `request_id = NULL` dan di-hash dengan string kosong (sengaja, stabil).
- `AuditService` membaca `MDC.get("requestId")` saat menulis baris; nilai null dibiarkan null.
- `AuditLogResponse` mendapat field `requestId` tambahan yang nullable; tidak ada breaking change.

### Verifikasi produksi (2026-11-26)
- Deploy via `iam-service:1.2.1` (tag stabil menggantikan `latest`). Freeze ON → V13 diterapkan → `/verify valid=true` → freeze OFF lewat `IAM_MAINTENANCE_AUDIT_FREEZE=false`.
- `GET /v1/audit-logs` entri baru memuat `requestId` UUID; entri lama tetap `null` sesuai ADR-0026.
- `mvn clean verify`: **350 test hijau**, 0 Checkstyle, 0 SpotBugs, JaCoCo lolos.

---

## [1.2.0] - 2026-11-25

Menambahkan mode maintenance audit write-freeze sesuai ADR-0025 / CR-MAINT-001, di atas provisioning tenant (ADR-0023) dan structured logging (ADR-0024) yang sudah masuk versi ini. Tidak ada migrasi database, dependency baru, atau perubahan kontrak API publik.

### Fitur
- **Flag `IAM_MAINTENANCE_AUDIT_FREEZE`** (default `false`) dan toggle runtime OPS-only di `/internal/maintenance/**`.
- Saat freeze aktif, **semua request ditolak 503** dengan `Retry-After: 120`, kecuali `/actuator/health` dan toggle maintenance.
- Aturan default-deny membuat `/v2/**` dan endpoint masa depan otomatis ikut beku tanpa ubahan filter.

### Keamanan
- Tiga lapis pencegahan: filter 503, guard `AuditService`, dan suppression `ACCESS_DENIED` pada jalur toggle.
- Toggle dicatat di log aplikasi dan metrik (`iam.maintenance.toggled`, `iam.maintenance.denied`, `iam.audit.suppressed`), bukan di `audit_logs`.

### Verifikasi
- `mvn clean verify`: **343 test hijau**, 0 Checkstyle, 0 SpotBugs, JaCoCo lolos, SBOM CycloneDX 1.6.

### Provisioning tenant Phase 1 (ADR-0020 / ADR-0023)

Bagian ini bersama structured logging dan write-freeze masih belum di-deploy ke produksi. Deploy tetap tugas Owner sesuai `docs/07-DEPLOYMENT.md`.

### Fitur
- **`POST /v1/tenants`** (khusus `OPS`) membuat tenant. Idempoten berdasarkan `organization_id`: **201** untuk tenant baru, **200** untuk pengulangan dengan nama sama, **409** bila nama berbeda.
- **`POST /v1/tenants/{organizationId}/bootstrap-admin`** (khusus `OPS`) membuat ADMIN pertama di tenant yang sudah ada. Idempoten per tenant: **201** sekali, **200** untuk pengulangan, **404** untuk organisasi tidak dikenal.
- **`GET /v1/tenants/current`** mengembalikan tenant milik pemanggil tanpa mengekspos `tenant_id` internal.

### Keamanan
- Kedua endpoint provisioning dibatasi `hasRole("OPS")`; `ADMIN`, `AUDITOR`, dan `USER` menerima **403**. Header `X-Organization-ID` tetap wajib dan mengikat token (ADR-0019).
- Aksi **`TENANT_PROVISIONED`** tercatat di `audit_logs` beserta actor dan `organization_id`. Audit bootstrap sengaja bergabung dalam transaksi yang sama untuk mencegah deadlock lock baris audit.
- Peran `MANAGER` tetap ada sebagai label kompatibilitas, tanpa pengecekan `hasRole("MANAGER")` di kode, dan tidak dipakai untuk otorisasi.

### Structured logging (CR-STRUCTLOG-001 / ADR-0024)
- **Console IAM kini ECS JSON** melalui `logging.structured.format.console: ecs` (terverifikasi tersedia di Spring Boot 4.1.2).
- **`requestId` (UUID)** dihasilkan di `TenantHeaderFilter` untuk setiap request, termasuk jalur 401.
- **`tenantId`** dimasukkan ke MDC untuk request yang berhasil me-resolve organisasi.
- **`logCategory`** dimasukkan ke MDC oleh `LoggingAdapter` untuk entri yang ditulis lewat `LoggingService`.
- Ketiga kunci MDC dibersihkan di `finally`; test mutasi membuktikan kebocoran terdeteksi. Tidak ada password, token, atau email yang ditulis ke MDC/log.

---

## [1.1.3] - 2026-11-20

Perubahan perilaku: `GET /v1/roles` tidak lagi terbuka untuk semua pengguna terautentikasi. Tidak ada migrasi database.

**Perhatian - perubahan perilaku:** pengguna tanpa peran `ADMIN`, `AUDITOR`, atau `OPS` (mis. `USER`, `MANAGER`, atau akun tanpa peran) menerima **403** saat membaca katalog peran.

### Keamanan
- **`GET /v1/roles` kini memerlukan `hasAnyRole("ADMIN", "AUDITOR", "OPS")`** di `SecurityConfig`. Katalog peran bersifat global (tanpa `tenant_id`), sehingga paparannya dibatasi pada peran yang mengelola identitas atau mengauditnya. ADMIN tenant tetap boleh membaca karena memerlukan nama peran yang valid saat menugaskan lewat `PUT /v1/users/{id}/roles`.

### Tidak berubah
- `GET /v1/roles` tetap tidak memerlukan header `X-Organization-ID`, karena katalog peran tidak ter-scope tenant.

---

## [1.1.2] - 2026-11-20

Breaking change: otorisasi pembuatan dan penghapusan role dipindah dari ADMIN ke OPS. Tidak ada migrasi database.

**Perhatian - perubahan perilaku:** tenant ADMIN yang sebelumnya membuat atau menghapus role melalui `POST /v1/roles` dan `DELETE /v1/roles/{id}` akan menerima **403**. Hanya akun operasional dengan peran OPS (dibuat via SQL, lihat `docs/07-DEPLOYMENT.md` §13) yang boleh mengubah katalog peran deployment-wide. `GET /v1/roles` tetap dapat diakses semua pengguna terautentikasi (dibatasi sejak 1.1.3).

### Keamanan
- **`POST /v1/roles` dan `DELETE /v1/roles/** kini memerlukan `hasRole("OPS")`** di `SecurityConfig`, bukan `hasRole("ADMIN")`. Mencegah tenant ADMIN membuat nama role yang tabrakan dengan tenant lain, atau menghapus role bawaan yang sedang dipakai tenant lain.

---

## [1.1.1] - 2026-11-20

Hotfix keamanan: menutup eskalasi hak akses lewat `PUT /v1/users/{id}/roles`. Tidak ada migrasi database.

**Perhatian - perubahan perilaku:** ADMIN yang selama ini mengubah peran akunnya sendiri lewat API akan menerima **403**. Perubahan peran diri sendiri harus lewat ADMIN lain (atau jalur operator).

### Keamanan
- **Peran `OPS` tidak lagi bisa diberikan lewat API.** `PUT /v1/users/{id}/roles` menolak setiap permintaan yang memuat `OPS` dengan **403** dan pesan `Roles cannot be assigned via the API: OPS`. Sebelumnya tenant ADMIN mana pun bisa memberikan `OPS` (kapabilitas lintas-tenant untuk verifikasi rantai audit) ke diri sendiri atau user lain, karena endpoint menerima semua nama peran yang ada di tabel `roles`. Pemberian `OPS` kini hanya lewat jalur operator (`docs/07-DEPLOYMENT.md` §13.1).
- **ADMIN tidak bisa mengubah peran miliknya sendiri lewat API** - **403** dengan pesan `Users cannot change their own roles via the API`. Mencegah self-escalation dan self-lockout.
- **`PUT /v1/users/*/roles` dipetakan eksplisit** sebagai `hasRole("ADMIN")` di `SecurityConfig`, tidak lagi bergantung pada fallback `anyRequest()`.

### Tidak berubah
- Peran custom yang dibuat lewat `POST /v1/roles` tetap bisa diberikan lewat `PUT /v1/users/{id}/roles`.
- Pemberian peran bawaan (`ADMIN`, `USER`, `AUDITOR`, `MANAGER`) ke user lain tetap seperti sebelumnya.

### Catatan operasional
- `POST /v1/roles` dan `DELETE /v1/roles/**` memerlukan peran **OPS** sejak 1.1.2, bukan ADMIN. Katalog peran deployment-wide dikelola jalur operator saja (lihat `docs/07-DEPLOYMENT.md` §13).

---

## [1.1.0] - 2026-11-16

Rilis hardening keamanan hasil analisis arsitektur pasca-go-live. Memuat **perubahan otorisasi** (verify pindah dari ADMIN ke OPS) dan kontrak penolakan baru; tidak ada perubahan kolom, hanya seed role (V12).

**Perhatian — perubahan perilaku:** klien yang memakai `GET /v1/audit-logs/verify` dengan token ADMIN akan menerima 403. Verifikasi rantai audit kini hanya untuk akun operasional dengan peran OPS.

### Keamanan
- **Token↔tenant binding (ADR-0019):** pada semua endpoint terautentikasi kecuali `/v1/auth/login` dan `/v1/auth/refresh`, klaim `tenant_id` access token harus sama dengan tenant hasil resolusi header `X-Organization-ID`; selain itu **401 Unauthorized** dengan alasan `tenant_mismatch` (tercatat di log WARN, metrik, dan agregat per-menit). Token diterbitkan sejak v1.0.x selalu membawa klaim, jadi tidak perlu re-issue token.
- **Penegakan `token_type` di decoder:** refresh token (TTL 7 hari) tidak lagi bisa dipakai sebagai Bearer credential ke endpoint terautentikasi.
- **`GET /v1/audit-logs/verify` kini terbatas peran OPS** (V12 seed role `OPS`, tidak diberikan ke user mana pun otomatis). Rantai audit bersifat global; hasil verifikasi memuat metadata lintas-tenant, sehingga akun operasional per-deployment memegangnya — ADMIN/AUDITOR tenant tidak.
- **`TenantHeaderFilter` mencatat penolakan** (missing/unknown organisasi) ke log WARN, metrik `iam.security.rejected`, dan agregat per-menit; body error memakai `ErrorResponse` (sebelumnya bentuk `{"error": "..."}` yang menyimpang).
- **Konteks tenant tidak lagi diwariskan ke child thread** (`InheritableThreadLocal` → `ThreadLocal`) agar konteks tidak bocor lewat thread pool.

### Diperbaiki
- Pembersihan agregat penolakan 401 hanya menyentuh baris `org-default` (fallback konteks penjadwal); kini retensi menyeluruh untuk seluruh tenant lewat `deleteOlderThan(cutoff)` global.

### Migrasi
- V12 seed role `OPS`. Tidak ada perubahan kolom atau constraint. Untuk mengaktifkan verify: buat akun operasional dan beri peran OPS lewat SQL (lihat `docs/07-DEPLOYMENT.md`).

### Dokumentasi
- ADR-0019 (binding token↔tenant); API-SPEC 1.1.0 (verify = OPS; aturan 401 tenant_mismatch); `docs/03-ARCHITECTURE.md` sinkron

---

## [1.0.1] - 2026-11-14

Rilis pemeliharaan: **tidak ada perubahan kontrak** (non-breaking). Memuat perbaikan keamanan BUG-TENANT-005 dan pembaruan dependensi CI.

### Diperbaiki
- `/v1/audit-logs` dan `/v1/audit-logs/verify` kini mewajibkan `X-Organization-ID`; header yang hilang ditolak **401 Unauthorized** (sebelumnya 200 dengan halaman kosong karena kueri dibatasi `tenant_id` null) — selaras ADR-0018 (BUG-TENANT-005)
- Pencatatan audit tanpa konteks tenant (mis. endpoint global `/v1/roles`) kini tercatat WARN saat dikaitkan ke `org-default` (sebelumnya diam-diam)

### Diperbarui — dependensi CI (tidak memengaruhi artefak runtime)
- `actions/checkout` 4 -> 7, `actions/setup-java` 4 -> 6, `actions/upload-artifact` 4 -> 7
- `org.jacoco:jacoco-maven-plugin` 0.8.13 -> 0.8.16

### Dokumentasi
- API-SPEC memetakan seluruh endpoint `/v1` (auth, users, roles, audit-logs, verify): 16 path, 20 operasi
- Rubric grading rilis ditambahkan ke `docs/07-DEPLOYMENT.md` §12; grade pada rilis ini: **B+**

### Kode
- `WebMapper.tenantId` dihapus (dead code; otorisasi tenant berbasis header per ADR-0018)

---

## [1.0.0] - 2026-11-14

Rilis pertama stabil: Package A selesai (Fase 1–6) dan seluruh perluasan multi-tenancy, layanan identitas dan akses siap produksi dengan kontrol keamanan berlapis.

**Perhatian — breaking contract dibanding 0.1.0:** lihat bagian "Breaking Contract" di bawah. Klien wajib mengirim `X-Organization-ID` pada endpoint yang memuat tenant, dan identitas pengguna tidak lagi global unik.

### Ditambahkan
- Kontrak API berversi di bawah `/v1`, perubahan yang tidak kompatibel dapat diterbitkan sebagai `/v2`
- Sesi per perangkat: setiap login buat baris `sessions`, token membawa klaim `session_id`, `GET /v1/auth/sessions` dan `DELETE /v1/auth/sessions/{id}`
- Label perangkat opsional pada login (`deviceLabel`, maksimal 100 karakter, alat bantu pemilik akun bukan identitas)
- Agregat penolakan 401 per menit, method, dan alasan di `security_rejection_stats`, tanpa path dan alamat IP
- Rotasi kunci JWT dengan penanda `kid` pada header, `JWT_SECRET_PREVIOUS` selama masa transisi
- Rantai hash pada `audit_logs` beserta endpoint `GET /v1/audit-logs/verify`
- Deteksi pemakaian ulang token refresh: cabut seluruh sesi pengguna, catat `REFRESH_TOKEN_REUSE`
- Registry Prometheus (`micrometer-registry-prometheus`), endpoint `/actuator/prometheus`, aturan alert di `ops/prometheus/alerts.yml`
- Uji restore otomatis di GitHub Actions (`.github/workflows/restore-drill.yml`)
- `CODEOWNERS` untuk seluruh repositori dan path sensitif keamanan
- Gerbang mutu: JaCoCo ≥80% per kelas, Checkstyle 0, SpotBugs Medium, SBOM CycloneDX 1.6, Trivy image scan

### Ditambahkan — Multi-tenancy (ADR-0016, ADR-0017, ADR-0018)
- Shared schema: kolom `tenant_id` pada `users`, `sessions`, `refresh_tokens`, `audit_logs`, `security_rejection_stats`; tabel `tenants` dengan `organization_id` eksternal (`X-Organization-ID`) dihadapkan ke klien
- Identitas tenant-scoped: `UNIQUE(tenant_id, username)` dan `UNIQUE(tenant_id, email)` menggantikan batasan global unik (V10); menyimpan `admin` di dua organisasi berbeda pada satu instalasi adalah keadaan yang sah
- `POST /v1/auth/login` dan `POST /v1/auth/refresh` wajib `X-Organization-ID`; header hilang atau organisasi tidak dikenal → **401 Unauthorized** di seluruh endpoint tenant-aware
- Structured logging berdasarkan kategori (errors/generals/integrations/timers/emails) dengan MDC `tenantId` dan `traceId` (ADR-0017)
- Agregat 401 tenant-scoped: `UNIQUE(tenant_id, window_start, http_method, reason)` (V11) dengan satu statement upsert

### Breaking Contract
- Klien wajib mengirim `X-Organization-ID` pada `POST /v1/auth/login` dan `POST /v1/auth/refresh`; tanpa header → 401 Unauthorized
- Klien wajib mengirim `X-Organization-ID` pada seluruh endpoint `/v1/users/*` (GET/POST/PUT/PATCH termasuk self-service password); tanpa header atau organisasi tidak dikenal → 401 Unauthorized
- Identitas pengguna tidak lagi global unik: `username` dan `email` unik per tenant; aplikasi yang mengandalkan keunikan global harus migrasi data sebelum upgrade
- Organisasi tidak dikenal ditolak 401 di seluruh endpoint tenant-aware (sebelumnya organisasi tidak dikenal dapat jatuh ke `org-default` pada jalur tertentu)
- Deployment on-premise: klien mengirim `X-Organization-ID: org-default` sesuai konfigurasi deploy; cloud: klien mengirim organization id-nya

### Diperbaiki
- `AuthService.revokeSession` tidak memanggil pencabutan token dua kali; `ifPresentOrElse` memastikan token tetap dicabut bila baris sesi sudah hilang
- Docker image build: mirror repository Maven ke Maven Central via `.mvn/settings.xml` (maven.java.net tidak terjangkau dari jaringan build)
- SpotBugs pengecualian `EI_EXPOSE_REP2` per kelas dan pola, tidak mematikan pola secara global
- Login lookup bocor lintas tenant: derived query `findByUsernameOrEmail` mengabaikan `tenantId` → predikat tenant eksplisit (BUG-TENANT-004)
- Organisasi tidak dikenal jatuh diam-diam ke `org-default` → kini ditolak 401 di seluruh path (BUG-TENANT-001)
- Agregat 401 tenant non-default hilang diam-diam: constraint global `uq_security_rejection_stats` dilanggar insert tenant kedua pada menit yang sama → di-scope menjadi komposit tenant-aware (SEC-STATS-001, V11)
- Pori cakupan JaCoCo per kelas yang menahan gerbang `mvn clean verify`: kelas logging, tenant, dan `WebMapper` kini terkover; `mvn clean verify` BUILD SUCCESS (299/299)

### Batasan yang Diketahui
- Rate limit terdistribusi, pencabutan access token langsung, WORM eksternal, SAML/OIDC, pendaftaran mandiri
- Access token tidak dicabut seketika (maksimal 15 menit jendela)
- Rate limiter per instance, mitigasi di gateway
- 401 tidak ditulis ke audit_logs (hindari flood oleh pemanggil tidak teridentifikasi)
- Rollback V11 hanya aman sebelum onboarding tenant kedua (lihat `docs/07-DEPLOYMENT.md` §7)

---

## [Belum Dirilis]

Belum ada — seluruh perubahan sudah masuk ke rilis [1.0.1].

---

## [0.1.0] - 2026-11-12

Versi pertama yang lengkap: layanan identitas dan akses dengan autentikasi,
kontrol akses berbasis peran, jejak audit, dan dokumentasi.

### Ditambahkan

**Autentikasi**
- Token JWT HS256 dengan access token 15 menit dan refresh token 7 hari
- Penyimpanan refresh token sebagai hash SHA-256
- Rotasi refresh token, token lama langsung dicabut setelah ditukar
- Pencabutan seluruh sesi saat ganti kata sandi, ganti role, atau nonaktifkan akun
- Login dengan username maupun email
- Kunci akun otomatis setelah lima kali gagal, dihitung per akun
- Penolakan login dengan pesan identik untuk username salah dan password salah
- Validasi penerbit token

**Kontrol akses**
- Aturan per URL dan per method untuk endpoint pengguna, role, dan jejak audit
- Daftar pengguna hanya untuk peran ADMIN dan AUDITOR
- Hanya pemilik akun yang boleh mengganti kata sandinya sendiri

**Manajemen peran**
- Pembuatan dan penghapusan role
- Penggantian seluruh role milik seorang pengguna

**Jejak audit**
- Catatan untuk pembuatan pengguna, perubahan data, penggantian role pengguna,
  pembuatan dan penghapusan role, aktivasi, penonaktifan, penggantian kata
  sandi, login, logout, dan penukaran token refresh
- Akses baca jejak audit untuk peran ADMIN dan AUDITOR

**Lapisan arsitektur**
- Pemisahan menjadi lapisan domain, application, infrastructure, dan adapter
- Repository sebagai port di domain dengan adapter di infrastruktur
- Entitas domain tanpa anotasi JPA
- Galat domain dengan kategori, dipetakan ke status HTTP di lapisan adapter
- Pengujian otomatis yang memeriksa arah dependensi antar lapisan

**Basis data**
- Migrasi Flyway sebagai satu sumber kebenaran skema
- Tabel refresh token dan jejak audit
- Indeks kunci asing, indeks trigram untuk pencarian, dan indeks status aktif
- Data contoh pada lokasi migrasi terpisah yang hanya dipindai di profil dev

**Dokumentasi**
- README lengkap dengan konfigurasi, daftar endpoint, dan struktur proyek
- Delapan catatan keputusan arsitektur
- Panduan deployment dan manajemen secret
- Panduan uji manual dengan contoh keluaran sungguhan
- Koleksi permintaan HTTP siap pakai

**Operasional**
- Endpoint kesehatan dan metrik lewat Spring Boot Actuator
- Dokumentasi OpenAPI dengan Swagger UI, dimatikan di profil produksi
- Alur kerja otomatis di GitHub Actions
- Pemeriksaan cakupan kode dengan ambang 80 persen

### Diperbaiki
- Batas ukuran halaman yang diam-diam diabaikan karena anotasi
  `@EnableSpringDataWebSupport`
- Kegagalan pengujian di mesin baru karena berkas `.env` tidak dibaca otomatis
- Profil produksi yang gagal start karena tidak ada konfigurasi datasource
- Pengurutan pada kolom hash kata sandi yang diizinkan
- Pengujian yang meninggalkan data sampah di database
- Deadlock saat dua pembaruan pengguna berjalan bersamaan
- Halaman Swagger UI yang tampil kosong putih

[Belum Dirilis]: https://github.com/firmanzega/iam-service/compare/v1.2.1...HEAD
[1.2.1]: https://github.com/firmanzega/iam-service/compare/v1.2.0...v1.2.1
[1.0.0]: https://github.com/firmanzega/iam-service/releases/tag/v1.0.0
[0.1.0]: https://github.com/firmanzega/iam-service/releases/tag/v0.1.0
