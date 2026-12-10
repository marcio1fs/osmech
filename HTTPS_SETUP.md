# 🚀 Setup HTTPS com Traefik + Let's Encrypt

## 📋 O que foi feito

1. **Adicionado `app.osmech.com.br`** às rotas do Traefik
2. **Criado docker-compose.traefik.yml** para gerenciar o Traefik separadamente
3. **Configurado Let's Encrypt automático** com renovação de certificados
4. **Adicionado redirecionamento HTTP → HTTPS** forçado
5. **Criado arquivo de configuração traefik.yml** com todas as melhores práticas
6. **Socket do Docker isolado**: o Traefik fala com `socket-proxy` (somente
   leitura de containers/networks/events), não monta mais `/var/run/docker.sock`

## ⚙️ Antes de fazer Deploy

### 1. Definir o e-mail do Let's Encrypt

No `.env.prod` (a variável é lida pelo compose do Traefik):

```bash
ACME_EMAIL=contato@osmech.com.br
```

O valor em `traefik/traefik.yml` é apenas fallback. **Não** edite valores
diretamente no container em produção.

### 2. Garantir DNS Configurado

Os domínios precisam estar apontando para o IP da VPS:
- `osmech.com.br` → `148.230.79.103`
- `www.osmech.com.br` → `148.230.79.103`
- `app.osmech.com.br` → `148.230.79.103`

## 🚀 Para fazer Deploy

Na VPS (os scripts `.ps1` legados `deploy_traefik.ps1`/`update_traefik.ps1`
**não devem ser usados** — eles montam o `docker.sock` de volta no Traefik):

```bash
# 1. rede externa e arquivo ACME (bind mount precisa existir como arquivo)
docker network create traefik-proxy 2>/dev/null || true
touch acme.json && chmod 600 acme.json

# 2. migração única: o Traefik antigo pertencia ao projeto "osmech";
#    a stack de edge agora é o projeto "osmech-edge".
docker rm -f traefik 2>/dev/null || true
docker rm -f osmech-socket-proxy 2>/dev/null || true

# 3. sobe edge + app
docker compose --env-file .env.prod -f docker-compose.traefik.yml up -d
docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --build
```

O Traefik vai:
1. ✅ Subir com `socket-proxy` (sem acesso direto ao socket)
2. ✅ Pedir certificado SSL automaticamente ao Let's Encrypt
3. ✅ Redirecionar HTTP → HTTPS
4. ✅ Roteador para a aplicação (nginx + backend)

## 🔍 Verificar Status Após Deploy

Na VPS:
```bash
# Ver containers
docker ps

# Ver logs do Traefik
docker compose -f docker-compose.traefik.yml logs -f

# Ver logs da aplicação
docker compose -f docker-compose.prod.yml logs -f nginx
docker compose -f docker-compose.prod.yml logs -f backend
```

## 🎯 Dashboard do Traefik

**Desabilitado em produção** (`api.dashboard: false` e
`TRAEFIK_API_DASHBOARD: "false"`). O dashboard sem autenticação expõe a
topologia dos serviços. Se precisar dele temporariamente, habilite apenas em
rede interna/VPN com BasicAuth — nunca no domínio público.

## 🔐 SSL Perfeito

Agora todos os domínios terão:
- ✅ Certificado SSL válido (Let's Encrypt)
- ✅ HTTPS forçado (HTTP → HTTPS 301)
- ✅ Renovação automática de certificados
- ✅ Sem aviso de "conexão não é particular"

## 📝 Domínios Suportados

- `https://osmech.com.br` (redireciona para www)
- `https://www.osmech.com.br`
- `https://app.osmech.com.br`

## ⚠️ Se der erro de certificado

Se ainda vir "Conexão não é particular" após deploy:

1. Aguarde 5-10 minutos (Let's Encrypt está processando)
2. Limpe cache do navegador (Ctrl+Shift+Delete)
3. Tente em navegador anônimo/privado
4. Verifique DNS: `nslookup www.osmech.com.br`

Se persistir, verifique logs:
```bash
ssh root@148.230.79.103
cd /opt/osmech
docker compose -f docker-compose.traefik.yml logs traefik | grep -i "error\|challenge"
```

## 🛠️ Troubleshooting

### Traefik não inicia
```bash
docker compose -f docker-compose.traefik.yml logs traefik
```

### Certificado não é emitido
```bash
# Verificar arquivo acme.json
ls -la acme.json
# Deve ter permissões 600
chmod 600 acme.json
```

### Usar Let's Encrypt Staging (teste)
No `traefik/traefik.yml`, descomente a linha de staging:
```yaml
caServer: https://acme-staging-v02.api.letsencrypt.org/directory
```

Teste assim, depois remova para produção.
