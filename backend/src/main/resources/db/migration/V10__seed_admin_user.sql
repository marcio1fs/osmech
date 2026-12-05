-- ============================================================
-- V10 - Seed admin/owner user 'marciofs426@gmail.com'
-- SECURITY: a senha era um hash real versionado; removida. A senha real é
-- definida pelo AdminInitializer via ADMIN_EMAIL + ADMIN_INITIAL_PASSWORD.
-- ============================================================

INSERT INTO usuarios (nome, email, senha, role, plano, ativo, telefone, nome_oficina)
VALUES (
    'Marcio Administrador', 
    'marciofs426@gmail.com', 
    'PLACEHOLDER_HASH_A_SER_SOBRESCRITO_POR_ADMIN_INITIALIZER', 
    'ADMIN', 
    'PREMIUM', 
    true, 
    '11999999999', 
    'OSMECH Admins'
)
ON CONFLICT (email)
DO UPDATE SET
    senha = EXCLUDED.senha,
    role = EXCLUDED.role,
    plano = EXCLUDED.plano,
    ativo = EXCLUDED.ativo,
    nome = EXCLUDED.nome;
