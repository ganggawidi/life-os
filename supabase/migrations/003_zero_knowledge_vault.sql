-- ============================================================================
-- Personal Life OS — Migrasi Tahap 3: Zero-Knowledge Vault Cloud Sync (E2EE)
-- Jalankan 1x di Supabase Dashboard -> SQL Editor -> Run
--
-- KEAMANAN:
-- Server HANYA menyimpan blob ciphertext Base64 (.lov2: PBKDF2-HMAC-SHA256
-- 600.000 iterasi + Secret Key 256-bit + AES-256-GCM).
-- Server Supabase TIDAK PERNAH menerima Master Password, Secret Key, maupun
-- isi kredensial dalam bentuk teks biasa.
-- ============================================================================

CREATE TABLE IF NOT EXISTS public.vault_blobs (
    id TEXT PRIMARY KEY,
    ciphertext_b64 TEXT NOT NULL,
    format_version INTEGER NOT NULL DEFAULT 2,
    item_count INTEGER NOT NULL DEFAULT 0,
    updated_at BIGINT NOT NULL,
    device_label TEXT NOT NULL DEFAULT ''
);

ALTER TABLE public.vault_blobs ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Authenticated vault access" ON public.vault_blobs;
CREATE POLICY "Authenticated vault access"
    ON public.vault_blobs
    FOR ALL
    TO authenticated
    USING (true)
    WITH CHECK (true);
