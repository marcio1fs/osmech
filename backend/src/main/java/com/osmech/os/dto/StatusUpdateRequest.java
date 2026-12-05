package com.osmech.os.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * DTO para atualização de status de uma Ordem de Serviço.
 */
@Data
public class StatusUpdateRequest {

    @NotBlank(message = "Status é obrigatório")
    @Pattern(regexp = "ABERTA|EM_ANDAMENTO|AGUARDANDO_PECA|AGUARDANDO_APROVACAO|CONCLUIDA|CANCELADA",
            message = "Status inválido. Valores permitidos: ABERTA, EM_ANDAMENTO, AGUARDANDO_PECA, AGUARDANDO_APROVACAO, CONCLUIDA, CANCELADA")
    private String status;
}
