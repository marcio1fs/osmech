package com.osmech.auth.service;

import com.osmech.audit.AuditService;
import com.osmech.auth.dto.AuthResponse;
import com.osmech.auth.dto.LoginRequest;
import com.osmech.notification.service.EmailService;
import com.osmech.security.JwtUtil;
import com.osmech.user.entity.Usuario;
import com.osmech.user.repository.UsuarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTest {

    private UsuarioRepository usuarioRepository;
    private PasswordEncoder passwordEncoder;
    private JwtUtil jwtUtil;
    private EmailService emailService;
    private AuditService auditService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        usuarioRepository = mock(UsuarioRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        jwtUtil = mock(JwtUtil.class);
        emailService = mock(EmailService.class);
        auditService = mock(AuditService.class);
        authService = new AuthService(usuarioRepository, passwordEncoder, jwtUtil, emailService, auditService);
    }

    @Test
    void loginEmiteTokenComVersaoAtual() {
        Usuario usuario = Usuario.builder()
                .id(1L)
                .nome("Oficina")
                .email("oficina@example.com")
                .senha("hash")
                .telefone("")
                .role("OFICINA")
                .plano("PRO")
                .ativo(true)
                .tokenVersion(4)
                .build();

        when(usuarioRepository.findByEmail("oficina@example.com")).thenReturn(Optional.of(usuario));
        when(passwordEncoder.matches("senha-correta", "hash")).thenReturn(true);
        when(jwtUtil.generateToken("oficina@example.com", "OFICINA", 4)).thenReturn("jwt-novo");

        LoginRequest request = new LoginRequest();
        request.setEmail("oficina@example.com");
        request.setSenha("senha-correta");

        AuthResponse response = authService.login(request);

        assertEquals("jwt-novo", response.getToken());
        verify(auditService).registrarLogin("oficina@example.com", true, null);
    }

    @Test
    void loginRejeitaSenhaIncorreta() {
        Usuario usuario = Usuario.builder()
                .email("oficina@example.com")
                .senha("hash")
                .ativo(true)
                .build();
        when(usuarioRepository.findByEmail("oficina@example.com")).thenReturn(Optional.of(usuario));
        when(passwordEncoder.matches("errada", "hash")).thenReturn(false);

        LoginRequest request = new LoginRequest();
        request.setEmail("oficina@example.com");
        request.setSenha("errada");

        assertThrows(BadCredentialsException.class, () -> authService.login(request));
        verify(jwtUtil, never()).generateToken(anyString(), anyString(), anyInt());
    }

    @Test
    void resetDeSenhaIncrementaTokenVersionERevogaSessoes() {
        String rawToken = "token-de-recuperacao";
        Usuario usuario = Usuario.builder()
                .id(10L)
                .email("oficina@example.com")
                .senha("senha-antiga-hash")
                .telefone("")
                .ativo(true)
                .tokenVersion(2)
                .resetPasswordTokenExpiry(LocalDateTime.now().plusHours(1))
                .build();

        when(usuarioRepository.findByResetPasswordToken(AuthService.hashToken(rawToken)))
                .thenReturn(Optional.of(usuario));
        when(passwordEncoder.encode("NovaSenha123")).thenReturn("senha-nova-hash");

        authService.resetPassword(rawToken, "NovaSenha123");

        assertEquals(3, usuario.getTokenVersion());
        assertEquals("senha-nova-hash", usuario.getSenha());
        verify(usuarioRepository).save(usuario);
        verify(auditService).registrarSenhaRecuperada("oficina@example.com");
    }

    @Test
    void resetRejeitaSenhaCurta() {
        assertThrows(IllegalArgumentException.class,
                () -> authService.resetPassword("token", "1234567"));
    }

    @Test
    void resetRejeitaTokenExpirado() {
        String rawToken = "expirado";
        Usuario usuario = Usuario.builder()
                .email("oficina@example.com")
                .ativo(true)
                .tokenVersion(0)
                .resetPasswordTokenExpiry(LocalDateTime.now().minusMinutes(5))
                .build();
        when(usuarioRepository.findByResetPasswordToken(AuthService.hashToken(rawToken)))
                .thenReturn(Optional.of(usuario));

        assertThrows(IllegalArgumentException.class,
                () -> authService.resetPassword(rawToken, "NovaSenha123"));
        assertEquals(0, usuario.getTokenVersion());
    }
}
