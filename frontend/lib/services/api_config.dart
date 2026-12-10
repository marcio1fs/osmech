import 'package:flutter/foundation.dart';

/// Configuracoes globais da API.
class ApiConfig {
  /// URL base da API, definida em build time:
  ///   --dart-define=API_URL=https://www.osmech.com.br
  ///
  /// Em release, a ausência de API_URL (ou uma URL local) derruba o app com
  /// erro explícito em vez de falar com localhost silenciosamente.
  static const String _definedUrl = String.fromEnvironment('API_URL');

  static String get baseUrl {
    if (_definedUrl.isNotEmpty) {
      _validateUrl(_definedUrl);
      return _definedUrl;
    }

    if (kReleaseMode) {
      throw StateError(
        'API_URL não foi definida no build. '
        'Gere com scripts/build-frontend.sh ou com '
        'flutter build web --release --dart-define=API_URL=https://www.osmech.com.br',
      );
    }

    // Fallbacks apenas em debug/local:
    // - Web/iOS/Desktop: 127.0.0.1 (evita problemas de resolucao IPv6)
    // - Android emulador: 10.0.2.2 (host machine loopback)
    if (kIsWeb) return 'http://127.0.0.1:8081';
    if (defaultTargetPlatform == TargetPlatform.android) {
      return 'http://10.0.2.2:8081';
    }
    return 'http://127.0.0.1:8081';
  }

  /// Validação defensiva: em release exige HTTPS público.
  static void _validateUrl(String url) {
    final uri = Uri.tryParse(url);
    if (uri == null || !uri.hasScheme || uri.host.isEmpty) {
      throw StateError('API_URL inválida: "$url"');
    }
    if (uri.scheme != 'http' && uri.scheme != 'https') {
      throw StateError('API_URL deve usar http/https: "$url"');
    }
    if (!kReleaseMode) return;

    const localHosts = {'localhost', '127.0.0.1', '0.0.0.0', '10.0.2.2'};
    if (localHosts.contains(uri.host)) {
      throw StateError(
        'API_URL aponta para localhost em um build release: "$url". '
        'Gere o build com a URL pública (scripts/build-frontend.sh).',
      );
    }
    if (uri.scheme != 'https') {
      throw StateError('API_URL deve usar https em release: "$url"');
    }
  }

  /// Constrói URL absoluta para recursos servidos pela API.
  /// Se `value` já for URL completa, apenas retorna.
  static String absoluteUrl(String value) {
    final v = value.trim();
    if (v.startsWith('http://') || v.startsWith('https://')) return v;
    if (v.startsWith('/')) return '${baseUrl}${v}';
    return '${baseUrl}/$v';
  }

  // Timeout padrao em segundos
  static const int timeoutSeconds = 30;
}
