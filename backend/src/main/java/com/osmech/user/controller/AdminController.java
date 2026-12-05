package com.osmech.user.controller;

import com.osmech.user.entity.Usuario;
import com.osmech.user.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Controller para operações administrativas restritas aos administradores do sistema.
 */
@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private final UsuarioRepository usuarioRepository;

    /**
     * Retorna dados consolidados sobre os usuários (paginado).
     * Acesso restrito a usuários com role 'ADMIN' (ROLE_ADMIN).
     */
    @GetMapping("/dashboard")
    public ResponseEntity<Map<String, Object>> getDashboardData(
            @PageableDefault(size = 20) Pageable pageable) {
        long totalUsuarios = usuarioRepository.count();
        Pageable safe = PageRequest.of(pageable.getPageNumber(),
                Math.min(pageable.getPageSize(), 100),
                pageable.getSort().isUnsorted() ? Sort.by(Sort.Direction.DESC, "criadoEm") : pageable.getSort());
        Page<Usuario> pagina = usuarioRepository.findAll(safe);

        List<Map<String, Object>> usuariosData = pagina.getContent().stream().map(u -> {
            Map<String, Object> map = new HashMap<>();
            map.put("id", u.getId());
            map.put("nome", u.getNome());
            map.put("email", u.getEmail());
            map.put("telefone", u.getTelefone());
            map.put("nomeOficina", u.getNomeOficina());
            map.put("role", u.getRole());
            map.put("plano", u.getPlano());
            map.put("ativo", u.getAtivo());
            map.put("criadoEm", u.getCriadoEm());
            return map;
        }).collect(Collectors.toList());

        Map<String, Object> response = new HashMap<>();
        response.put("totalUsuarios", totalUsuarios);
        response.put("usuarios", usuariosData);
        response.put("page", pagina.getNumber());
        response.put("size", pagina.getSize());
        response.put("totalPages", pagina.getTotalPages());

        return ResponseEntity.ok(response);
    }
}
