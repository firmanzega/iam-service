# PRD — IAM Service

> Bahasa Indonesia (hanya dokumen ini yang boleh berbahasa Indonesia per standar `team-workflow`).
>
> Dokumen ini mencakup kebutuhan bisnis layanan Identity and Access Management (IAM) yang telah
> diimplementasikan dalam Package A (Fase 1–6) serta Paket Hardening Keamanan v1.1.0 (2026-11-16).
> Tujuan PRD ini adalah menjadi Single Source of Truth untuk Tahap 1 hingga Tahap 7 alur `team-workflow`.

---

## 1. Ringkasan Eksekutif

IAM Service adalah layanan identitas dan akses berbasis token JWT untuk mengelola pengguna, peran
(RBAC), dan akses ke sistem lain. Layanan ini menyediakan autentikasi, kontrol akses berbasis peran,
jejak audit berkeamanan, sesi per perangkat, rotasi kunci JWT, serta agregat penolakan 401.

Paket A (Fase 1–6) adalah cakupan fitur yang telah disetujui dan diimplementasikan, termasuk
multi-tenancy (isolasi logis per organisasi, header `X-Organization-ID`) dan structured logging
(logging terstruktur dengan kategori) yang diadopsi pada 2026-11-14 melalui ADR-0016 dan ADR-0017.

Versi `1.1.0` (2026-11-16) menambahkan **paket hardening keamanan** di atas fondasi Package A:
binding klaim `tenant_id` pada access token terhadap tenant hasil resolusi header (ADR-0019),
penegakan `token_type=access` pada decoder (refresh token tidak lagi bisa dipakai sebagai Bearer),
pembatasan `GET /v1/audit-logs/verify` ke peran `OPS` (V12), serta HTTPS in-app di production
(TLS dengan CA internal, service `iam.osprey.service`). Lihat §3.10 dan §6.

Paket A **tidak termasuk** rate limit terdistribusi, pencabutan access token, WORM eksternal,
SAML/OIDC, atau pendaftaran mandiri.

Catatan 2026-11-16 — arah cloud (shared multi-tenant SaaS) sedang dieksplorasi, **belum ada
tenant konkret dan belum ada perubahan scope yang diimplementasikan**. Keputusan hasil diskusi
dicatat di §4 dan §7, serta di `docs/adr/0020` (provisioning Fase 1) dan `docs/adr/0021`
(peran kustom per tenant — tidak diadopsi).

---

## 2. Masalah yang Dipecahkan

- Organisasi perlu layaman identitas terpusat untuk mengelola pengguna dan akses ke sistem lain.
- Kebutuhan kontrol akses berbasis peran (RBAC) dengan audit trail yang dapat diverifikasi.
- Kebutuhan manajemen sesi per perangkat agar satu perangkat bisa dicabut tanpa mematikan yang lain.
- Kebutuhan deteksi pemakaian ulang token refresh sebagai indikasi pencurian token.
- Kebutuhan visibilitas lonjakan penolakan 401 (401 aggregate) setelah instance restart.
- Kebutuhan monitoring dan alerting berbasis Prometheus untuk operasional production.
- Cegah penyalahgunaan token sah lintas tenant: header `X-Organization-ID` dikontrol pemanggil, sementara klaim `tenant_id` pada token tidak pernah diverifikasi → token tenant A bisa dipakai beroperasi di tenant B.
- Cegah refresh token (TTL 7 hari) dipakai sebagai Bearer credential ke endpoint terautentikasi (token_type tidak diverifikasi).
- Cegah kebocoran metadata lintas tenant pada verifikasi rantai audit publik-internal (audit chain bersifat global).

---

## 3. Cakupan Fitur (Package A / Fase 1–6 + Paket Hardening v1.1.0)

### 3.1 Autentikasi & Token

| Fitur | Detail |
|-------|--------|
| JWT HS256 | Access token 15 menit, refresh token 7 hari |
| Refresh token hash | Simpan hash SHA-256, bukan token mentah |
| Rotasi refresh token | Token lama dicabut saat ditukar, token baru terbit |
| Deteksi pemakaian ulang | Token yang dicabut oleh rotasi tapi sesi masih hidup → `REFRESH_TOKEN_REUSE`, cabut seluruh sesi pengguna |
| Rotasi kunci JWT | `kid` pada header, `JWT_SECRET` + `JWT_SECRET_PREVIOUS` selama transisi |
| Token tanpa `kid` | Diterima selama kunci sebelumnya dikonfigurasi |

### 3.2 Pengguna & Peran (RBAC)

| Fitur | Detail |
|-------|--------|
| Manajemen pengguna | Buat, baca, perbarui, hapus, aktifkan, nonaktifkan |
| Manajemen peran | Buat, baca, hapus peran (`ADMIN`, `AUDITOR`, `USER`) |
| Penggantian peran | Admin bisa mengganti seluruh peran milik pengguna |
| Ganti kata sandi | Pemilik atau admin |
| Reset kata sandi | Admin tanpa kata sandi lama |
| Kunci akun otomatis | 5 kali gagal → kunci 15 menit, dihitung per akun |

### 3.3 Sesi Per Perangkat

| Fitur | Detail |
|-------|--------|
| Sesi per login | Setiap login buat satu baris `sessions` dengan id UUID stabil |
| Klaim `session_id` | Token akses dan refresh membawa klaim `session_id` |
| Daftar perangkat | `GET /v1/auth/sessions` hanya sesi milik pemanggil, penanda `current` |
| Pencabutan satu sesi | `DELETE /v1/auth/sessions/{id}`, sesi orang lain 404 |
| Logout | Cabut sesi token yang dikirim + seluruh refresh token di dalamnya |
| Label perangkat | `deviceLabel` opsional, 100 karakter, dari klien (bukan identitas) |

### 3.4 Jejak Audit

| Fitur | Detail |
|-------|--------|
| Rantai hash | Setiap baris audit terikat ke sebelumnya lewat hash (trigger database) |
| Verifikasi rantai | `GET /v1/audit-logs/verify` melaporkan entri rusak pertama; sejak 2026-11-16 dibatasi untuk peran `OPS` (ADMIN/AUDITOR → 403) |
| Aksi tercatat | Login, logout, refresh, ganti kata sandi, ganti role, aktif/nonaktif, pencabutan massal |
| `TOKENS_REVOKED` | Pencabutan massal dengan aktor dan jumlah token |
| `SESSION_REVOKED` | Pencabutan lewat `DELETE /v1/auth/sessions/{id}` |
| `ACCESS_DENIED` | 403 dengan jejak audit, aktor, dan URI |
| 401 tidak di-audit | Tidak disimpan ke audit_logs (hindari flood oleh pemanggil tidak teridentifikasi) |

### 3.5 Agregat Penolakan 401

| Fitur | Detail |
|-------|--------|
| Tabel agregat | `security_rejection_stats` per menit, method, alasan |
| Alasan | `missing_credentials` atau `invalid_token` |
| Tanpa path/IP | Tidak disimpan, hanya di log WARN |
| Upsert | `ON CONFLICT`, increment counter per menit |
| Pembersihan | Tugas berulang berdasarkan retensi (default 30 hari) |
| Tidak gagal respons | Database error hanya dicatat log, caller tetap terima 401 |

### 3.6 Monitoring & Alerting (Prometheus)

| Fitur | Detail |
|-------|--------|
| Registry Prometheus | `micrometer-registry-prometheus`, expose `/actuator/prometheus` |
| Tanpa token | Scraper tidak perlu refresh access token 15 menit |
| Jaringan internal | Endpoint wajib hanya dijangkau internal scraper |
| Aturan alert | `ops/prometheus/alerts.yml` (down, 5xx, 401 spike, 403 spike, heap, pool) |
| Tes integrasi | `PrometheusEndpointIntegrationTest` mengunci nama metrik |

### 3.7 Multi-Tenancy (ADR-0016)

| Fitur | Detail |
|-------|--------|
| Isolasi data | Shared database/schema, kolom `tenant_id` di tabel inti (`users`, `sessions`, `refresh_tokens`, `audit_logs`, `security_rejection_stats`) |
| Organisasi | Setiap tenant memiliki `tenant_id` internal dan `organization_id` eksternal (header `X-Organization-ID`) |
| Header organisasi | `X-Organization-ID` diekspos ke klien; `TenantHeaderFilter` me-resolve ke `tenant_id` internal |
| Identitas tenant-scoped | Username dan email unik per tenant: `UNIQUE(tenant_id, username)` dan `UNIQUE(tenant_id, email)` (diputuskan 2026-11-14, menggantikan constraint unik global) |
| Kontrak login | `POST /v1/auth/login` dan `POST /v1/auth/refresh` **wajib** `X-Organization-ID` (breaking contract v1.0.0, 2026-11-14) |
| Binding token ↔ tenant | Pada semua endpoint terautentikasi kecuali login/refresh, klaim `tenant_id` pada access token harus sama dengan tenant hasil resolusi header; mismatch → 401 (`tenant_mismatch`) — diadopsi 2026-11-16 (ADR-0019) |
| Peran | Tabel `roles` tetap global (`ADMIN`, `AUDITOR`, `USER`, `MANAGER`, `OPS`) |
| On-premise | Satu tenant `org-default`; header boleh default ke sana |
| Cloud | Banyak tenant dalam satu deployment bersama |

### 3.8 Structured Logging (ADR-0017)

| Fitur | Detail |
|-------|--------|
| Lima kategori | `errors` (galat/kegagalan), `generals` (peristiwa umum), `integrations` (integrasi eksternal), `timers` (durasi operasi), `emails` (pengiriman email — aktif untuk Package B; default `log-only`, `smtp` hanya saat dikonfigurasi) |
| Format | Structured logging ke stdout, satu event per baris; trace/span id diset via MDC |
| Tenant | Setiap entry membawa `tenant_id` bila tersedia |
| Retensi | Dikelola oleh platform log (mis. Loki/ELK), bukan di aplikasi |

### 3.9 Operasional & Deployment

| Fitur | Detail |
|-------|--------|
| Docker multi-stage | JRE 21, user non-root 10001:10001, profil prod |
| Backup/restore | Skrip bash dengan `pg_dump`/`pg_restore`, mode container |
| Uji restore CI | `.github/workflows/restore-drill.yml` cadangkan → hapus → pulihkan → verifikasi |
| CODEOWNERS | Pemilik untuk seluruh repo dan path sensitif |
| cspell | Konfigurasi ejaan untuk dokumentasi Bahasa Inggris |
| Provisioning tenant (Fase 1) | Endpoint OPS-only untuk membuat tenant dan bootstrap ADMIN pertama; idempoten, tervalidasi, dan tercatat di audit (ADR-0020, ADR-0023) |

---

### 3.10 Paket Hardening Keamanan (v1.1.0, 2026-11-16)

| Fitur | Detail |
|-------|--------|
| Binding token ↔ tenant | Klaim `tenant_id` pada access token wajib sama dengan tenant hasil resolusi `X-Organization-ID` pada setiap endpoint terautentikasi kecuali `/v1/auth/login` dan `/v1/auth/refresh` (refresh menambatkan ke tenant tersimpan, ADR-0018 poin 6); mismatch → 401 `tenant_mismatch` (ADR-0019) |
| Jenis token | Resource server menolak token dengan `token_type` selain `access`; refresh token (TTL 7 hari) tidak dapat dipakai sebagai Bearer |
| Verifikasi rantai audit → OPS | `GET /v1/audit-logs/verify` dibatasi peran `OPS`; ADMIN/AUDITOR → 403. Peran global `OPS` ditambahkan oleh migrasi V12 (tidak diberikan ke user mana pun otomatis); akun operasional dibuat manual per deployment |
| Retensi agregat 401 menyeluruh | Pembersihan `security_rejection_stats` kini berlaku untuk semua tenant (sebelumnya hanya `org-default` akibat fallback pada thread penjadwal) |
| HTTPS in-app | TLS terminated di aplikasi (`server.ssl.*`), tanpa reverse proxy; sertifikat dari CA internal (`Osprey Internal CA`), SAN `DNS:iam.osprey.service`, valid hingga 2029-02-18; port 9090 hanya melayani HTTPS (request HTTP → 400) |
| DNS & trust store | Klien harus resolve `iam.osprey.service` → host (DNS override router) dan mempercayai CA internal (import root cert sekali per klien) |
| Konteks tenant tanpa warisan thread | `TenantContext` tidak lagi diwariskan ke child thread (`InheritableThreadLocal` → `ThreadLocal`) |
| Penolakan header tercatat | 401 missing/unknown organisasi dicatat ke log WARN, metrik `iam.security.rejected`, dan agregat per menit (sebelumnya tidak tercatat) |

## 3.11 Paket Enhancement IAM (Package B, versi 1.3.0)

Paket enhancement ini ditambahkan atas keputusan Boss 2026-11-30 untuk menutup celah keamanan dan pengalaman pengguna yang masih terbuka setelah Paket A dan Paket Hardening Keamanan v1.1.0. Cakupan: fitur B1 hingga B5, diimplementasikan berurutan sesuai prioritas yang disetujui.

### 3.11.1 B1 — Multi-Factor Authentication (TOTP)

**Masalah bisnis:** Autentikasi saat ini hanya satu faktor (username/email + kata sandi). Jika kata sandi bocor (credential stuffing, phishing, malware), penyerang mendapatkan akses penuh ke akun. Auditor dan pelanggan menuntut multi-factor authentication (MFA) untuk mencapai NIST SP 800-63B Assurance Level 2.

**Tujuan & metrik sukses:** Pengguna dapat mengaktifkan TOTP sebagai faktor kedua. Setelah diaktifkan, login membutuhkan kode OTP 6 digit selain kata sandi. Target: 100% akun yang mengaktifkan MFA dilindungi terhadap login dengan kata sandi saja.

**Prioritas:** Wajib (B1, urutan 1).

**User stories & Acceptance Criteria:**

**US-B1-01** — Sebagai pengguna, saya ingin mengaktifkan TOTP pada akun saya, agar login membutuhkan faktor kedua selain kata sandi.
- Given pengguna sudah terautentikasi dan memiliki akun aktif dalam tenantnya,
  When pengguna meminta enroll MFA melalui endpoint MFA,
  Then sistem menghasilkan secret TOTP dan menampilkan QR code serta 8 kode cadangan (backup codes) sekali saja,
  And secret TOTP disimpan terenkripsi di database,
  And 8 kode cadangan disimpan sebagai hash SHA-256, masing-masing single-use.
- Given pengguna sudah mengaktifkan MFA,
  When pengguna login dengan kata sandi yang benar,
  Then sistem mengembalikan tantangan MFA (MFA_REQUIRED) dan tidak memberikan access token sepenuhnya sebelum kode OTP valid,
  And setelah kode OTP 6 digit diverifikasi, sistem mengeluarkan pasangan access token + refresh token.

**US-B1-02** — Sebagai pengguna, saya ingin memverifikasi kode OTP TOTP saat login, agar akses hanya diberikan jika kode cocok.
- Given tantangan MFA aktif untuk sesi login pengguna,
  When pengguna mengirim kode OTP 6 digit yang benar dalam jendela waktu 30 detik (±1 langkah toleransi),
  Then sistem menyelesaikan login dan menerbitkan access token serta refresh token.
- Given kode OTP salah atau kadaluwarsa,
  When pengguna mengirim kode tersebut,
  Then sistem menolak dengan 401 dan tidak menerbitkan token.

**US-B1-03** — Sebagai pengguna, saya ingin menonaktifkan MFA pada akun saya, agar saya bisa login tanpa faktor kedua jika hilang perangkat TOTP.
- Given pengguna sudah terautentikasi dan MFA aktif,
  When pengguna meminta nonaktifkan MFA dengan memvalidasi kata sandi saat ini,
  Then sistem menonaktifkan MFA dan menghapus secret TOTP serta kode cadangan,
  And aksi dicatat di audit_logs sebagai `MFA_DISABLED`.

**US-B1-04** — Sebagai ADMIN, saya ingin menonaktifkan MFA untuk pengguna lain yang hilang perangkat, agar akun dapat diakses kembali.
- Given pemanggil memiliki peran ADMIN dalam tenant yang sama dengan target pengguna,
  When ADMIN meminta nonaktifkan MFA untuk pengguna lain,
  Then sistem menonaktifkan MFA untuk pengguna target dan mencabut seluruh sesi serta refresh token miliknya,
  And aksi dicatat di audit_logs sebagai `MFA_DISABLED_BY_ADMIN`.

**Aturan bisnis & edge cases:**
- MFA bersifat opsional per pengguna (opt-in, tidak dipaksa secara global).
- Kode cadangan (backup codes): 8 kode, masing-masing dapat digunakan satu kali saja, lalu tidak valid lagi.
- Jika pengguna hilang perangkat TOTP dan kehabisan kode cadangan, hanya ADMIN (atau mekanisme recovery terpisah) yang dapat menonaktifkan MFA.
- Semua operasi MFA dipertahankan tenant-scoped (WHERE tenant_id = :currentTenantId).
- Gagal verifikasi OTP berulang tidak mengakibatkan kunci akun (terpisah dari aturan kunci akun pada kata sandi).

---

### 3.11.2 B4 — Rate Limiting Terdistribusi (Redis)

**Masalah bisnis:** Rate limiter saat ini menyimpan counter dalam memori setiap instance (ConcurrentHashMap). Dalam deployment multi-instance, batas efektif berkali lipat karena setiap instance melacak sendiri. Ini melemahkan proteksi brute force pada endpoint login.

**Tujuan & metrik sukses:** Counter rate limit bersama di semua instance melalui Redis. Jika Redis down, sistem tetap melayani permintaan (fail-open) dengan peringatan di log.

**Prioritas:** Wajib (B4, urutan 2).

**User stories & Acceptance Criteria:**

**US-B4-01** — Sebagai operator, saya ingin rate limit pada endpoint autentikasi berlaku bersama di semua instance, agar penyerang tidak bisa melampaui batas dengan membagi lalu lintas ke banyak instance.
- Given deployment dengan 2 atau lebih instance di belakang load balancer,
  When klien mengirim permintaan login berulang melalui instance yang berbeda,
  Then total permintaan yang dihitung adalah gabungan dari semua instance, tidak melebihi `max-requests` per `window` yang ditetapkan.
- Given Redis tidak tersedia (down),
  When permintaan login datang,
  Then sistem tetap melayani permintaan (fail-open) dan mencatat peringatan ke log WARN.

**Aturan bisnis & edge cases:**
- Rate limit hanya berlaku pada endpoint `/v1/auth/*` (login, refresh, register, forgot-password).
- Kunci rate limit berdasarkan alamat IP klien (diketahui via `forward-headers-strategy=native` hanya dari proxy internal).
- Redis key dengan TTL otomatis sama dengan window durasi (tidak perlu pembersihan manual).
- Fail-open memprioritaskan ketersediaan layanan selama gangguan Redis.

---

### 3.11.3 B2 — Pendaftaran Mandiri (Self-Registration) + Verifikasi Email

**Masalah bisnis:** Saat ini hanya ADMIN yang dapat membuat pengguna. Pelanggan yang ingin menambahkan pengguna sendiri harus melalui ADMIN, yang tidak scalable untuk multi-tenant atau SaaS onboarding.

**Tujuan & metrik sukses:** Pengguna baru dapat mendaftar sendiri melalui endpoint publik, dengan verifikasi ke milikan email. Akun baru mulai dalam status PENDING dan menjadi ACTIVE setelah verifikasi email.

**Prioritas:** Wajib (B2, urutan 3).

**User stories & Acceptance Criteria:**

**US-B2-01** — Sebagai calon pengguna, saya ingin mendaftar sendiri dengan email dan kata sandi, agar saya tidak perlu menunggu ADMIN membuat akun.
- Given permintaan pendaftaran publik tanpa autentikasi,
  When calon pengguna mengirim username, email, kata sandi, dan organization ID yang valid,
  Then sistem membuat `RegistrationInvite` dengan token verifikasi, masa berlaku 24 jam, status PENDING,
  And sistem memanggil `NotificationPort` untuk mengirim email verifikasi berisi link dengan token; saat `iam.notification.mode=smtp` email dikirim melalui Brevo SMTP, saat `log-only` pengiriman ditahan dan hanya metadata yang dicatat,
  And akun belum dapat login sebelum email diverifikasi.

**US-B2-02** — Sebagai pengguna baru, saya ingin memverifikasi email saya melalui link yang dikirim, agar akun saya diaktifkan.
- Given pengguna menerima email verifikasi dengan token,
  When pengguna membuka link verifikasi dengan token yang valid dan belum kadaluwarsa,
  Then sistem menandai invite sebagai USED, membuat pengguna dalam status ACTIVE dengan peran `USER` (default),
  And aksi dicatat di audit_logs sebagai `USER_REGISTERED`.
- Given token verifikasi sudah kadaluwarsa atau sudah digunakan,
  When pengguna membuka link verifikasi,
  Then sistem menolak dengan 400 atau 410 dan tidak mengaktifkan akun.

**Aturan bisnis & edge cases:**
- Pendaftaran publik tidak perlu autentikasi, tetapi tetap rate-limited oleh rate limiter yang ada.
- Username dan email unik per tenant (tenant-scoped identity yang sudah ada).
- Token verifikasi sekali pakai dan kedaluwarsa dalam 24 jam.
- Layanan email menggunakan **Brevo SMTP relay** (free tier: 300 email/hari, kuota gabungan dev+prod, tanpa rollover); host, port, SMTP login, SMTP key, dan `MAIL_FROM` dikelola via environment variable, tidak di-commit ke repo.
- Mode notifikasi dikontrol `IAM_NOTIFICATION_MODE`: `smtp` mengirim email nyata; `log-only` menahan pengiriman dan hanya mencatat metadata. Nilai kosong atau tidak disetel diperlakukan sebagai `log-only` (fail-safe).
- Jika layanan email tidak tersedia atau mode `log-only` aktif, pendaftaran tetap diterima (token tetap dibuat) dan kegagalan/penahanan dicatat ke log (fail-online untuk pendaftaran).
- Token verifikasi dan reset **tidak boleh** dicetak ke log produksi, termasuk saat mode `log-only`; log hanya boleh memuat metadata seperti `to`, `subject`, dan status pengiriman.

---

### 3.11.4 B3 — Lupa Kata Sandi (Forgot Password) via Email

**Masalah bisnis:** Reset kata sandi saat ini hanya bisa dilakukan ADMIN. Pengguna yang lupa kata sandi tidak dapat mengembalikan akses tanpa kontak ADMIN, sehingga beban support tinggi dan pengalaman pengguna buruk.

**Tujuan & metrik sukses:** Pengguna dapat meminta reset kata sandi melalui email. Token reset single-use berlaku 1 jam. Setelah reset berhasil, seluruh sesi dan refresh token pengguna dicabut.

**Prioritas:** Wajib (B3, urutan 4).

**User stories & Acceptance Criteria:**

**US-B3-01** — Sebagai pengguna yang lupa kata sandi, saya ingin meminta reset kata sandi via email, agar saya dapat mengembalikan akses tanpa ADMIN.
- Given permintaan lupa kata sandi publik dengan email yang terdaftar dalam tenant,
  When sistem menerima permintaan,
  Then sistem membuat `PasswordResetToken` dengan masa berlaku 1 jam, status unused,
  And sistem memanggil `NotificationPort` untuk mengirim email reset berisi link dengan token; saat `iam.notification.mode=smtp` email dikirim melalui Brevo SMTP, saat `log-only` pengiriman ditahan dan hanya metadata yang dicatat,
  And respons API identik baik email terdaftar maupun tidak (mencegah email enumeration).

**US-B3-02** — Sebagai pengguna, saya ingin mengatur kata sandi baru dengan token reset, agar kata sandi lama tidak dapat digunakan lagi.
- Given pengguna memiliki token reset yang valid dan belum kadaluwarsa,
  When pengguna mengirim token + kata sandi baru yang memenuhi kebijakan kekuatan kata sandi,
  Then sistem menandai token sebagai used, memperbarui hash kata sandi, menghapus riwayat gagal login,
  And mencabut seluruh sesi dan refresh token milik pengguna,
  And aksi dicatat di audit_logs sebagai `PASSWORD_RESET`.
- Given token reset salah, kadaluwarsa, atau sudah digunakan,
  When pengguna mencoba reset,
  Then sistem menolak dengan 400 dan tidak mengubah kata sandi.

**Aturan bisnis & edge cases:**
- Respons identik untuk email terdaftar dan tidak terdaftar (anti-enumerasi).
- Token reset sekali pakai, kedaluwarsa dalam 1 jam.
- Setelah reset, seluruh sesi dan refresh token dicabut (token yang dicuri tidak berlaku lagi).
- Kata sandi baru divalidasi oleh `PasswordPolicy` yang sudah ada (panjang 8–72, minimal satu huruf dan satu angka).
- Layanan email menggunakan Brevo SMTP relay dengan mode `smtp` atau `log-only` sesuai `IAM_NOTIFICATION_MODE`; konfigurasi via environment variable. Mode `log-only` menahan email dan tidak mencetak token ke log.

**Kamus Istilah Email (CR-EMAIL-BREVO-001):**

| Istilah | Padanan teknis | Catatan |
|---------|----------------|---------|
| SMTP relay | `smtp-relay.brevo.com` | Brevo SMTP host; port 587 dengan STARTTLS |
| SMTP key | `SMTP_KEY` | Kredensial Brevo, bukan API key; hanya ditampilkan sekali saat dibuat |
| SMTP login | `SMTP_USERNAME` | Username SMTP dari halaman SMTP Brevo; bukan alamat `MAIL_FROM` |
| Sender | `MAIL_FROM` | Alamat pengirim yang terdaftar di Brevo dan domainnya terautentikasi |
| Domain authentication | Brevo code + DKIM + DMARC | Status domain harus `Authenticated` sebelum kirim nyata |
| Log-only | `IAM_NOTIFICATION_MODE=log-only` | Menahan pengiriman; hanya metadata yang dicatat |
| Fail-safe | default `log-only` | Jika konfigurasi kosong, email tidak keluar ke pengguna nyata |

---

### 3.11.5 B5 — Access Token Blocklist (Pencabutan Langsung)

**Masalah bisnis:** Access token JWT berlaku 15 menit dan tidak dapat dicabut segera setelah terbit. Jika token dicuri, tetap valid hingga kadaluwarsa (maksimal 15 menit), yang terlalu lama untuk respons insiden.

**Tujuan & metrik sukses:** Access token dapat dicabut segera melalui blocklist (daftar cabut). Token yang dicabut ditolak dengan 401 `token_revoked` sebelum validasi Bearer.

**Prioritas:** Wajib (B5, urutan 5).

**User stories & Acceptance Criteria:**

**US-B5-01** — Sebagai pengguna, saya ingin mencabut access token saya sendiri,agar token yang mungkin dicuri tidak dapat digunakan lagi.
- Given pengguna sudah terautentikasi dengan access token yang memiliki `jti`,
  When pengguna meminta pencabutan token sendiri,
  Then sistem menambahkan `jti` ke tabel `revoked_access_tokens` dengan masa berlaku sesuai token,
  And request berikutnya dengan token yang dicabut ditolak dengan 401 `token_revoked`.

**US-B5-02** — Sebagai ADMIN, saya ingin mencabut semua access token pengguna lain, agar akses pengguna yang dicurigai dapat dimatikan segera.
- Given pemanggil memiliki peran ADMIN dalam tenant yang sama,
  When ADMIN meminta pencabutan semua token untuk pengguna target,
  Then sistem menambahkan semua `jti` aktif pengguna target ke blocklist,
  And seluruh access token pengguna target ditolak dengan 401 `token_revoked`.

**Aturan bisnis & edge cases:**
- Setiap access token sudah memiliki klaim `jti` (JWT ID) dari penerbit token yang ada.
- Filter blocklist dipasang sebelum `BearerTokenAuthenticationFilter` dalam rantai filter Spring Security.
- Pemeriksaan blocklist menggunakan cache singkat (maksimal 30 detik) untuk menghindari query database pada setiap request; cache di-invalidate saat pencabutan.
- Tabel `revoked_access_tokens` dibersihkan secara berkala (entry yang kadaluwarsa dihapus setiap jam, sejalan dengan TTL access token 15 menit).
- Pencabutan access token tidak mencabut refresh token (terpisah dari mekanisme rotasi refresh token yang ada).

---

## 4. Batasan yang Diketahui (Package A tidak mencakup)

- WORM / penyimpanan append-only eksternal untuk jejak audit
- Integrasi SAML atau OIDC

*Catatan:* Rate limit terdistribusi, pencabutan access token langsung, dan pendaftaran mandiri **sudah ditangani dalam Package B** (§3.11 B1–B5).

**Batasan email (CR-EMAIL-BREVO-001):**

- Brevo Free Plan membatasi **300 email/hari** untuk seluruh akun; kuota **gabungan dev+prod**, tidak rollover, dan kampanye marketing dihitung bersamaan dengan email transaksional.
- Satu akun Brevo hanya boleh memakai dua SMTP key (`iam-service-dev`, `iam-service-prod`); sub-account Brevo tidak tersedia di Free Plan.
- Domain pengirim wajib berstatus **Authenticated** (Brevo code + DKIM + DMARC) dan alamat `MAIL_FROM` wajib terdaftar sebagai sender; propagasi DNS dapat memakan waktu hingga 48 jam.
- SMTP key yang tidak pernah sukses mengirim dalam **90 hari** dapat dinonaktifkan Brevo; key harus dirotasi saat dibutuhkan.
- Mode `log-only` adalah default fail-safe; mengaktifkan `smtp` tanpa konfigurasi lengkap tidak boleh mengirim email ke pengguna nyata.

---

## 5. Kriteria Terima (Acceptance Criteria)

*Criteria Package A dan Paket Hardening v1.1.0 tetap berlaku, ditambah berikut untuk Package B:*

- [ ] MFA TOTP: enroll menghasilkan secret + QR code + 8 backup codes (single-use, hash SHA-256)
- [ ] MFA TOTP: login dengan MFA aktif mengembalikan tantangan MFA_REQUIRED sebelum token diterbitkan
- [ ] MFA TOTP: kode OTP salah atau kadaluwarsa ditolak 401, tidak menghasilkan token
- [ ] MFA TOTP: ADMIN dapat menonaktifkan MFA untuk pengguna lain dalam tenant yang sama
- [ ] Rate limiting terdistribusi: counter bersama di semua instance melalui Redis, tidak melebihi `max-requests` per `window`
- [ ] Rate limiting terdistribusi: Redis down → sistem tetap melayani (fail-open) + log WARN
- [ ] Self-registration: endpoint publik membuat `RegistrationInvite` (24 jam, PENDING) dan mengirim email verifikasi
- [ ] Self-registration: verifikasi email dengan token valid mengaktifkan akun sebagai `USER` (ACTIVE)
- [ ] Self-registration: token kadaluwarsa atau sudah digunakan ditolak, akun tidak diaktifkan
- [ ] Forgot password: respons identik untuk email terdaftar dan tidak terdaftar (anti-enumerasi)
- [ ] Forgot password: token reset berlaku 1 jam, single-use; setelah reset, seluruh sesi dan refresh token dicabut
- [ ] Access token blocklist: token yang dicabut ditolak 401 `token_revoked` sebelum validasi Bearer
- [ ] Access token blocklist: ADMIN dapat mencabut semua token pengguna lain dalam tenant yang sama
- [ ] Semua fitur Package B dipertahankan tenant-scoped (WHERE tenant_id = :currentTenantId)
- [ ] Cakupan kode minimal 80 persen per kelas untuk kelas baru Package B (JaCoCo)
- [ ] Checkstyle 0 pelanggaran, SpotBugs ambang Medium lolos
- [ ] Notifikasi email: `IAM_NOTIFICATION_MODE` kosong atau tidak disetel → mode `log-only` (fail-safe), tidak ada email keluar
- [ ] Notifikasi email: `IAM_NOTIFICATION_MODE=smtp` → email dikirim melalui Brevo SMTP relay; `log-only` → email ditahan
- [ ] Notifikasi email: nilai mode selain `smtp`/`log-only` → aplikasi gagal start karena tidak ada bean `NotificationPort`
- [ ] Notifikasi email: mode `log-only` di produksi tidak mencetak token verifikasi/reset atau body email; hanya metadata dan status
- [ ] Notifikasi email: SMTP key, SMTP login, dan `MAIL_FROM` tidak pernah dicetak ke log atau masuk repository

---

## 7. Pertanyaan Terbuka

Terjawab pada diskusi 2026-11-30:

- [TERJAWAB 2026-12-02] Email provider: **Brevo SMTP relay** dipilih untuk CR-EMAIL-BREVO-001 (free tier 300/hari), menggantikan SendGrid yang gagal diverifikasi nomor. Satu akun Brevo dipakai bersama dev+prod dengan dua SMTP key; mode `smtp`/`log-only` dikontrol `IAM_NOTIFICATION_MODE`, default `log-only`.
- [TERJAWAB 2026-11-30] Scope Package B: B1–B5 dibangun sekarang, prioritas MFA → Redis → Self-reg → Forgot password → Blocklist.
- [TERJAWAB 2026-11-30] Timeline: secepatnya, tapi realistis dan hati-hati, hindari kesalahan yang tidak perlu.

Masih terbuka:

- [TERBUKA] Pemicu kuantitatif Fase 2 self-registration — angka threshold belum ditetapkan; usulan awal: ≥1 tenant nyata meminta onboarding mandiri.
- [TERBUKA] Vendor WAF final (rencana: Cloudflare) — diputuskan saat deployment cloud pertama yang nyata, bersama cloud provider dan anggaran.
- [TERBUKA] Prosedur tertulis grant/revoke dan serah-terima akun OPS (siapa approve, kapan review) — apakah perlu ditambahkan ke `docs/07-DEPLOYMENT.md` §13?
- [TERJAWAB 2026-12-04] Default mode notifikasi: `log-only` (fail-safe). Opsi Brevo SMTP tersedia di dev dan prod melalui `IAM_NOTIFICATION_MODE=smtp`; konfigurasi via environment variable, tidak di-commit ke repo.
- [TERBUKA] Domain yang diautentikasi di Brevo: `osprey.service` atau subdomain `mail.osprey.service`?
- [TERBUKA] Sender: dua alamat (`dev-no-reply@`, `no-reply@`) atau satu alamat untuk dev+prod?
- [TERBUKA] SMTP key `iam-service-dev`: disimpan untuk uji kirim atau dihapus karena dev default `log-only`?

- **Peran tetap global** (`ADMIN`, `AUDITOR`, `USER`, `MANAGER`, `OPS`); **tidak ada peran kustom per tenant**. Izin/peran yang khusus untuk aplikasi tenant dikelola oleh aplikasi tenant masing-masing, bukan oleh IAM ini (ADR-0021)
- **Multi-organisasi dalam satu akun** belum ada; satu akun terikat satu tenant (ADR-0018)
- **Email Package B**: verifikasi email dan lupa password sudah masuk scope; default `log-only` (fail-safe), mode `smtp` hanya aktif bila `IAM_NOTIFICATION_MODE=smtp` dan konfigurasi Brevo lengkap
- **Eksposur cloud publik wajib berada di balik WAF/API gateway**; rencana Cloudflare, vendor final diputuskan saat deployment cloud pertama yang nyata; rate limit per instance di §4 tidak cukup untuk internet publik
- **Tooling provisioning tenant Fase 1 dibangun di revisi ini**; onboarding cloud tetap admin-provisioned — tenant dibuat dan ADMIN pertama di-bootstrap oleh tim OPS lewat endpoint OPS-only (ADR-0020, ADR-0023). Self-registration tetap ditunda ke Fase 2.
- **Self-registration** ditunda ke Fase 2 bersyarat (lihat §7)
- **Operator OPS adalah tim**, bukan orang tunggal: beberapa akun OPS per deployment, dengan grant/revoke dan serah-terima terdokumentasi (`docs/07-DEPLOYMENT.md` §13); cloud via tim OPS default-org, on-premise via DBA (SQL langsung)

Multi-tenancy dan structured logging **sudah masuk ruang lingkup** pada 2026-11-14 (diimplementasikan lewat ADR-0016 dan ADR-0017). Paket hardening keamanan (§3.10) masuk ruang lingkup pada 2026-11-16 (ADR-0019, migrasi V12, TLS).

---

## 5. Kriteria Terima (Acceptance Criteria)

- [ ] Semua endpoint `/v1` teruji dengan integrasi Testcontainers PostgreSQL 16
- [ ] Cakupan kode minimal 80 persen per kelas (JaCoCo)
- [ ] Checkstyle 0 pelanggaran
- [ ] SpotBugs ambang Medium lolos
- [ ] SBOM CycloneDX 1.6 dihasilkan pada `verify`
- [ ] Trivy memindai image Docker (HIGH/CRITICAL dengan perbaikan)
- [ ] Docker image build berhasil dan berjalan sebagai non-root
- [ ] Uji restore otomatis di CI lolos
- [ ] Prometheus scrape mengembalikan metrik yang diharapkan
- [ ] Identitas tenant-scoped: `UNIQUE(tenant_id, username)` dan `UNIQUE(tenant_id, email)` pada database target
- [ ] `POST /v1/auth/login` dan `POST /v1/auth/refresh` menolak permintaan tanpa `X-Organization-ID` (400/401)
- [ ] Isolasi lintas tenant terverifikasi otomatis (pengguna tenant A tidak melihat data tenant B)
- [ ] Binding token ↔ tenant: request dengan token tenant A + header `X-Organization-ID: tenant-b` ditolak **401 `tenant_mismatch`** (ADR-0019, `TenantBindingIntegrationTest`)
- [ ] Resource server menolak token dengan `token_type` selain `access` (refresh token tidak bisa dipakai sebagai Bearer)
- [ ] `GET /v1/audit-logs/verify` → **403** untuk `ADMIN`/`AUDITOR`, **200** untuk `OPS` (V12)
- [ ] Migrasi **V12** (seed role `OPS`) tercatat sukses di `flyway_schema_history`
- [ ] HTTPS aktif di production; request HTTP plain ditolak (400)
- [ ] Isolasi tenant pada verify: hanya akun `OPS` yang dapat membaca verifikasi rantai lintas tenant
- [ ] `POST /v1/tenants` → **201** untuk tenant baru, **200** untuk `organization_id` yang sama (idempoten), **403** untuk peran selain `OPS`
- [ ] `POST /v1/tenants/{organizationId}/bootstrap-admin` → **201** untuk ADMIN pertama, **200** untuk pengulangan, **404** untuk organisasi tidak dikenal, **403** untuk non-OPS
- [ ] Aksi `TENANT_PROVISIONED` tercatat di `audit_logs` beserta actor dan `organization_id`

## 6. Rilis

Versi saat ini: **`1.2.0`** (2026-11-20, belum dirilis) — Phase 1 provisioning tenant (ADR-0020, ADR-0023): endpoint OPS-only `POST /v1/tenants` dan `POST /v1/tenants/{organizationId}/bootstrap-admin`, serta `GET /v1/tenants/current`. Versi produksi aktif tetap `1.1.3`.

Versi sebelumnya: **`1.1.0`** (2026-11-16) — Package A + **Paket Hardening Keamanan** (§3.10):
binding klaim `tenant_id` ↔ tenant hasil resolusi header (ADR-0019), penegakan `token_type=access`,
pembatasan `GET /v1/audit-logs/verify` ke peran `OPS` (V12), dan HTTPS in-app (CA internal,
`iam.osprey.service`). Deployed ke host LAN 2026-11-16 dengan rollback exercise terbukti
(1.1.0 → 1.0.1 → 1.1.0). Grade rilis: **A-** (`docs/07-DEPLOYMENT.md` §12).

Riwayat rilis:
- `1.0.0` (2026-11-14) — Paket A (Fase 1–6) + multi-tenancy ADR-0016/0018 + structured logging ADR-0017
- `1.0.1` (2026-11-14/15) — perbaikan BUG-TENANT-005 + dependensi CI
- `1.1.0` (2026-11-16) — Paket Hardening Keamanan (ADR-0019, V12, TLS)
- `1.2.0` (2026-11-20, belum dirilis) — Phase 1 provisioning tenant; tanpa migrasi database dan tanpa perubahan kontrak lama

PRD ini sebelumnya tertinggal (masih menyebut `0.1.0` dan `[Belum Dirilis]`) — diperbarui pada 2026-11-14,
dan diperbarui lagi pada **2026-11-16** agar sinkron dengan v1.1.0 (`CHANGELOG.md`, `ADR-0019`, `10-PENTEST.md`).

Penambahan scope berikutnya (selain Paket A/v1.1.0) hanya boleh masuk lewat revisi PRD ini
atau ADR baru — bukan dilaksanakan diam-diam di bawah label "perbaikan".

## 7. Pertanyaan Terbuka

Terjawab pada diskusi cloud 2026-11-16:

- [TERJAWAB 2026-11-16] Peran OPS & akun operasional: akun OPS dibuat per deployment (bukan per tenant); operator adalah **tim** dengan beberapa akun dan serah-terima terdokumentasi. Cloud: tim OPS default-org mem-provisioning tenant baru beserta ADMIN pertamanya; on-premise: DBA via SQL langsung. OPS tetap global lintas tenant dan tidak menempel ke organisasi mana pun (`docs/07-DEPLOYMENT.md` §13, ADR-0020).
- [TERJAWAB 2026-11-16] Self-registration: tetap di luar scope. Hanya masuk Fase 2 bila ada demand nyata — pemicu: ≥1 tenant/paying customer meminta onboarding mandiri, atau beberapa prospek meminta hal yang sama. Masuk lewat revisi PRD + ADR baru + threat model + infra email; bukan lewat label "perbaikan".
- [TERJAWAB 2026-11-16] CORS produksi: **same-origin** — frontend dan API dilayani dari domain yang sama (`iam.osprey.service`); tidak ada ACAO lintas origin untuk klien browser publik.
- [TERJAWAB 2026-11-16] Multi-organisasi dalam satu akun: tetap ditunda; lihat daftar terbuka di bawah.

Masih terbuka:

- [TERBUKA] Multi-organisasi dalam satu akun (mis. 1 user = 2 org) — belum ada; model "1 akun = 1 tenant" (ADR-0018). Bila ada requirement nyata, perlu ADR baru (opsi membership `tenant_users`, ADR-0019 Alternative B).
- [TERBUKA] Pemicu kuantitatif Fase 2 self-registration — angka threshold belum ditetapkan; usulan awal: ≥1 tenant nyata meminta onboarding mandiri.
- [TERBUKA] Vendor WAF final (rencana: Cloudflare) — diputuskan saat deployment cloud pertama yang nyata, bersama cloud provider dan anggaran.
- [TERJAWAB 2026-12-02] Infra email: **Brevo SMTP relay** dipilih (CR-EMAIL-BREVO-001); detail mode dan batasan ada di §3.11.3–§3.11.4 dan §4.
- [TERJAWAB 2026-11-20] Pembangunan tooling provisioning Fase 1 (ADR-0020) — Boss memerintahkan eksekusi penuh Phase 1 tanpa Phase 2 self-service. Cakupan: endpoint OPS-only, validasi, idempotensi, audit `TENANT_PROVISIONED`, bootstrap ADMIN pertama via endpoint, runbook, dan pengujian (ADR-0023).
- [TERBUKA] Prosedur tertulis grant/revoke dan serah-terima akun OPS (siapa approve, kapan review) — apakah perlu ditambahkan ke `docs/07-DEPLOYMENT.md` §13?

---

## 8. Change Request CR-2026-11-20 — User Info (DRAF, detail menyusul)

> Status: **DITUTUP 2026-11-20**. Pembahasan User Info/HRIS dipindahkan ke project terpisah sesuai keputusan Boss. Bagian ini dipertahankan hanya sebagai catatan riwayat Change Request dan tidak menjadi dasar implementasi di iam-service.

### 8.1 Kondisi Saat Ini — Fakta dari Kode

| Hal | Kondisi saat ini | Sumber |
|-----|------------------|--------|
| Field identitas pengguna | `id`, `tenant_id`, `username`, `email`, `password_hash`, `active`, `failed_login_attempts`, `locked_until`, `created_at`, `updated_at`, `version`, `roles` | `src/main/java/id/osprey/iamservice/domain/user/User.java`, `infrastructure/persistence/UserJpaEntity.java` |
| Tabel penyimpanan | `users` berisi `id`, `username`, `email`, `password_hash`, `active`, `created_at`, `updated_at`; kolom lain ditambahkan migrasi berikutnya | `src/main/resources/db/migration/V1__create_schema.sql`, `V3__add_version_to_users.sql`, `V4__add_auth_and_audit.sql`, `V9__add_tenant_id.sql` |
| Kontrak baca | `GET /v1/users` (ADMIN/AUDITOR) dan `GET /v1/users/{id}` (ADMIN/AUDITOR atau pemilik akun) mengembalikan `UserResponse` berisi `id`, `username`, `email`, `active`, `version`, `roles` | `docs/04-API-SPEC.yaml` |
| Tata kelola perubahan | Penambahan scope hanya boleh lewat revisi PRD atau ADR baru | Bagian 6 dokumen ini |

Belum ada tabel, entity, atau endpoint bernama User Info di repositori saat ini.

### 8.2 Problem Statement

**[PERLU KONFIRMASI]** Boss belum menyampaikan masalah bisnis yang mendorong permintaan ini, pemilik kebutuhan, dan dampak terukur yang diharapkan. Tanpa itu, draf ini tidak boleh dianggap sebagai persetujuan scope. Kalimat berikut adalah templat, bukan fakta:

> **[PERLU KONFIRMASI]** [Peran] mengalami [hambatan] saat [situasi], sehingga [dampak terukur]. Bukti: [sumber data].

### 8.3 Asumsi & Pertanyaan Terbuka

| ID | Pertanyaan | Status | Pemilik |
|----|------------|--------|---------|
| Q-INFO-01 | Field apa saja yang termasuk informasi lengkap User? Tipe data, panjang maksimum, wajib atau opsional, serta formatnya? | **[PERLU KONFIRMASI]** | Boss |
| Q-INFO-02 | Apakah data disimpan di tabel terpisah berelasi 1:1 ke `users`, atau sebagai kolom tambahan pada `users`? | **[PERLU KONFIRMASI]** — Boss memilih menunggu detail | Boss + Tahap 3 |
| Q-INFO-03 | Siapa yang boleh membaca dan mengubah data ini: pemilik akun saja, ADMIN/AUDITOR, atau kombinasi keduanya? | **[PERLU KONFIRMASI]** | Boss |
| Q-INFO-04 | Apakah field ini sensitif sehingga perlu aturan enkripsi, retensi, atau pengecualian dari `GET /v1/users`? | **[PERLU KONFIRMASI]** | Boss + Tahap 3 |
| Q-INFO-05 | Apakah pencarian `q` dan pengurutan pada `GET /v1/users` perlu mencakup field baru? | **[PERLU KONFIRMASI]** | Boss |
| Q-INFO-06 | Apakah perubahan data ini harus tercatat di `audit_logs` dengan aksi baru? | **[PERLU KONFIRMASI]** | Boss |

### 8.4 Kamus Istilah (Glossary)

| Istilah | Padanan teknis | Catatan |
|---------|----------------|---------|
| User Info | `user profile` / `user info` | Nama final menunggu keputusan Tahap 3 |
| Informasi lengkap User | `profile fields` | Daftar field belum ditetapkan |
| Data pribadi | `personal data` | Status sensitivitas menunggu konfirmasi Q-INFO-04 |

### 8.5 Ruang Lingkup MVP (MoSCoW) — DRAF

| Prioritas | Kebutuhan | Alasan | Status |
|-----------|-----------|--------|--------|
| Must | Boss menetapkan daftar field, tipe, batas panjang, dan aturan akses sebelum Tahap 3 dimulai | Tanpa itu kontrak API dan migrasi tidak bisa dikunci | **[PERLU KONFIRMASI]** |
| Should | Data User Info dapat dibaca lewat endpoint yang sudah ada atau endpoint baru menurut kontrak Tahap 3 | Mengikuti pola `UserResponse` yang berlaku | Draf |
| Could | Pencarian dan pengurutan menggunakan field baru | Bergantung pada jawaban Q-INFO-05 | Draf |
| Won't | Perubahan pada `roles`, kata sandi, status `active`, dan mekanisme autentikasi | Fitur ini hanya menambah informasi profil | Draf |

Prioritas di atas belum disetujui dan tidak boleh dipakai sebagai dasar estimasi.

### 8.6 User Stories & Acceptance Criteria (DRAF)

**US-INFO-01** — Sebagai ADMIN atau AUDITOR, saya ingin membaca informasi lengkap User, agar saya dapat memverifikasi identitas pengguna dalam tenant saya.

- Given tenant dan akun dengan peran ADMIN atau AUDITOR sudah terautentikasi serta memiliki `X-Organization-ID` yang cocok,
  When saya meminta User Info untuk satu `id` pengguna,
  Then sistem mengembalikan field yang disetujui di Q-INFO-01 **[PERLU KONFIRMASI]** dan tidak mengembalikan `password_hash`.
- Given pemanggil bukan ADMIN/AUDITOR dan bukan pemilik akun,
  When saya meminta User Info pengguna lain,
  Then sistem menolak dengan 403 menurut aturan akses yang ditetapkan di Q-INFO-03 **[PERLU KONFIRMASI]**.
- Given `id` tidak ditemukan di tenant pemanggil,
  When saya meminta User Info,
  Then sistem mengembalikan 404.

**US-INFO-02** — Sebagai pemilik akun, saya ingin mengubah data profil saya, agar data kontak saya tetap mutakhir.

- Given aturan akses di Q-INFO-03 sudah disetujui **[PERLU KONFIRMASI]**,
  When pemilik akun mengirim perubahan field profil yang valid,
  Then sistem menyimpan perubahan dan mengembalikan data terbaru.
- Given salah satu field melebihi batas panjang atau format yang ditetapkan di Q-INFO-01 **[PERLU KONFIRMASI]**,
  When perubahan dikirim,
  Then sistem menolak dengan 400 dan mencantumkan field yang tidak valid.

Acceptance criteria di atas sengaja belum menyebut nama field, tipe, atau endpoint. Menuliskannya sekarang berarti mengarang kontrak.

### 8.7 Alur Routing Perubahan (Mermaid)

```mermaid
flowchart LR
    A[Boss kirim detail field] --> B[Tahap 1 BA: kunci PRD bagian 8]
    B --> C{Detail lengkap?}
    C -- Tidak --> A
    C -- Ya --> D[Tahap 3 SA: ADR, ERD, API spec]
    D --> E[Tahap 4 BE: migrasi, domain, DTO, endpoint]
    E --> F[Tahap 6 QA: test plan dan otomatisasi]
    F --> G[Tahap 7 SEC: audit keamanan]
```

Tahap 2 dan Tahap 5 tidak berlaku karena layanan ini hanya menyediakan REST API.

### 8.8 Dokumen Terdampak (belum diubah)

| Dokumen | Pemilik tahap | Yang akan berubah setelah detail disetujui | Status |
|---------|---------------|--------------------------------------------|--------|
| `docs/01-PRD.md` bagian 8 | Tahap 1 (BA) | Draf ini menjadi kebutuhan final | Ditulis sekarang |
| `docs/03-ARCHITECTURE.md` | Tahap 3 (SA) | Model domain, skema tabel, NFR privasi | Menunggu |
| `docs/04-API-SPEC.yaml` | Tahap 3/4 (SA/BE) | `UserResponse`, request body, endpoint baca dan ubah | Menunggu |
| `docs/08-CODEBASE-MAP.md` | Tahap 4 (BE) | Entity, port, adapter, DTO, controller | Menunggu |
| `docs/06-TEST-PLAN.md` | Tahap 6 (QA) | Skenario positif, negatif, batas, hak akses | Menunggu |
| `docs/07-DEPLOYMENT.md` | Tahap 7 (SEC) | Migrasi produksi dan pemeriksaan keamanan | Menunggu |

Menurut Role Lock, BA dilarang mengubah dokumen Tahap 3 sampai Tahap 7. Daftar di atas hanya catatan dampak, bukan izin edit.

### 8.9 Gate Eksekusi

Tidak ada migrasi, entity, DTO, endpoint, atau test yang ditulis sebelum Q-INFO-01 sampai Q-INFO-06 dijawab dan draf ini disetujui. Persetujuan draf tidak otomatis membuka izin Tahap 3; Boss perlu memberi perintah lanjutan setelah detail diterima.
