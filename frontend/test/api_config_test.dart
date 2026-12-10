import 'package:flutter_test/flutter_test.dart';
import 'package:osmech/services/api_config.dart';

void main() {
  group('ApiConfig.absoluteUrl', () {
    test('mantém URLs absolutas', () {
      expect(
        ApiConfig.absoluteUrl('https://cdn.example.com/logo.png'),
        'https://cdn.example.com/logo.png',
      );
    });

    test('prefixa paths iniciados com barra', () {
      final result = ApiConfig.absoluteUrl('/api/uploads/logos/a.png');
      expect(result, endsWith('/api/uploads/logos/a.png'));
      expect(result, startsWith(ApiConfig.baseUrl));
    });

    test('prefixa paths relativos com barra', () {
      final result = ApiConfig.absoluteUrl('api/uploads/logos/a.png');
      expect(result, startsWith(ApiConfig.baseUrl));
      expect(result, contains('/api/uploads/logos/a.png'));
    });
  });

  test('timeout padrão é positivo', () {
    expect(ApiConfig.timeoutSeconds, greaterThan(0));
  });
}
