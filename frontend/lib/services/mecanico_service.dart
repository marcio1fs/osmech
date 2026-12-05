import 'dart:convert';
import 'api_client.dart';

class MecanicoService {
  final ApiClient _api;

  MecanicoService({required String token}) : _api = ApiClient(token: token);

  /// Extrai a lista de um payload que pode ser List (legado) ou Page (content).
  static List<Map<String, dynamic>> _parseList(dynamic decoded) {
    if (decoded is List) {
      return decoded.cast<Map<String, dynamic>>();
    }
    if (decoded is Map && decoded['content'] is List) {
      return (decoded['content'] as List).cast<Map<String, dynamic>>();
    }
    return [];
  }


  Future<List<Map<String, dynamic>>> listar({bool ativosOnly = true, int? page, int? size}) async {
    final params = <String, String>{'ativosOnly': ativosOnly.toString()};
    if (page != null) params['page'] = page.toString();
    if (size != null) params['size'] = size.toString();
    final response = await _api.get('/api/mecanicos', queryParams: params);
    if (response.statusCode == 200) {
      return _parseList(jsonDecode(response.body));
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao listar mecânicos');
  }

  Future<Map<String, dynamic>> criar(Map<String, dynamic> dados) async {
    final response = await _api.post('/api/mecanicos', body: dados);
    final body = jsonDecode(response.body);
    if (response.statusCode == 200 || response.statusCode == 201) return body;
    throw Exception(body['error'] ?? 'Erro ao criar mecânico');
  }

  Future<Map<String, dynamic>> atualizar(int id, Map<String, dynamic> dados) async {
    final response = await _api.put('/api/mecanicos/$id', body: dados);
    final body = jsonDecode(response.body);
    if (response.statusCode == 200 || response.statusCode == 201) return body;
    throw Exception(body['error'] ?? 'Erro ao atualizar mecânico');
  }

  Future<void> desativar(int id) async {
    final response = await _api.delete('/api/mecanicos/$id');
    if (response.statusCode != 200) {
      final body = jsonDecode(response.body);
      throw Exception(body['error'] ?? 'Erro ao desativar mecânico');
    }
  }

  Future<void> reativar(int id) async {
    final response = await _api.patch('/api/mecanicos/$id/reativar');
    if (response.statusCode != 200) {
      final body = jsonDecode(response.body);
      throw Exception(body['error'] ?? 'Erro ao reativar mecânico');
    }
  }
}
