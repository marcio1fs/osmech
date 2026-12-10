-- ============================================================
-- V14 - Remove o admin legado com e-mail pessoal hardcoded
-- ============================================================
-- A V10 criou 'marciofs426@gmail.com' com hash placeholder. Esse registro
-- não permite login (a senha não é um bcrypt válido) e amarra o sistema a
-- um Gmail pessoal. A partir daqui o administrador é criado exclusivamente
-- por ADMIN_EMAIL + ADMIN_INITIAL_PASSWORD (AdminInitializer).
--
-- A cláusula do hash garante que NUNCA removemos um admin com senha real
-- (ex.: ambiente antigo que ainda não aplicou a V12).

DELETE FROM usuarios
WHERE email = 'marciofs426@gmail.com'
  AND role = 'ADMIN'
  AND senha = 'PLACEHOLDER_HASH_A_SER_SOBRESCRITO_POR_ADMIN_INITIALIZER';
