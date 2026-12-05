package com.osmech.config;

import com.osmech.user.entity.Usuario;
import com.osmech.user.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Inicializador de administrador por variável de ambiente.
 *
 * Substitui o seed de senha hardcoded da migration V10 (que expunha um hash
 * bcrypt real no repositório). Em vez de hardcodear a senha, o admin é criado
 * ou atualizado a partir de ADMIN_EMAIL + ADMIN_INITIAL_PASSWORD.
 *
 * Se as variáveis não estiverem definidas, o inicializador apenas registra um
 * aviso e não altera nada — o admin continua como criado pela migration.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AdminInitializer implements CommandLineRunner {

    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${ADMIN_EMAIL:}")
    private String adminEmail;

    @Value("${ADMIN_INITIAL_PASSWORD:}")
    private String adminPassword;

    @Override
    public void run(String... args) {
        if (adminEmail == null || adminEmail.isBlank() || adminPassword == null || adminPassword.isBlank()) {
            log.warn("ADMIN_EMAIL/ADMIN_INITIAL_PASSWORD não definidos. " +
                    "O administrador não será criado/atualizado por env. " +
                    "Defina as variáveis para controlar a senha do admin de forma segura.");
            return;
        }

        Usuario admin = usuarioRepository.findByEmail(adminEmail).orElseGet(() -> {
            log.info("Criando admin {} via AdminInitializer...", adminEmail);
            return Usuario.builder()
                    .nome("Administrador OSMECH")
                    .email(adminEmail)
                    .role("ADMIN")
                    .plano("PREMIUM")
                    .ativo(true)
                    .build();
        });

        // Sempre atualiza a senha do admin com o valor de env (fresquinho)
        admin.setSenha(passwordEncoder.encode(adminPassword));
        if (!"ADMIN".equals(admin.getRole())) {
            admin.setRole("ADMIN");
        }
        usuarioRepository.save(admin);
        log.info("Admin {} atualizado/criado via AdminInitializer (senha vinda de ADMIN_INITIAL_PASSWORD).", adminEmail);
    }
}
