-- ============================================================================
-- Personal Life OS — Migrasi Tambahan: Quick Notes & Talangan (Receivables)
-- Jalankan 1x di Supabase Dashboard -> SQL Editor -> Run
-- ============================================================================

CREATE TABLE IF NOT EXISTS public.notes (
    id TEXT PRIMARY KEY,
    title TEXT NOT NULL,
    content TEXT NOT NULL DEFAULT '',
    folder TEXT NOT NULL DEFAULT 'Pribadi',
    is_pinned BOOLEAN NOT NULL DEFAULT FALSE,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_notes_updated_at ON public.notes(updated_at);

CREATE TABLE IF NOT EXISTS public.receivables (
    id TEXT PRIMARY KEY,
    person_name TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    amount BIGINT NOT NULL,
    source_wallet_id TEXT NOT NULL,
    linked_transaction_id TEXT,
    is_settled BOOLEAN NOT NULL DEFAULT FALSE,
    settled_wallet_id TEXT,
    settled_at_epoch_ms BIGINT,
    created_at_epoch_ms BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_receivables_updated_at ON public.receivables(updated_at);

ALTER TABLE public.notes ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS "Authenticated full access" ON public.notes;
CREATE POLICY "Authenticated full access" ON public.notes FOR ALL TO authenticated USING (true) WITH CHECK (true);

ALTER TABLE public.receivables ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS "Authenticated full access" ON public.receivables;
CREATE POLICY "Authenticated full access" ON public.receivables FOR ALL TO authenticated USING (true) WITH CHECK (true);

CREATE OR REPLACE FUNCTION public.soft_delete_record(
    p_table TEXT,
    p_id TEXT,
    p_deleted_at BIGINT
)
RETURNS VOID
LANGUAGE plpgsql
SECURITY INVOKER
AS $$
BEGIN
    IF p_table NOT IN (
        'transactions', 'todos', 'reminders', 'notes', 'receivables',
        'workout_templates', 'workout_sessions', 'body_metrics', 'gym_goals'
    ) THEN
        RAISE EXCEPTION 'Invalid sync table: %', p_table;
    END IF;

    EXECUTE format(
        'UPDATE public.%I SET is_deleted = TRUE, updated_at = $1 WHERE id = $2',
        p_table
    ) USING p_deleted_at, p_id;
END;
$$;
