package com.osmech.payment.service;

import com.osmech.audit.AuditService;
import com.osmech.config.ResourceNotFoundException;
import com.osmech.payment.dto.PagamentoRequest;
import com.osmech.payment.dto.PagamentoResponse;
import com.osmech.payment.dto.ResumoFinanceiroResponse;
import com.osmech.payment.entity.Assinatura;
import com.osmech.payment.entity.Pagamento;
import com.osmech.payment.entity.StatusPagamento;
import com.osmech.payment.repository.AssinaturaRepository;
import com.osmech.payment.repository.PagamentoRepository;
import com.osmech.user.entity.Usuario;
import com.osmech.user.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

/**
 * Serviço responsável pelas regras de negócio de Pagamentos.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PagamentoService {

    private final PagamentoRepository pagamentoRepository;
    private final AssinaturaRepository assinaturaRepository;
    private final UsuarioRepository usuarioRepository;
    private final AuditService auditService;

    /**
     * Registra um novo pagamento.
     */
    @Transactional
    public PagamentoResponse criar(String emailUsuario, PagamentoRequest request) {
        Usuario usuario = getUsuario(emailUsuario);

        Pagamento pagamento = Pagamento.builder()
                .usuarioId(usuario.getId())
                .tipo(request.getTipo())
                .referenciaId(request.getReferenciaId())
                .descricao(request.getDescricao())
                .metodoPagamento(request.getMetodoPagamento())
                .valor(request.getValor())
                .status(StatusPagamento.PENDENTE)
                .observacoes(request.getObservacoes())
                .build();

        pagamento = pagamentoRepository.save(pagamento);
        auditService.registrarPagamentoCriado(pagamento.getId(), emailUsuario,
                String.valueOf(request.getTipo()), String.valueOf(request.getValor()));
        log.info("Pagamento {} criado - tipo {} valor R${}", pagamento.getId(), request.getTipo(), request.getValor());

        return toResponse(pagamento);
    }

    /**
     * Confirma um pagamento (marca como PAGO).
     */
    @Transactional
    public PagamentoResponse confirmar(String emailUsuario, Long pagamentoId) {
        Usuario usuario = getUsuario(emailUsuario);
        Pagamento pagamento = pagamentoRepository.findById(pagamentoId)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento não encontrado"));

        if (!pagamento.getUsuarioId().equals(usuario.getId())) {
            throw new AccessDeniedException("Acesso negado a este pagamento");
        }

        if (!Objects.equals(pagamento.getStatus(), StatusPagamento.PENDENTE)) {
            throw new IllegalArgumentException("Pagamento não está pendente");
        }

        if ("ASSINATURA".equalsIgnoreCase(pagamento.getTipo())) {
            throw new IllegalArgumentException(
                    "Confirmacao manual nao permitida para ASSINATURA. Aguarde confirmacao pelo gateway.");
        }

        pagamento.setStatus(StatusPagamento.PAGO);
        pagamento.setPagoEm(LocalDateTime.now());
        pagamento = pagamentoRepository.save(pagamento);
        auditService.registrarPagamentoConfirmado(pagamentoId, emailUsuario, String.valueOf(pagamento.getValor()));

        log.info("Pagamento {} confirmado", pagamentoId);
        return toResponse(pagamento);
    }

    /**
     * Cancela um pagamento pendente.
     */
    @Transactional
    public PagamentoResponse cancelar(String emailUsuario, Long pagamentoId) {
        Usuario usuario = getUsuario(emailUsuario);
        Pagamento pagamento = pagamentoRepository.findById(pagamentoId)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento não encontrado"));

        if (!pagamento.getUsuarioId().equals(usuario.getId())) {
            throw new AccessDeniedException("Acesso negado a este pagamento");
        }

        if (!Objects.equals(pagamento.getStatus(), StatusPagamento.PENDENTE)) {
            throw new IllegalArgumentException("Apenas pagamentos pendentes podem ser cancelados");
        }

        pagamento.setStatus(StatusPagamento.CANCELADO);
        pagamento = pagamentoRepository.save(pagamento);
        auditService.registrarPagamentoCancelado(pagamentoId, emailUsuario);

        log.info("Pagamento {} cancelado", pagamentoId);
        return toResponse(pagamento);
    }

    /**
     * Lista todos os pagamentos do usuário (legado — prefira a versão paginada).
     */
    @Transactional(readOnly = true)
    public List<PagamentoResponse> listar(String emailUsuario) {
        Usuario usuario = getUsuario(emailUsuario);
        return pagamentoRepository.findByUsuarioIdOrderByCriadoEmDesc(usuario.getId())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * Lista pagamentos do usuário com paginação.
     */
    @Transactional(readOnly = true)
    public Page<PagamentoResponse> listar(String emailUsuario, Pageable pageable) {
        Usuario usuario = getUsuario(emailUsuario);
        return pagamentoRepository.findByUsuarioIdOrderByCriadoEmDesc(usuario.getId(), pageable)
                .map(this::toResponse);
    }

    /**
     * Lista pagamentos por tipo (ASSINATURA ou OS) — legado.
     */
    @Transactional(readOnly = true)
    public List<PagamentoResponse> listarPorTipo(String emailUsuario, String tipo) {
        Usuario usuario = getUsuario(emailUsuario);
        return pagamentoRepository.findByUsuarioIdAndTipoOrderByCriadoEmDesc(usuario.getId(), tipo)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * Lista pagamentos por tipo com paginação.
     */
    @Transactional(readOnly = true)
    public Page<PagamentoResponse> listarPorTipo(String emailUsuario, String tipo, Pageable pageable) {
        Usuario usuario = getUsuario(emailUsuario);
        return pagamentoRepository.findByUsuarioIdAndTipoOrderByCriadoEmDesc(usuario.getId(), tipo, pageable)
                .map(this::toResponse);
    }

    /**
     * Busca pagamento por ID.
     */
    @Transactional(readOnly = true)
    public PagamentoResponse buscarPorId(String emailUsuario, Long id) {
        Usuario usuario = getUsuario(emailUsuario);
        Pagamento pagamento = pagamentoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento não encontrado"));

        if (!pagamento.getUsuarioId().equals(usuario.getId())) {
            throw new AccessDeniedException("Acesso negado a este pagamento");
        }

        return toResponse(pagamento);
    }

    /**
     * Retorna resumo financeiro do usuário.
     */
    @Transactional(readOnly = true)
    public ResumoFinanceiroResponse getResumoFinanceiro(String emailUsuario) {
        Usuario usuario = getUsuario(emailUsuario);
        Long uid = usuario.getId();

        // Período do mês atual
        YearMonth mesAtual = YearMonth.now();
        LocalDateTime inicioMes = mesAtual.atDay(1).atStartOfDay();
        LocalDateTime fimMes = mesAtual.atEndOfMonth().atTime(LocalTime.MAX);

        BigDecimal receitaTotal = pagamentoRepository.somaReceitaTotal(uid);
        BigDecimal receitaMes = pagamentoRepository.somaReceitaPeriodo(uid, inicioMes, fimMes);
        BigDecimal totalPendente = pagamentoRepository.somaPendentes(uid);
        long qtdPendentes = pagamentoRepository.countByUsuarioIdAndStatus(uid, StatusPagamento.PENDENTE);
        long qtdPagamentosMes = pagamentoRepository.countByUsuarioIdAndTipoAndStatusAndCriadoEmBetween(
                uid, "OS", StatusPagamento.PAGO, inicioMes, fimMes);

        // Dados da assinatura
        var assinatura = assinaturaRepository
                .findByUsuarioIdAndStatusIn(uid, List.of("ACTIVE", "PAST_DUE", "SUSPENDED"))
                .orElse(null);

        return ResumoFinanceiroResponse.builder()
                .receitaTotal(receitaTotal)
                .receitaMesAtual(receitaMes)
                .totalPendente(totalPendente)
                .qtdPagamentosMes(qtdPagamentosMes)
                .qtdPendentes(qtdPendentes)
                .qtdOsPagasMes(qtdPagamentosMes)
                .statusAssinatura(assinatura != null ? assinatura.getStatus() : (usuario.getAtivo() ? "ACTIVE" : "NONE"))
                .planoAtual(usuario.getPlano())
                .valorAssinatura(assinatura != null ? assinatura.getValorMensal() : BigDecimal.ZERO)
                .build();
    }

    // --- Helpers ---

    private Usuario getUsuario(String email) {
        return usuarioRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado"));
    }

    private PagamentoResponse toResponse(Pagamento p) {
        return PagamentoResponse.builder()
                .id(p.getId())
                .usuarioId(p.getUsuarioId())
                .tipo(p.getTipo())
                .referenciaId(p.getReferenciaId())
                .descricao(p.getDescricao())
                .metodoPagamento(p.getMetodoPagamento())
                .valor(p.getValor())
                .status(p.getStatus() != null ? p.getStatus().name() : null)
                .pagoEm(p.getPagoEm())
                .transacaoExternaId(p.getTransacaoExternaId())
                .observacoes(p.getObservacoes())
                .criadoEm(p.getCriadoEm())
                .atualizadoEm(p.getAtualizadoEm())
                .build();
    }
}
