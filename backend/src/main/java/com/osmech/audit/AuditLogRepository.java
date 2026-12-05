package com.osmech.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    Optional<AuditLog> findByAuditId(String auditId);

    List<AuditLog> findByUsuarioEmailOrderByCriadoEmDesc(String usuarioEmail);

    List<AuditLog> findByEntidadeAndEntidadeIdOrderByCriadoEmDesc(String entidade, Long entidadeId);

    List<AuditLog> findTop100ByOrderByCriadoEmDesc();

    Page<AuditLog> findAllByOrderByCriadoEmDesc(Pageable pageable);

    Page<AuditLog> findByUsuarioEmailOrderByCriadoEmDesc(String usuarioEmail, Pageable pageable);

    Page<AuditLog> findByEntidadeAndEntidadeIdOrderByCriadoEmDesc(String entidade, Long entidadeId, Pageable pageable);

    Page<AuditLog> findByAcaoOrderByCriadoEmDesc(String acao, Pageable pageable);

    long deleteByCriadoEmBefore(LocalDateTime limite);
}
