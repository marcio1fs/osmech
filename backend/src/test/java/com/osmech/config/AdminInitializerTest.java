package com.osmech.config;

import com.osmech.user.entity.Usuario;
import com.osmech.user.repository.UsuarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminInitializerTest {

    private static final String EMAIL = "admin@osmech.com.br";
    private static final String SENHA = "SenhaAdminForte123";
    private static final String HASH_VALIDO = "$2a$10$" + "a".repeat(53);

    private UsuarioRepository usuarioRepository;
    private PasswordEncoder passwordEncoder;
    private AdminInitializer initializer;

    @BeforeEach
    void setUp() {
        usuarioRepository = mock(UsuarioRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        initializer = new AdminInitializer(usuarioRepository, passwordEncoder);
        ReflectionTestUtils.setField(initializer, "adminEmail", EMAIL);
        ReflectionTestUtils.setField(initializer, "adminPassword", SENHA);
        ReflectionTestUtils.setField(initializer, "forcePasswordReset", false);
    }

    @Test
    void criaAdminQuandoNaoExiste() {
        when(usuarioRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());
        when(passwordEncoder.encode(SENHA)).thenReturn(HASH_VALIDO);

        initializer.run();

        ArgumentCaptor<Usuario> captor = ArgumentCaptor.forClass(Usuario.class);
        verify(usuarioRepository).save(captor.capture());
        Usuario salvo = captor.getValue();
        assertEquals(EMAIL, salvo.getEmail());
        assertEquals("ADMIN", salvo.getRole());
        assertEquals(HASH_VALIDO, salvo.getSenha());
        assertNotNull(salvo.getTelefone(), "telefone é NOT NULL no schema");
    }

    @Test
    void naoReescreveSenhaDeAdminJaConfigurado() {
        Usuario admin = adminExistente(HASH_VALIDO);
        when(usuarioRepository.findByEmail(EMAIL)).thenReturn(Optional.of(admin));

        initializer.run();

        verify(passwordEncoder, never()).encode(anyString());
        verify(usuarioRepository, never()).save(any(Usuario.class));
    }

    @Test
    void reescreveSenhaQuandoHashEhPlaceholder() {
        Usuario admin = adminExistente("PLACEHOLDER_HASH_A_SER_SOBRESCRITO_POR_ADMIN_INITIALIZER");
        when(usuarioRepository.findByEmail(EMAIL)).thenReturn(Optional.of(admin));
        when(passwordEncoder.encode(SENHA)).thenReturn(HASH_VALIDO);

        initializer.run();

        assertEquals(HASH_VALIDO, admin.getSenha());
        verify(usuarioRepository).save(admin);
    }

    @Test
    void reescreveSenhaQuandoResetForcado() {
        ReflectionTestUtils.setField(initializer, "forcePasswordReset", true);
        Usuario admin = adminExistente(HASH_VALIDO);
        when(usuarioRepository.findByEmail(EMAIL)).thenReturn(Optional.of(admin));
        when(passwordEncoder.encode(SENHA)).thenReturn("$2b$10$" + "b".repeat(53));

        initializer.run();

        verify(usuarioRepository).save(admin);
        assertEquals("$2b$10$" + "b".repeat(53), admin.getSenha());
    }

    @Test
    void falhaQuandoAdminNaoExisteESemSenha() {
        ReflectionTestUtils.setField(initializer, "adminPassword", "");
        when(usuarioRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

        assertThrows(IllegalStateException.class, () -> initializer.run());
    }

    @Test
    void falhaQuandoHashPlaceholderESemSenha() {
        ReflectionTestUtils.setField(initializer, "adminPassword", "");
        when(usuarioRepository.findByEmail(EMAIL))
                .thenReturn(Optional.of(adminExistente("PLACEHOLDER_HASH")));

        assertThrows(IllegalStateException.class, () -> initializer.run());
    }

    @Test
    void ignoraQuandoAdminEmailNaoDefinido() {
        ReflectionTestUtils.setField(initializer, "adminEmail", "");

        initializer.run();

        verify(usuarioRepository, never()).save(any(Usuario.class));
    }

    private Usuario adminExistente(String senha) {
        return Usuario.builder()
                .nome("Admin")
                .email(EMAIL)
                .senha(senha)
                .telefone("")
                .role("ADMIN")
                .plano("PREMIUM")
                .ativo(true)
                .build();
    }
}
