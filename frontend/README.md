# OSMECH Frontend (Flutter Web)

Frontend web do OSMECH.

## Requisitos

- Flutter 3.16+
- Chrome (para `flutter run -d chrome`)

## Executar em desenvolvimento

```powershell
cd frontend
flutter pub get
flutter run -d chrome --web-port 8083 --dart-define=API_URL=http://localhost:8081
```

## Build de producao

```powershell
cd frontend
flutter pub get
# Na raiz do repositório (recomendado — valida a URL e o bundle):
#   API_URL=https://www.osmech.com.br bash scripts/build-frontend.sh

flutter build web --release --base-href /app/ --dart-define=API_URL=https://www.osmech.com.br
```

Artefato gerado em:

- `frontend/build/web`

## Configuracao de API

A URL da API e controlada por `--dart-define`:

- chave: `API_URL`
- fallback no codigo: `http://localhost:8081`

Arquivo relacionado:

- `frontend/lib/services/api_config.dart`
- `frontend/.env.example` (referencia de valores)

## Comandos uteis

```powershell
flutter analyze
flutter test
```

## Observacoes

- Para deploy, publique apenas o conteudo de `build/web`.
- Garanta que o backend permita o dominio do frontend em `CORS_ORIGINS`.
