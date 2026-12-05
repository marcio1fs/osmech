-- ============================================================
-- V11 - Colunas de optimistic locking (@Version)
-- ============================================================

ALTER TABLE fluxo_caixa ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE stock_items ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;
