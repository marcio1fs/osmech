package com.osmech.user.service;

import com.osmech.audit.AuditService;
import com.osmech.config.ResourceNotFoundException;
import com.osmech.user.dto.ChangePasswordRequest;
import com.osmech.user.dto.UserProfileRequest;
import com.osmech.user.dto.UserProfileResponse;
import com.osmech.user.entity.Usuario;
import com.osmech.user.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.beans.factory.annotation.Value;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;

/**
 * Serviço de gerenciamento de perfil do usuário.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class UserService {

    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    @Value("${app.upload.logo-dir:/app/uploads/logos}")
    private String logoDir;

    /**
     * Retorna o perfil do usuário logado.
     */
    @Transactional(readOnly = true)
    public UserProfileResponse getPerfil(String email) {
        Usuario usuario = getUsuario(email);
        return toResponse(usuario);
    }

    /**
     * Atualiza dados do perfil do usuário.
     */
    @Transactional
    public UserProfileResponse atualizarPerfil(String email, UserProfileRequest request) {
        Usuario usuario = getUsuario(email);

        if (request.getNome() != null && !request.getNome().isBlank()) {
            usuario.setNome(request.getNome());
        }
        if (request.getTelefone() != null && !request.getTelefone().isBlank()) {
            usuario.setTelefone(request.getTelefone());
        }
        if (request.getNomeOficina() != null) {
            usuario.setNomeOficina(request.getNomeOficina());
        }
        if (request.getCnpjOficina() != null) {
            usuario.setCnpjOficina(normalizarDocumento(request.getCnpjOficina()));
        }
        if (request.getEnderecoLogradouro() != null) {
            usuario.setEnderecoLogradouro(normalizarOpcional(request.getEnderecoLogradouro()));
        }
        if (request.getEnderecoNumero() != null) {
            usuario.setEnderecoNumero(normalizarOpcional(request.getEnderecoNumero()));
        }
        if (request.getEnderecoComplemento() != null) {
            usuario.setEnderecoComplemento(normalizarOpcional(request.getEnderecoComplemento()));
        }
        if (request.getEnderecoBairro() != null) {
            usuario.setEnderecoBairro(normalizarOpcional(request.getEnderecoBairro()));
        }
        if (request.getEnderecoCidade() != null) {
            usuario.setEnderecoCidade(normalizarOpcional(request.getEnderecoCidade()));
        }
        if (request.getEnderecoEstado() != null) {
            final String uf = normalizarOpcional(request.getEnderecoEstado());
            usuario.setEnderecoEstado(uf == null ? null : uf.toUpperCase());
        }
        if (request.getEnderecoCep() != null) {
            usuario.setEnderecoCep(normalizarOpcional(request.getEnderecoCep()));
        }
        if (request.getSiteOficina() != null) {
            usuario.setSiteOficina(normalizarOpcional(request.getSiteOficina()));
        }

        usuarioRepository.save(usuario);
        log.info("Perfil atualizado para usuário: {}", email);
        return toResponse(usuario);
    }

    /**
     * Altera a senha do usuário.
     */
    @Transactional
    public void alterarSenha(String email, ChangePasswordRequest request) {
        Usuario usuario = getUsuario(email);

        // Verificar senha atual
        if (!passwordEncoder.matches(request.getSenhaAtual(), usuario.getSenha())) {
            throw new IllegalArgumentException("Senha atual incorreta");
        }

        // Validar nova senha
        if (request.getNovaSenha().length() < 8) {
            throw new IllegalArgumentException("Nova senha deve ter pelo menos 8 caracteres");
        }

        usuario.setSenha(passwordEncoder.encode(request.getNovaSenha()));
        // Revoga as demais sessões: qualquer JWT emitido antes deixa de valer.
        usuario.setTokenVersion(usuario.getTokenVersion() == null ? 1 : usuario.getTokenVersion() + 1);
        usuarioRepository.save(usuario);
        auditService.registrarSenhaAlterada(email);
        log.info("Senha alterada para usuário: {}", email);
    }

    private static final long MAX_LOGO_BYTES = 2L * 1024 * 1024; // 2MB
    private static final int MAX_LOGO_DIMENSION = 512;
    // Apenas JPG/PNG: o ImageIO padrão do JDK não lê/escreve WebP sem plugin.
    private static final Map<String, String> ALLOWED_IMAGE_TYPES = Map.of(
            "jpg", "jpeg",
            "jpeg", "jpeg",
            "png", "png"
    );

    /**
     * Faz upload da logo do usuário com validação estrita:
     * whitelist de tipos (JPG/PNG), magic bytes via ImageIO, limite de 2MB,
     * redimensionamento para no máximo 512x512 e remoção da logo antiga.
     */
    @Transactional
    public String uploadLogo(String email, MultipartFile file) throws Exception {
        Usuario usuario = getUsuario(email);

        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Arquivo vazio");
        }
        if (file.getSize() > MAX_LOGO_BYTES) {
            throw new IllegalArgumentException("Arquivo muito grande. Tamanho máximo: 2MB.");
        }

        // 1) Valida magic bytes — rejeita HTML/SVG/EXE disfarçados de imagem
        byte[] bytes = file.getBytes();
        BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (Exception e) {
            throw new IllegalArgumentException("Arquivo inválido. Envie uma imagem válida (JPG ou PNG).");
        }
        if (image == null) {
            throw new IllegalArgumentException("Arquivo inválido. Envie uma imagem válida (JPG ou PNG).");
        }

        // 2) Detecta o formato real pela leitura (não pelo filename)
        String detectedFormat = detectImageFormat(bytes);
        if (detectedFormat == null || !ALLOWED_IMAGE_TYPES.containsKey(detectedFormat)) {
            throw new IllegalArgumentException("Formato não permitido. Use JPG ou PNG.");
        }
        String canonicalFormat = ALLOWED_IMAGE_TYPES.get(detectedFormat);
        String extension = "." + (canonicalFormat.equals("jpeg") ? "jpg" : canonicalFormat);

        // 3) Redimensiona para no máximo 512x512 mantendo proporção
        BufferedImage resized = resizeImage(image, MAX_LOGO_DIMENSION, canonicalFormat);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(resized, canonicalFormat, out)) {
            throw new IllegalArgumentException("Não foi possível processar a imagem.");
        }
        byte[] processedBytes = out.toByteArray();

        // Criar o diretório se não existir
        Path dir = Paths.get(logoDir).toAbsolutePath().normalize();
        Files.createDirectories(dir);

        // 4) Nome único com extensão FORÇADA pelo formato detectado (nunca pelo filename)
        String newFilename = "logo_" + usuario.getId() + "_" + UUID.randomUUID().toString() + extension;
        Path targetLocation = dir.resolve(newFilename);
        if (!targetLocation.startsWith(dir)) {
            throw new IllegalArgumentException("Nome de arquivo inválido.");
        }
        Files.write(targetLocation, processedBytes);

        // 5) Remove logo antiga (evita órfãos e enchimento de disco)
        deleteOldLogo(usuario.getLogoUrl(), dir);

        // Construir a URL pública
        String logoUrlPath = "/api/uploads/logos/" + newFilename;
        usuario.setLogoUrl(logoUrlPath);
        usuarioRepository.save(usuario);

        log.info("Logo atualizada para usuário: {}", email);
        return logoUrlPath;
    }

    private String detectImageFormat(byte[] bytes) {
        if (bytes.length < 8) {
            return null;
        }
        // JPEG: FF D8 FF
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return "jpeg";
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
            return "png";
        }
        return null;
    }

    private BufferedImage resizeImage(BufferedImage original, int maxDimension, String format) {
        int width = original.getWidth();
        int height = original.getHeight();
        // JPEG não suporta alfa — converte para RGB com fundo branco
        BufferedImage source = original;
        if ("jpeg".equals(format) && original.getType() != BufferedImage.TYPE_INT_RGB) {
            BufferedImage rgb = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D g0 = rgb.createGraphics();
            g0.setColor(java.awt.Color.WHITE);
            g0.fillRect(0, 0, width, height);
            g0.drawImage(original, 0, 0, null);
            g0.dispose();
            source = rgb;
        }
        if (width <= maxDimension && height <= maxDimension) {
            return source;
        }
        double ratio = Math.min((double) maxDimension / width, (double) maxDimension / height);
        int newWidth = Math.max(1, (int) Math.round(width * ratio));
        int newHeight = Math.max(1, (int) Math.round(height * ratio));
        int type = "jpeg".equals(format) ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB;
        BufferedImage resized = new BufferedImage(newWidth, newHeight, type);
        Graphics2D g = resized.createGraphics();
        if ("jpeg".equals(format)) {
            g.setColor(java.awt.Color.WHITE);
            g.fillRect(0, 0, newWidth, newHeight);
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(source, 0, 0, newWidth, newHeight, null);
        g.dispose();
        return resized;
    }

    private void deleteOldLogo(String oldLogoUrl, Path dir) {
        if (oldLogoUrl == null || oldLogoUrl.isBlank()) {
            return;
        }
        try {
            String filename = oldLogoUrl.substring(oldLogoUrl.lastIndexOf('/') + 1);
            // Apenas deleta arquivos no padrão logo_* dentro do dir (nunca fora)
            if (filename.startsWith("logo_") && !filename.contains("..") && !filename.contains("/") && !filename.contains("\\")) {
                Path oldFile = dir.resolve(filename).normalize();
                if (oldFile.startsWith(dir)) {
                    Files.deleteIfExists(oldFile);
                }
            }
        } catch (Exception e) {
            log.warn("Não foi possível remover logo antiga: {}", e.getMessage());
        }
    }

    private Usuario getUsuario(String email) {
        return usuarioRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado"));
    }

    private UserProfileResponse toResponse(Usuario usuario) {
        return UserProfileResponse.builder()
                .id(usuario.getId())
                .nome(usuario.getNome())
                .email(usuario.getEmail())
                .telefone(usuario.getTelefone())
                .nomeOficina(usuario.getNomeOficina())
                .cnpjOficina(usuario.getCnpjOficina())
                .enderecoLogradouro(usuario.getEnderecoLogradouro())
                .enderecoNumero(usuario.getEnderecoNumero())
                .enderecoComplemento(usuario.getEnderecoComplemento())
                .enderecoBairro(usuario.getEnderecoBairro())
                .enderecoCidade(usuario.getEnderecoCidade())
                .enderecoEstado(usuario.getEnderecoEstado())
                .enderecoCep(usuario.getEnderecoCep())
                .siteOficina(usuario.getSiteOficina())
                .logoUrl(usuario.getLogoUrl())
                .role(usuario.getRole())
                .plano(usuario.getPlano())
                .ativo(usuario.getAtivo())
                .criadoEm(usuario.getCriadoEm())
                .build();
    }

    private String normalizarOpcional(String valor) {
        final String trimmed = valor == null ? "" : valor.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String normalizarDocumento(String valor) {
        final String digits = valor == null ? "" : valor.replaceAll("\\D", "");
        return digits.isBlank() ? null : digits;
    }
}
