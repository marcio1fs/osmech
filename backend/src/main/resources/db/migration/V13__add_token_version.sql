-- ============================================================
-- V13 - Versão do token JWT (revogação de sessões)
-- ============================================================
-- Incrementar token_version invalida todos os JWTs emitidos antes
-- (implementado em AuthService/UserService ao trocar ou redefinir senha).

ALTER TABLE usuarios
    ADD COLUMN IF NOT EXISTS token_version INTEGER NOT NULL DEFAULT 0;
