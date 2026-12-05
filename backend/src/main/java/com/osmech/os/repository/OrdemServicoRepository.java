package com.osmech.os.repository;

import com.osmech.os.entity.OrdemServico;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Repositório para operações de persistência de Ordem de Serviço.
 */
@Repository
public interface OrdemServicoRepository extends JpaRepository<OrdemServico, Long> {

    /** Busca todas as OS de um usuário (oficina) */
    List<OrdemServico> findByUsuarioIdOrderByCriadoEmDesc(Long usuarioId);

    /** Busca paginada das OS de um usuário */
    Page<OrdemServico> findByUsuarioIdOrderByCriadoEmDesc(Long usuarioId, Pageable pageable);

    /** Busca OS por status de um usuário */
    List<OrdemServico> findByUsuarioIdAndStatusOrderByCriadoEmDesc(Long usuarioId, String status);

    /** Busca OS pela placa do veículo de um usuário */
    List<OrdemServico> findByUsuarioIdAndPlacaContainingIgnoreCase(Long usuarioId, String placa);

    /** Conta total de OS de um usuário */
    long countByUsuarioId(Long usuarioId);

    /** Conta OS por status de um usuário */
    long countByUsuarioIdAndStatus(Long usuarioId, String status);

    /** Conta OS de um usuário criadas em um período (para limite mensal do plano) */
    long countByUsuarioIdAndCriadoEmBetween(Long usuarioId, LocalDateTime inicio, LocalDateTime fim);

    /** Busca OS por usuário e período */
    List<OrdemServico> findByUsuarioIdAndCriadoEmBetweenOrderByCriadoEmDesc(Long usuarioId, LocalDateTime inicio, LocalDateTime fim);
}
