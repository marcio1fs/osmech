package com.osmech.audit;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Servico de auditoria para registrar operacoes sensiveis no sistema.
 * Inclui: alteracoes de assinatura, pagamentos, mudancas de plano, etc.
 *
 * Os logs sao persistidos no banco de dados e tambem registrados no log.
 * Executa de forma assíncrona em transação própria (REQUIRES_NEW) para
 * nunca bloquear nem reverter a operação de negócio.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    /**
     * Registra uma operacao de auditoria.
     *
     * @param acao Tipo da acao (ex: ASSINATURA_CRIADA, PAGAMENTO_CONFIRMADO, USUARIO_LOGIN)
     * @param entidade Tipo de entidade afetada (ex: ASSINATURA, PAGAMENTO, USUARIO)
     * @param entidadeId ID da entidade
     * @param usuarioEmail Email do usuario que realizou a acao (pode ser null para acoes do sistema)
     * @param detalhes Detalhes adicionais em formato JSON
     */
    public void registrar(String acao, String entidade, Long entidadeId, String usuarioEmail, String detalhes) {
        registrarComIp(acao, entidade, entidadeId, usuarioEmail, detalhes, null);
    }

    /**
     * Registra uma operacao de auditoria com IP de origem.
     */
    public void registrarComIp(String acao, String entidade, Long entidadeId, String usuarioEmail, String detalhes, String ipAddress) {
        String auditId = UUID.randomUUID().toString();

        try {
            // Persiste no banco de dados
            AuditLog auditLog = AuditLog.builder()
                    .auditId(auditId)
                    .acao(acao)
                    .entidade(entidade)
                    .entidadeId(entidadeId)
                    .usuarioEmail(usuarioEmail)
                    .detalhes(detalhes)
                    .ipAddress(ipAddress)
                    .criadoEm(LocalDateTime.now())
                    .build();

            auditLogRepository.save(auditLog);

            log.info("AUDIT[{}] acao={} entidade={} entidadeId={} usuario={} detalhes={}",
                    auditId, acao, entidade, entidadeId, usuarioEmail, detalhes);
        } catch (Exception e) {
            // Se falhar persistencia, ainda registra no log
            log.error("Falha ao persistir audit log: {}", e.getMessage());
            log.warn("AUDIT[FALLBACK] acao={} entidade={} entidadeId={} usuario={} detalhes={}",
                    acao, entidade, entidadeId, usuarioEmail, detalhes);
        }
    }

    // Metodos de conveniencia para operacoes comuns

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarAssinaturaCriada(Long assinaturaId, String usuarioEmail, String planoCodigo) {
        registrar("ASSINATURA_CRIADA", "ASSINATURA", assinaturaId, usuarioEmail,
                "{\"plano\":\"" + planoCodigo + "\"}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarAssinaturaAtivada(Long assinaturaId, String usuarioEmail, Long pagamentoId) {
        registrar("ASSINATURA_ATIVADA", "ASSINATURA", assinaturaId, usuarioEmail,
                "{\"pagamentoId\":" + pagamentoId + "}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarAssinaturaCancelada(Long assinaturaId, String usuarioEmail) {
        registrar("ASSINATURA_CANCELADA", "ASSINATURA", assinaturaId, usuarioEmail, "{}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarPagamentoConfirmado(Long pagamentoId, String usuarioEmail, String valor) {
        registrar("PAGAMENTO_CONFIRMADO", "PAGAMENTO", pagamentoId, usuarioEmail,
                "{\"valor\":\"" + valor + "\"}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarPagamentoFalhou(Long pagamentoId, String usuarioEmail, String motivo) {
        registrar("PAGAMENTO_FALHOU", "PAGAMENTO", pagamentoId, usuarioEmail,
                "{\"motivo\":\"" + motivo + "\"}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarPlanoAlterado(String usuarioEmail, String planoAnterior, String novoPlano) {
        registrar("PLANO_ALTERADO", "USUARIO", null, usuarioEmail,
                "{\"plano_anterior\":\"" + planoAnterior + "\",\"novo_plano\":\"" + novoPlano + "\"}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarLogin(String usuarioEmail, boolean sucesso, String ip) {
        String acao = sucesso ? "LOGIN_SUCESSO" : "LOGIN_FALHA";
        registrarComIp(acao, "USUARIO", null, usuarioEmail,
                "{\"ip\":\"" + ip + "\",\"sucesso\":" + sucesso + "}", ip);
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarLogout(String usuarioEmail) {
        registrar("LOGOUT", "USUARIO", null, usuarioEmail, "{}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarTentativaLoginExcedida(String ip, String email) {
        registrarComIp("LOGIN_TENTATIVAS_EXCEDIDAS", "USUARIO", null, email,
                "{\"ip\":\"" + ip + "\",\"motivo\":\"muitas_tentativas\"}", ip);
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarUsuarioRegistrado(Long usuarioId, String usuarioEmail) {
        registrar("USUARIO_REGISTRADO", "USUARIO", usuarioId, usuarioEmail, "{}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarSenhaAlterada(String usuarioEmail) {
        registrar("SENHA_ALTERADA", "USUARIO", null, usuarioEmail, "{}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarSenhaRecuperada(String usuarioEmail) {
        registrar("SENHA_RECUPERADA", "USUARIO", null, usuarioEmail, "{}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarEmailVerificado(String usuarioEmail) {
        registrar("EMAIL_VERIFICADO", "USUARIO", null, usuarioEmail, "{}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarOsCriada(Long osId, String usuarioEmail) {
        registrar("OS_CRIADA", "ORDEM_SERVICO", osId, usuarioEmail, "{}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarOsEncerrada(Long osId, String usuarioEmail, String metodoPagamento) {
        registrar("OS_ENCERRADA", "ORDEM_SERVICO", osId, usuarioEmail,
                "{\"metodoPagamento\":\"" + metodoPagamento + "\"}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarOsExcluida(Long osId, String usuarioEmail) {
        registrar("OS_EXCLUIDA", "ORDEM_SERVICO", osId, usuarioEmail, "{}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarTransacaoCriada(Long transacaoId, String usuarioEmail, String tipo, String valor) {
        registrar("TRANSACAO_CRIADA", "TRANSACAO_FINANCEIRA", transacaoId, usuarioEmail,
                "{\"tipo\":\"" + tipo + "\",\"valor\":\"" + valor + "\"}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarTransacaoEstornada(Long transacaoId, String usuarioEmail) {
        registrar("TRANSACAO_ESTORNADA", "TRANSACAO_FINANCEIRA", transacaoId, usuarioEmail, "{}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarPagamentoCriado(Long pagamentoId, String usuarioEmail, String tipo, String valor) {
        registrar("PAGAMENTO_CRIADO", "PAGAMENTO", pagamentoId, usuarioEmail,
                "{\"tipo\":\"" + tipo + "\",\"valor\":\"" + valor + "\"}");
    }

    @Async("auditExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarPagamentoCancelado(Long pagamentoId, String usuarioEmail) {
        registrar("PAGAMENTO_CANCELADO", "PAGAMENTO", pagamentoId, usuarioEmail, "{}");
    }

    /**
     * Purga logs com mais de 365 dias (retenção LGPD). Roda no dia 1 de cada mês às 3h.
     */
    @Scheduled(cron = "0 0 3 1 * *")
    @Transactional
    public void purgarLogsAntigos() {
        LocalDateTime limite = LocalDateTime.now().minusDays(365);
        long removidos = auditLogRepository.deleteByCriadoEmBefore(limite);
        log.info("Auditoria: {} logs com mais de 365 dias removidos", removidos);
    }
}
