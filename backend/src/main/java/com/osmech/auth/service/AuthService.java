package com.osmech.auth.service;

import com.osmech.audit.AuditService;
import com.osmech.auth.dto.AuthResponse;
import com.osmech.auth.dto.LoginRequest;
import com.osmech.auth.dto.RegisterRequest;
import com.osmech.security.JwtUtil;
import com.osmech.user.entity.Usuario;
import com.osmech.user.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Serviço responsável por autenticação e cadastro de usuários.
 * Inclui verificação de e-mail e recuperação de senha com tokens hasheados (SHA-256)
 * e expiração de 1 hora para recuperação.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AuthService {

    private static final long RESET_TOKEN_EXPIRY_HOURS = 1;

    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final com.osmech.notification.service.EmailService emailService;
    private final AuditService auditService;

    /**
     * Realiza o cadastro de um novo usuário.
     * Salva token de verificação (hash) e envia e-mail de verificação.
     * Retorna JWT + plano para login automático (compatível com o frontend).
     */
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String email = request.getEmail().toLowerCase().trim();

        // Validação básica de tamanho de e-mail
        if (email.length() < 5) {
            throw new IllegalArgumentException("Por favor, utilize um e-mail válido.");
        }

        if (usuarioRepository.existsByEmail(email)) {
            throw new IllegalArgumentException("Este e-mail já está em uso.");
        }

        // Gera token de verificação (armazena apenas o hash)
        String rawVerificationToken = UUID.randomUUID().toString();
        String hashedVerificationToken = hashToken(rawVerificationToken);

        // Cria o usuário com senha criptografada e não verificado
        Usuario usuario = Usuario.builder()
                .nome(request.getNome())
                .email(email)
                .senha(passwordEncoder.encode(request.getSenha()))
                .telefone(request.getTelefone())
                .nomeOficina(request.getNomeOficina())
                .role("OFICINA")
                .emailVerificado(false)
                .verificationToken(hashedVerificationToken)
                .build();

        usuarioRepository.save(usuario);
        auditService.registrarUsuarioRegistrado(usuario.getId(), email);

        // Envia e-mail de verificação (EmailService ignora silenciosamente se SMTP desabilitado)
        try {
            emailService.enviarEmailVerificacao(email, rawVerificationToken);
        } catch (Exception e) {
            log.error("Falha ao enviar e-mail de verificação para {}: {}", email, e.getMessage());
        }

        // Gera JWT para login automático (frontend espera token + plano)
        String jwt = jwtUtil.generateToken(usuario.getEmail(), usuario.getRole(), usuario.getTokenVersion());

        return AuthResponse.builder()
                .token(jwt)
                .email(usuario.getEmail())
                .nome(usuario.getNome())
                .role(usuario.getRole())
                .plano(usuario.getPlano())
                .build();
    }

    /**
     * Realiza o login do usuário.
     */
    public AuthResponse login(LoginRequest request) {
        String email = request.getEmail().toLowerCase().trim();
        Usuario usuario = usuarioRepository.findByEmail(email)
                .orElse(null);

        if (usuario == null || !passwordEncoder.matches(request.getSenha(), usuario.getSenha())) {
            auditService.registrarLogin(email, false, null);
            throw new org.springframework.security.authentication.BadCredentialsException("E-mail ou senha incorretos.");
        }

        if (!Boolean.TRUE.equals(usuario.getAtivo())) {
            auditService.registrarLogin(email, false, null);
            throw new org.springframework.security.authentication.BadCredentialsException("E-mail ou senha incorretos.");
        }

        auditService.registrarLogin(email, true, null);
        // Gera token JWT
        String token = jwtUtil.generateToken(usuario.getEmail(), usuario.getRole(), usuario.getTokenVersion());

        return AuthResponse.builder()
                .token(token)
                .email(usuario.getEmail())
                .nome(usuario.getNome())
                .role(usuario.getRole())
                .plano(usuario.getPlano())
                .build();
    }

    /**
     * Verifica o e-mail do usuário a partir do token enviado por e-mail.
     */
    @Transactional
    public void verifyEmail(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Token de verificação inválido.");
        }
        String hashed = hashToken(token.trim());
        Usuario usuario = usuarioRepository.findByVerificationToken(hashed)
                .orElseThrow(() -> new IllegalArgumentException("Token de verificação inválido ou expirado."));

        usuario.setEmailVerificado(true);
        usuario.setVerificationToken(null);
        usuarioRepository.save(usuario);
        auditService.registrarEmailVerificado(usuario.getEmail());
        log.info("E-mail verificado para usuário: {}", usuario.getEmail());
    }

    /**
     * Solicita recuperação de senha.
     * Anti-enumeração: sempre retorna sem erro, mesmo se o e-mail não existir.
     */
    @Transactional
    public void forgotPassword(String email) {
        if (email == null || email.isBlank()) {
            return;
        }
        String normalized = email.toLowerCase().trim();
        usuarioRepository.findByEmail(normalized).ifPresent(usuario -> {
            String rawToken = UUID.randomUUID().toString();
            usuario.setResetPasswordToken(hashToken(rawToken));
            usuario.setResetPasswordTokenExpiry(LocalDateTime.now().plusHours(RESET_TOKEN_EXPIRY_HOURS));
            usuarioRepository.save(usuario);
            try {
                emailService.enviarEmailRecuperacaoSenha(normalized, rawToken);
            } catch (Exception e) {
                log.error("Falha ao enviar e-mail de recuperação para {}: {}", normalized, e.getMessage());
            }
            log.info("E-mail de recuperação solicitado para: {}", normalized);
        });
        // Se não existir, não faz nada (não revela se o e-mail está cadastrado)
    }

    /**
     * Redefine a senha a partir do token de recuperação.
     */
    @Transactional
    public void resetPassword(String token, String newPassword) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Token de recuperação inválido.");
        }
        if (newPassword == null || newPassword.length() < 8) {
            throw new IllegalArgumentException("Nova senha deve ter pelo menos 8 caracteres.");
        }
        String hashed = hashToken(token.trim());
        Usuario usuario = usuarioRepository.findByResetPasswordToken(hashed)
                .orElseThrow(() -> new IllegalArgumentException("Token de recuperação inválido ou expirado."));

        if (usuario.getResetPasswordTokenExpiry() == null
                || usuario.getResetPasswordTokenExpiry().isBefore(LocalDateTime.now())) {
            usuario.setResetPasswordToken(null);
            usuario.setResetPasswordTokenExpiry(null);
            usuarioRepository.save(usuario);
            throw new IllegalArgumentException("Token de recuperação expirado. Solicite um novo.");
        }

        usuario.setSenha(passwordEncoder.encode(newPassword));
        usuario.setResetPasswordToken(null);
        usuario.setResetPasswordTokenExpiry(null);
        // Revoga todas as sessões emitidas antes da redefinição.
        usuario.setTokenVersion(usuario.getTokenVersion() == null ? 1 : usuario.getTokenVersion() + 1);
        usuarioRepository.save(usuario);
        auditService.registrarSenhaRecuperada(usuario.getEmail());
        log.info("Senha redefinida para usuário: {}", usuario.getEmail());
    }

    /**
     * Hash SHA-256 hex do token (armazenamento seguro — nunca persiste o token puro).
     */
    static String hashToken(String raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Algoritmo SHA-256 não disponível", e);
        }
    }
}
