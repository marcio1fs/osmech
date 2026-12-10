package com.osmech.user.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

/**
 * Entidade que representa um usuário do sistema (dono de oficina / admin).
 */
@Entity
@Table(name = "usuarios")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Usuario {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String nome;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String senha;

    @Column(nullable = false)
    private String telefone;

    /** Nome da oficina do usuário */
    @Column(name = "nome_oficina")
    private String nomeOficina;
    /** CNPJ da oficina */
    @Column(name = "cnpj_oficina")
    private String cnpjOficina;

    /** Endereco da oficina */
    @Column(name = "endereco_logradouro")
    private String enderecoLogradouro;

    @Column(name = "endereco_numero")
    private String enderecoNumero;

    @Column(name = "endereco_complemento")
    private String enderecoComplemento;

    @Column(name = "endereco_bairro")
    private String enderecoBairro;

    @Column(name = "endereco_cidade")
    private String enderecoCidade;

    @Column(name = "endereco_estado")
    private String enderecoEstado;

    @Column(name = "endereco_cep")
    private String enderecoCep;

    @Column(name = "logo_url")
    private String logoUrl;

    /** Site da oficina */
    @Column(name = "site_oficina")
    private String siteOficina;

    /** Role do usuário: ADMIN ou OFICINA */
    @Column(nullable = false)
    @Builder.Default
    private String role = "OFICINA";

    /** Plano atual: FREE, PRO, PRO_PLUS, PREMIUM */
    @Column(nullable = false)
    @Builder.Default
    private String plano = "FREE";

    /** Indica se a assinatura está ativa */
    @Column(nullable = false)
    @Builder.Default
    private Boolean ativo = true;

    /** Indica se o e-mail foi verificado (V7) */
    @Column(name = "email_verificado")
    @Builder.Default
    private Boolean emailVerificado = false;

    /** Hash SHA-256 do token de verificação de e-mail (V7) */
    @Column(name = "verification_token")
    private String verificationToken;

    /** Hash SHA-256 do token de recuperação de senha (V7) */
    @Column(name = "reset_password_token")
    private String resetPasswordToken;

    /** Expiração do token de recuperação de senha (V7) */
    @Column(name = "reset_password_token_expiry")
    private LocalDateTime resetPasswordTokenExpiry;

    /**
     * Versão do token JWT (V13). Incrementada ao trocar/redefinir a senha
     * para revogar imediatamente todas as sessões emitidas anteriormente.
     */
    @Column(name = "token_version", nullable = false)
    @Builder.Default
    private Integer tokenVersion = 0;

    @Column(name = "criado_em", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime criadoEm = LocalDateTime.now();

    @Column(name = "atualizado_em")
    private LocalDateTime atualizadoEm;

    @PrePersist
    protected void onCreate() {
        if (this.criadoEm == null) {
            this.criadoEm = LocalDateTime.now();
        }
        if (this.emailVerificado == null) {
            this.emailVerificado = false;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        this.atualizadoEm = LocalDateTime.now();
    }
}


