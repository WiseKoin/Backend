-- Indexes for the hottest transaction access paths.
--
-- History, date-range filters, and yearly stats all filter by user and order or range by
-- transaction date. Without this index PostgreSQL bitmap-scans and sorts every row a user owns
-- to return a single page (measured: 176 ms p50 / 10.6 req/s at 50,000 rows per user, versus
-- 31 ms / 128 req/s with the index).
CREATE INDEX IF NOT EXISTS idx_transactions_user_date
    ON transactions (user_id, transaction_date DESC);

-- PostgreSQL does not index foreign keys automatically. These back the existence checks used
-- when deleting wallets, categories, debts, and goals, and goal funding lookups.
CREATE INDEX IF NOT EXISTS idx_transactions_wallet_id
    ON transactions (wallet_id);
CREATE INDEX IF NOT EXISTS idx_transactions_category_id
    ON transactions (category_id);
CREATE INDEX IF NOT EXISTS idx_transactions_goal_id
    ON transactions (goal_id) WHERE goal_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_transactions_debt_id
    ON transactions (debt_id) WHERE debt_id IS NOT NULL;

-- Created by V2 on fresh databases; repeated here for databases baselined after V2.
CREATE INDEX IF NOT EXISTS idx_transactions_destination_wallet_id
    ON transactions (destination_wallet_id);
