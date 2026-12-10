package com.osmech.config;

import com.osmech.user.entity.Usuario;
import com.osmech.user.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;

/**
 * Inicializador de administrador por variável de ambiente.
 *
 * Regras (corrigem a auditoria 2026-12-04):
 * - Nunca reescreve a senha do admin a cada restart. A senha só é definida
 *   quando o usuário é criado, quando o hash armazenado é um placeholder
 *   (migrations V10/V12) ou quando ADMIN_FORCE_PASSWORD_RESET=true.
 * - Se o admin não existe e não há ADMIN_INITIAL_PASSWORD, falha o startup:
 *   um deploy sem administrador acessível não é um deploy válido.
 * - Não usa mais e-mail pessoal hardcoded; o e-mail vem de ADMIN_EMAIL.
 */
@Component
@RequiredArgsConstructor
@Slf4j
@Order(20)
public class AdminInitializer implements CommandLineRunner {

    private static final String PLACEHOLDER_PREFIX = "PLACEHOLDER";

    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${ADMIN_EMAIL:}")
    private String adminEmail;

    @Value("${ADMIN_INITIAL_PASSWORD:}")
    private String adminPassword;

    @Value("${app.admin.force-password-reset:false}")
    private boolean forcePasswordReset;

    @Override
    public void run(String... args) {
        if (adminEmail == null || adminEmail.isBlank()) {
            log.warn("ADMIN_EMAIL não definido: nenhum administrador será criado/atualizado por env. "
                    + "Em produção, ProductionConfigValidator bloqueia o boot sem esta variável.");
            return;
        }

        String email = adminEmail.toLowerCase(Locale.ROOT).trim();
        Optional<Usuario> existente = usuarioRepository.findByEmail(email);

        if (existente.isEmpty()) {
            criarAdmin(email);
            return;
        }

        atualizarAdminSeNecessario(existente.get());
    }

    private void criarAdmin(String email) {
        if (adminPassword == null || adminPassword.isBlank()) {
            throw new IllegalStateException(
                    "O administrador '" + email + "' não existe e ADMIN_INITIAL_PASSWORD está vazio. "
                            + "Defina ADMIN_INITIAL_PASSWORD (>= 12 caracteres) no primeiro deploy.");
        }

        Usuario admin = Usuario.builder()
                .nome("Administrador OSMECH")
                .email(email)
                .senha(passwordEncoder.encode(adminPassword))
                .telefone("")
                .nomeOficina("OSMECH")
                .role("ADMIN")
                .plano("PREMIUM")
                .ativo(true)
                .emailVerificado(true)
                .build();

        usuarioRepository.save(admin);
        log.info("Admin {} criado via ADMIN_EMAIL/ADMIN_INITIAL_PASSWORD.", email);
    }

    private void atualizarAdminSeNecessario(Usuario admin) {
        boolean alterado = false;

        if (!"ADMIN".equals(admin.getRole())) {
            admin.setRole("ADMIN");
            alterado = true;
        }

        boolean hashUtilizavel = isBcryptHash(admin.getSenha());
        boolean precisaDefinirSenha = forcePasswordReset || !hashUtilizavel;

        if (precisaDefinirSenha) {
            if (adminPassword == null || adminPassword.isBlank()) {
                throw new IllegalStateException(
                        "A senha do admin '" + admin.getEmail() + "' precisa ser definida "
                                + "(hash placeholder ou ADMIN_FORCE_PASSWORD_RESET=true), "
                                + "mas ADMIN_INITIAL_PASSWORD está vazio.");
            }
            admin.setSenha(passwordEncoder.encode(adminPassword));
            alterado = true;
            log.warn("Senha do admin {} redefinida via ADMIN_INITIAL_PASSWORD "
                    + "(forcePasswordReset={}).", admin.getEmail(), forcePasswordReset);
        }

        if (admin.getAtivo() == null) {
            admin.setAtivo(true);
            alterado = true;
        }

        if (alterado) {
            usuarioRepository.save(admin);
            log.info("Admin {} atualizado. A senha só muda em criação, hash placeholder "
                    + "ou ADMIN_FORCE_PASSWORD_RESET=true.", admin.getEmail());
        } else {
            log.info("Admin {} já está configurado; a senha NÃO foi reescrita neste boot.", admin.getEmail());
        }
    }

    /**
     * Um hash bcrypt válido começa com $2a$/$2b$/$2y$ e tem 60 caracteres.
     * O placeholder das migrations (V10/V12) é texto puro e cai aqui.
     */
    static boolean isBcryptHash(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String trimmed = value.trim();
        return trimmed.length() == 60
                && (trimmed.startsWith("$2a$") || trimmed.startsWith("$2b$") || trimmed.startsWith("$2y$")
                    || trimmed.startsWith("$2x$"));
    }

    /** Mantido para leitura de placeholders legados em logs/diagnóstico. */
    static boolean isPlaceholderHash(String value) {
        return value != null && value.startsWith(PLACEHOLDER_PREFIX);
    }
}
