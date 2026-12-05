import 'dart:convert';
import 'api_client.dart';

/// Serviço para comunicação com a API do módulo financeiro.
class FinanceService {
  final ApiClient _api;

  FinanceService({required String token}) : _api = ApiClient(token: token);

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


  // ==========================================
  // TRANSAÇÕES
  // ==========================================

  /// Cria uma nova transação financeira.
  Future<Map<String, dynamic>> criarTransacao(
      Map<String, dynamic> dados) async {
    final response = await _api.post('/api/finance/transaction', body: dados);

    if (response.statusCode == 200) {
      return jsonDecode(response.body);
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao criar transação');
  }

  /// Lista transações com filtros opcionais e paginação.
  Future<List<Map<String, dynamic>>> listarTransacoes({
    String? dataInicio,
    String? dataFim,
    String? tipo,
    int? page,
    int? size,
  }) async {
    final params = <String, String>{};
    if (dataInicio != null) params['dataInicio'] = dataInicio;
    if (dataFim != null) params['dataFim'] = dataFim;
    if (tipo != null) params['tipo'] = tipo;
    if (page != null) params['page'] = page.toString();
    if (size != null) params['size'] = size.toString();

    final response = await _api.get('/api/finance/transaction',
        queryParams: params.isNotEmpty ? params : null);

    if (response.statusCode == 200) {
      return _parseList(jsonDecode(response.body));
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao listar transações');
  }

  /// Estorna uma transação.
  Future<Map<String, dynamic>> estornarTransacao(int transacaoId) async {
    final response =
        await _api.post('/api/finance/transaction/$transacaoId/estorno');

    if (response.statusCode == 200) {
      return jsonDecode(response.body);
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao estornar transação');
  }

  // ==========================================
  // CATEGORIAS
  // ==========================================

  /// Lista todas as categorias (usuário + sistema).
  Future<List<Map<String, dynamic>>> listarCategorias() async {
    final response = await _api.get('/api/finance/category');

    if (response.statusCode == 200) {
      final List<dynamic> data = jsonDecode(response.body);
      return data.cast<Map<String, dynamic>>();
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao listar categorias');
  }

  /// Cria uma nova categoria.
  Future<Map<String, dynamic>> criarCategoria(
      Map<String, dynamic> dados) async {
    final response = await _api.post('/api/finance/category', body: dados);

    if (response.statusCode == 200) {
      return jsonDecode(response.body);
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao criar categoria');
  }

  /// Exclui uma categoria.
  Future<void> excluirCategoria(int categoriaId) async {
    final response = await _api.delete('/api/finance/category/$categoriaId');

    if (response.statusCode != 200) {
      final body = jsonDecode(response.body);
      throw Exception(body['error'] ?? 'Erro ao excluir categoria');
    }
  }

  // ==========================================
  // FLUXO DE CAIXA
  // ==========================================

  /// Retorna o fluxo de caixa de um período.
  Future<List<Map<String, dynamic>>> getFluxoCaixa(
      String inicio, String fim) async {
    final response = await _api
        .get('/api/finance/cashflow', queryParams: {'inicio': inicio, 'fim': fim});

    if (response.statusCode == 200) {
      final List<dynamic> data = jsonDecode(response.body);
      return data.cast<Map<String, dynamic>>();
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao carregar fluxo de caixa');
  }

  /// Retorna as transações de um dia específico.
  Future<List<Map<String, dynamic>>> getTransacoesDia(String data) async {
    final response = await _api
        .get('/api/finance/cashflow/day', queryParams: {'data': data});

    if (response.statusCode == 200) {
      final List<dynamic> d = jsonDecode(response.body);
      return d.cast<Map<String, dynamic>>();
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao carregar transações do dia');
  }

  // ==========================================
  // RESUMO FINANCEIRO
  // ==========================================

  /// Retorna o resumo financeiro para o dashboard.
  Future<Map<String, dynamic>> getResumoFinanceiro() async {
    final response = await _api.get('/api/finance/summary');

    if (response.statusCode == 200) {
      return jsonDecode(response.body);
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao carregar resumo financeiro');
  }

  /// Retorna receita/despesa dos últimos 7 dias para o mini gráfico.
  Future<List<Map<String, dynamic>>> getTendencia7Dias() async {
    final response = await _api.get('/api/finance/tendencia');
    if (response.statusCode == 200) {
      return List<Map<String, dynamic>>.from(jsonDecode(response.body));
    }
    final body = jsonDecode(response.body);
    throw Exception(body['error'] ?? 'Erro ao carregar tendência');
  }
}
