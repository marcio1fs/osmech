package com.osmech.audit;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller administrativo de auditoria (apenas ROLE_ADMIN).
 * Retorna logs paginados para investigação e conformidade (LGPD).
 */
@RestController
@RequestMapping("/admin/audit-logs")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AuditController {

    private final AuditLogRepository auditLogRepository;

    /** GET /api/admin/audit-logs — todos os logs (paginado) */
    @GetMapping
    public ResponseEntity<Page<AuditLog>> listar(
            @PageableDefault(size = 50) Pageable pageable) {
        Pageable safe = PageRequest.of(pageable.getPageNumber(),
                Math.min(pageable.getPageSize(), 200), pageable.getSort());
        return ResponseEntity.ok(auditLogRepository.findAllByOrderByCriadoEmDesc(safe));
    }

    /** GET /api/admin/audit-logs/usuario/{email} — logs de um usuário */
    @GetMapping("/usuario/{email}")
    public ResponseEntity<Page<AuditLog>> porUsuario(
            @PathVariable String email,
            @PageableDefault(size = 50) Pageable pageable) {
        return ResponseEntity.ok(
                auditLogRepository.findByUsuarioEmailOrderByCriadoEmDesc(email, pageable));
    }

    /** GET /api/admin/audit-logs/entidade/{entidade}/{id} — logs de uma entidade */
    @GetMapping("/entidade/{entidade}/{id}")
    public ResponseEntity<Page<AuditLog>> porEntidade(
            @PathVariable String entidade,
            @PathVariable Long id,
            @PageableDefault(size = 50) Pageable pageable) {
        return ResponseEntity.ok(
                auditLogRepository.findByEntidadeAndEntidadeIdOrderByCriadoEmDesc(entidade, id, pageable));
    }

    /** GET /api/admin/audit-logs/acao/{acao} — logs por ação */
    @GetMapping("/acao/{acao}")
    public ResponseEntity<Page<AuditLog>> porAcao(
            @PathVariable String acao,
            @PageableDefault(size = 50) Pageable pageable) {
        return ResponseEntity.ok(
                auditLogRepository.findByAcaoOrderByCriadoEmDesc(acao, pageable));
    }
}
