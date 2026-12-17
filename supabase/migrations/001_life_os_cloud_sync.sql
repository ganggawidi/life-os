-- ============================================================================
-- Personal Life OS — Milestone 5: Cloud Sync & Web Dashboard Schema (Supabase)
-- Jalankan seluruh isi file ini 1x di Supabase Dashboard -> SQL Editor -> Run
-- ============================================================================

-- 1. Wallets (9 Dompet: OVO, GoPay, Jago, SeaBank, DANA, myBCA, BRImo, wondr, Cash)
CREATE TABLE IF NOT EXISTS public.wallets (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    type TEXT NOT NULL,
    balance BIGINT NOT NULL DEFAULT 0,
    package_names_csv TEXT NOT NULL DEFAULT '',
    sort_order INTEGER NOT NULL DEFAULT 0,
    updated_at BIGINT NOT NULL
);

-- 2. Categories & Monthly Budget
CREATE TABLE IF NOT EXISTS public.categories (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    type TEXT NOT NULL,
    monthly_budget BIGINT NOT NULL DEFAULT 0,
    sort_order INTEGER NOT NULL DEFAULT 0,
    updated_at BIGINT NOT NULL
);

-- 3. Transactions (Mutasi Keuangan)
CREATE TABLE IF NOT EXISTS public.transactions (
    id TEXT PRIMARY KEY,
    wallet_id TEXT NOT NULL REFERENCES public.wallets(id) ON DELETE RESTRICT,
    target_wallet_id TEXT,
    category_id TEXT NOT NULL,
    amount BIGINT NOT NULL,
    type TEXT NOT NULL,
    merchant TEXT NOT NULL,
    note TEXT NOT NULL DEFAULT '',
    source TEXT NOT NULL DEFAULT 'MANUAL',
    raw_notification TEXT,
    occurred_at BIGINT NOT NULL,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_transactions_occurred_at ON public.transactions(occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_transactions_updated_at ON public.transactions(updated_at);
CREATE INDEX IF NOT EXISTS idx_transactions_wallet_id ON public.transactions(wallet_id);

-- 4. Receipt Line Items (Rincian Item Struk Belanja)
CREATE TABLE IF NOT EXISTS public.receipt_line_items (
    id TEXT PRIMARY KEY,
    transaction_id TEXT NOT NULL REFERENCES public.transactions(id) ON DELETE CASCADE,
    item_name TEXT NOT NULL,
    quantity INTEGER NOT NULL DEFAULT 1,
    unit_price BIGINT NOT NULL DEFAULT 0,
    subtotal BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_receipt_items_tx_id ON public.receipt_line_items(transaction_id);

-- 5. To-Do List (Things 3 Style + Time-Blocking)
CREATE TABLE IF NOT EXISTS public.todos (
    id TEXT PRIMARY KEY,
    title TEXT NOT NULL,
    notes TEXT NOT NULL DEFAULT '',
    project TEXT NOT NULL DEFAULT 'Pribadi',
    priority INTEGER NOT NULL DEFAULT 0,
    due_date_epoch_ms BIGINT,
    time_block_start_epoch_ms BIGINT,
    time_block_duration_minutes INTEGER NOT NULL DEFAULT 60,
    subtasks_json TEXT NOT NULL DEFAULT '',
    recurrence TEXT NOT NULL DEFAULT 'NONE',
    is_completed BOOLEAN NOT NULL DEFAULT FALSE,
    completed_at BIGINT,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_todos_updated_at ON public.todos(updated_at);

-- 6. Reminders & Bill Radar
CREATE TABLE IF NOT EXISTS public.reminders (
    id TEXT PRIMARY KEY,
    title TEXT NOT NULL,
    notes TEXT NOT NULL DEFAULT '',
    trigger_at_epoch_ms BIGINT NOT NULL,
    recurrence TEXT NOT NULL DEFAULT 'NONE',
    is_high_priority_alarm BOOLEAN NOT NULL DEFAULT FALSE,
    is_bill BOOLEAN NOT NULL DEFAULT FALSE,
    bill_amount BIGINT,
    bill_wallet_id TEXT,
    is_completed BOOLEAN NOT NULL DEFAULT FALSE,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_reminders_updated_at ON public.reminders(updated_at);
CREATE INDEX IF NOT EXISTS idx_reminders_trigger_at ON public.reminders(trigger_at_epoch_ms);

-- 7. Gym: Workout Templates
CREATE TABLE IF NOT EXISTS public.workout_templates (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    scheduled_days_csv TEXT NOT NULL DEFAULT '',
    exercises_encoded TEXT NOT NULL DEFAULT '',
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE
);

-- 8. Gym: Workout Sessions
CREATE TABLE IF NOT EXISTS public.workout_sessions (
    id TEXT PRIMARY KEY,
    template_id TEXT,
    routine_name TEXT NOT NULL,
    duration_minutes INTEGER NOT NULL,
    total_volume_kg DOUBLE PRECISION NOT NULL DEFAULT 0,
    total_sets INTEGER NOT NULL DEFAULT 0,
    pr_count INTEGER NOT NULL DEFAULT 0,
    notes TEXT NOT NULL DEFAULT '',
    performed_at_epoch_ms BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_workout_sessions_performed ON public.workout_sessions(performed_at_epoch_ms DESC);
CREATE INDEX IF NOT EXISTS idx_workout_sessions_updated ON public.workout_sessions(updated_at);

-- 9. Gym: Workout Sets
CREATE TABLE IF NOT EXISTS public.workout_sets (
    id TEXT PRIMARY KEY,
    session_id TEXT NOT NULL REFERENCES public.workout_sessions(id) ON DELETE CASCADE,
    exercise_name TEXT NOT NULL,
    set_number INTEGER NOT NULL,
    weight_kg DOUBLE PRECISION NOT NULL,
    reps INTEGER NOT NULL,
    estimated_one_rm_kg DOUBLE PRECISION NOT NULL,
    is_personal_record BOOLEAN NOT NULL DEFAULT FALSE,
    performed_at_epoch_ms BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_workout_sets_session ON public.workout_sets(session_id);

-- 10. Gym: Body Metrics
CREATE TABLE IF NOT EXISTS public.body_metrics (
    id TEXT PRIMARY KEY,
    weight_kg DOUBLE PRECISION NOT NULL,
    body_fat_percent DOUBLE PRECISION,
    notes TEXT NOT NULL DEFAULT '',
    recorded_at_epoch_ms BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE
);

-- 11. Gym: Goals
CREATE TABLE IF NOT EXISTS public.gym_goals (
    id TEXT PRIMARY KEY,
    title TEXT NOT NULL,
    category TEXT NOT NULL,
    exercise_key TEXT NOT NULL DEFAULT '',
    start_value DOUBLE PRECISION NOT NULL,
    target_value DOUBLE PRECISION NOT NULL,
    current_value DOUBLE PRECISION NOT NULL,
    unit TEXT NOT NULL DEFAULT 'kg',
    is_achieved BOOLEAN NOT NULL DEFAULT FALSE,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE
);

-- 12. Huawei Health Daily Steps & Calories
CREATE TABLE IF NOT EXISTS public.daily_health_summaries (
    date_iso TEXT PRIMARY KEY,
    steps INTEGER NOT NULL DEFAULT 0,
    calories_kcal INTEGER NOT NULL DEFAULT 0,
    goal_percent INTEGER NOT NULL DEFAULT 0,
    source TEXT NOT NULL DEFAULT 'Huawei Health',
    updated_at_epoch_ms BIGINT NOT NULL
);

-- 13. Huawei Watch Fit 4 / Strava Wearable Activities
CREATE TABLE IF NOT EXISTS public.wearable_activities (
    id TEXT PRIMARY KEY,
    title TEXT NOT NULL,
    sport_type TEXT NOT NULL,
    duration_seconds INTEGER NOT NULL,
    distance_meters DOUBLE PRECISION NOT NULL DEFAULT 0,
    calories_kcal INTEGER NOT NULL DEFAULT 0,
    avg_heart_rate_bpm INTEGER,
    max_heart_rate_bpm INTEGER,
    started_at_epoch_ms BIGINT NOT NULL,
    source TEXT NOT NULL DEFAULT 'Watch Fit 4',
    updated_at BIGINT NOT NULL
);

-- 14. App Settings Sync (Limit Mingguan & Bulanan)
CREATE TABLE IF NOT EXISTS public.user_preferences (
    key TEXT PRIMARY KEY,
    value_text TEXT NOT NULL,
    updated_at BIGINT NOT NULL
);

-- ============================================================================
-- KEAMANAN: Row Level Security (RLS)
-- Hanya akun pengguna yang sudah login (authenticated) yang bisa baca & tulis.
-- ============================================================================
DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'wallets', 'categories', 'transactions', 'receipt_line_items',
        'todos', 'reminders', 'workout_templates', 'workout_sessions',
        'workout_sets', 'body_metrics', 'gym_goals',
        'daily_health_summaries', 'wearable_activities', 'user_preferences'
    ]
    LOOP
        EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY;', tbl);
        EXECUTE format('DROP POLICY IF EXISTS "Authenticated full access" ON public.%I;', tbl);
        EXECUTE format(
            'CREATE POLICY "Authenticated full access" ON public.%I FOR ALL TO authenticated USING (true) WITH CHECK (true);',
            tbl
        );
    END LOOP;
END $$;

-- Helper RPC untuk Soft-Delete lintas perangkat via HTTP POST (kompatibel Android HttpURLConnection)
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
        'transactions', 'todos', 'reminders',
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

