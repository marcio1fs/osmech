import 'dart:convert';
import 'api_client.dart';

/// Serviço para comunicação com a API de Ordens de Serviço.
class OsService {
  final ApiClient _api;
  OsService({required String token}) : _api = ApiClient(token: token);

  int _normalizeId(num id) => id.toInt();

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


  /// Lista OS do usuário logado (paginado no backend; aceita page/size opcionais).
  Future<List<Map<String, dynamic>>> listar({int? page, int? size}) async {
    final params = <String, String>{};
    if (page != null) params['page'] = page.toString();
    if (size != null) params['size'] = size.toString();
    final response = await _api.get('/api/os',
        queryParams: params.isNotEmpty ? params : null);

    if (response.statusCode == 200) {
      return _parseList(jsonDecode(response.body));
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao listar ordens de serviço');
  }

  /// Busca uma OS por ID.
  Future<Map<String, dynamic>> buscarPorId(num id) async {
    final idValue = _normalizeId(id);
    final response = await _api.get('/api/os/$idValue');

    if (response.statusCode == 200) {
      return jsonDecode(response.body);
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao buscar ordem de serviço');
  }

  /// Cria uma nova OS.
  Future<Map<String, dynamic>> criar(Map<String, dynamic> dados) async {
    final response = await _api.post('/api/os', body: dados);

    if (response.statusCode == 200) {
      return jsonDecode(response.body);
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao criar OS');
  }

  /// Atualiza uma OS existente.
  Future<Map<String, dynamic>> atualizar(
    num id,
    Map<String, dynamic> dados,
  ) async {
    final idValue = _normalizeId(id);
    final response = await _api.put('/api/os/$idValue', body: dados);

    if (response.statusCode == 200) {
      return jsonDecode(response.body);
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao atualizar OS');
  }

  /// Exclui uma OS.
  Future<void> excluir(num id) async {
    final idValue = _normalizeId(id);
    final response = await _api.delete('/api/os/$idValue');

    if (response.statusCode != 200) {
      final body = jsonDecode(response.body);
      throw Exception(body['error'] ?? 'Erro ao excluir OS');
    }
  }

  /// Encerra uma OS com método de pagamento e recibo.
  Future<Map<String, dynamic>> encerrar(
    num id,
    Map<String, dynamic> dados,
  ) async {
    final idValue = _normalizeId(id);
    final response = await _api.post('/api/os/$idValue/encerrar', body: dados);

    if (response.statusCode == 200) {
      return jsonDecode(response.body);
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao encerrar OS');
  }

  /// Obtém estatísticas do dashboard.
  Future<Map<String, dynamic>> getDashboardStats() async {
    final response = await _api.get('/api/os/dashboard');

    if (response.statusCode == 200) {
      return jsonDecode(response.body);
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao carregar dashboard');
  }

  /// Envia o recibo via WhatsApp para uma OS já concluída.
  Future<Map<String, dynamic>> enviarReciboWhatsApp(num id, {String? telefoneWhatsapp}) async {
    final idValue = _normalizeId(id);
    final response = await _api.post(
      '/api/os/$idValue/enviar-recibo-whatsapp',
      body: {
        if (telefoneWhatsapp != null) 'telefoneWhatsapp': telefoneWhatsapp,
      },
    );

    if (response.statusCode == 200) {
      return jsonDecode(response.body);
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao enviar recibo via WhatsApp');
  }

  /// Obtém o recibo (texto) de uma OS concluída.
  /// Usado pela tela de detalhes (botão “Ver Recibo”).
  Future<String> obterRecibo(num id) async {
    final idValue = _normalizeId(id);
    final response = await _api.get('/api/os/$idValue/recibo');

    if (response.statusCode == 200) {
      final body = jsonDecode(response.body);
      // tolera diferentes formatos do backend
      if (body is String) return body;
      if (body is Map && body['recibo'] != null) return body['recibo'].toString();
      if (body is Map && body['texto'] != null) return body['texto'].toString();
      return body.toString();
    }

    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao obter recibo');
  }
}



