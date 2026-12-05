-- ============================================================
-- V12 - Reparo de segurança: invalida hash de admin exposto na V10
-- ============================================================
-- Ambientes que já aplicaram a V10 com o hash real da senha do admin
-- (exposto no repositório) precisam desse reparo para invalidar a senha
-- comprometida. O AdminInitializer define a senha real via
-- ADMIN_EMAIL + ADMIN_INITIAL_PASSWORD no startup.

UPDATE usuarios
SET senha = 'PLACEHOLDER_HASH_A_SER_SOBRESCRITO_POR_ADMIN_INITIALIZER'
WHERE email = 'marciofs426@gmail.com'
  AND role = 'ADMIN';
