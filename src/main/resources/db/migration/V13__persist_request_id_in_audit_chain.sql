-- V13: persist requestId in audit_logs and include it in the hash chain v2.
--
-- Kenapa diperlukan:
--   - LoggingAdapter already places requestId into MDC on every request, but
--     audit_logs has no correlation column. Linking a business audit row to the
--     operational log of the same request currently relies on actorUserId plus
--     createdAt, which is ambiguous under concurrency.
--   - The hash chain covers action, actor, target, details, and time, but not
--     the correlation id itself. Without requestId in the hash, request_id
--     could be edited silently without /verify noticing.
--
-- Pendekatan (ADR-0026, pilihan A):
--   1. Add column audit_logs.request_id VARCHAR(36) (nullable for historical
--      rows) and its index.
--   2. Buat audit_log_hash_v2 yang payload-nya menambahkan
--      COALESCE(p_request_id, '') setelah details.
--   3. Update trigger audit_logs_assign_hash() untuk memanggil v2 dan
--      menyimpan NEW.request_id.
--   4. Backfill semua baris existing secara sequential menurut id, setting
--      prev_hash dan entry_hash dengan v2. Baris lama memiliki request_id =
--      NULL dan di-hash dengan string kosong — sengaja dan stabil.
--
-- Deployment pakai freeze ADR-0025: freeze ON -> V13 -> /verify valid=true ->
-- freeze OFF.

-- Step 1: Expand - tambah kolom request_id (nullable) dan indeks.
ALTER TABLE audit_logs ADD COLUMN request_id VARCHAR(36);
CREATE INDEX idx_audit_logs_request_id ON audit_logs(request_id);

-- Step 2: Fungsi hash v2. Bentuk data yang di-hash sama persis dengan v1,
--         ditambah request_id di akhir. Details diletakkan sebelum request_id
--         supaya isi details bebas tidak bisa menggeser field lain.
CREATE FUNCTION audit_log_hash_v2(
    p_prev_hash TEXT,
    p_id BIGINT,
    p_actor_user_id BIGINT,
    p_action TEXT,
    p_target_user_id BIGINT,
    p_created_at TIMESTAMPTZ,
    p_details TEXT,
    p_request_id TEXT
) RETURNS TEXT
LANGUAGE sql
IMMUTABLE
AS $$
    SELECT encode(sha256(convert_to(
        COALESCE(p_prev_hash, '') || '|' ||
        p_id::text || '|' ||
        COALESCE(p_actor_user_id::text, '') || '|' ||
        p_action || '|' ||
        COALESCE(p_target_user_id::text, '') || '|' ||
        ((EXTRACT(EPOCH FROM p_created_at) * 1000000)::bigint)::text || '|' ||
        COALESCE(p_details, '') || '|' ||
        COALESCE(p_request_id, '')
    , 'UTF8')), 'hex');
$$;

COMMENT ON FUNCTION audit_log_hash_v2 IS
    'Menghitung hash satu entri audit dari data kanonik, termasuk request_id. Digunakan oleh trigger dan backfill v2.';

-- Step 3: Ganti trigger untuk memakai v2 dan menyimpan request_id.
DROP TRIGGER trg_audit_logs_assign_hash ON audit_logs;
DROP FUNCTION audit_logs_assign_hash();

CREATE FUNCTION audit_logs_assign_hash() RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    hash_sebelumnya VARCHAR(64);
BEGIN
    PERFORM pg_advisory_xact_lock(741852963);

    NEW.created_at := COALESCE(NEW.created_at, now());

    SELECT entry_hash
    INTO hash_sebelumnya
    FROM audit_logs
    ORDER BY id DESC
    LIMIT 1;

    NEW.prev_hash := hash_sebelumnya;
    NEW.entry_hash := audit_log_hash_v2(
        hash_sebelumnya,
        NEW.id,
        NEW.actor_user_id,
        NEW.action,
        NEW.target_user_id,
        NEW.created_at,
        NEW.details,
        NEW.request_id);

    RETURN NEW;
END
$$;

CREATE TRIGGER trg_audit_logs_assign_hash
    BEFORE INSERT ON audit_logs
    FOR EACH ROW
    EXECUTE FUNCTION audit_logs_assign_hash();

-- Step 4: Backfill semua baris existing secara sequential menurut id.
--         Baris lama memiliki request_id = NULL, di-hash dengan string kosong.
DO $$
DECLARE
    baris RECORD;
    hash_sebelumnya TEXT := NULL;
    hash_baris TEXT;
BEGIN
    FOR baris IN
        SELECT id, actor_user_id, action, target_user_id, details, created_at, request_id
        FROM audit_logs
        ORDER BY id
    LOOP
        hash_baris := audit_log_hash_v2(
            hash_sebelumnya,
            baris.id,
            baris.actor_user_id,
            baris.action,
            baris.target_user_id,
            baris.created_at,
            baris.details,
            baris.request_id);

        UPDATE audit_logs
        SET prev_hash = hash_sebelumnya,
            entry_hash = hash_baris
        WHERE id = baris.id;

        hash_sebelumnya := hash_baris;
    END LOOP;
END
$$;

COMMENT ON COLUMN audit_logs.request_id IS
    'ID korelasi permintaan HTTP dari MDC, nullable untuk baris historis';
