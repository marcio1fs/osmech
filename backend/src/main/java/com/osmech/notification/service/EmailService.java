package com.osmech.notification.service;


import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * Serviço para envio de e-mails do sistema.
 */
@Service
@Slf4j
public class EmailService {


    // Em dev/local, podemos rodar sem SMTP/JavaMailSender.
    // Para isso, o bean pode ser ausente no contexto.
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private JavaMailSender mailSender;







    @Value("${spring.mail.username:noreply@osmech.com.br}")
    private String fromEmail;

    // Em produção o app Flutter fica em /app/ (nginx) — o link precisa incluir /app.
    // Configure APP_FRONTEND_URL=https://www.osmech.com.br/app em produção.
    @Value("${app.frontend.url:https://www.osmech.com.br/app}")
    private String frontendUrl;

    @Value("${notification.email.enabled:false}")
    private boolean emailEnabled;

    public void enviarEmailRecuperacaoSenha(String to, String token) {
        if (!emailEnabled || mailSender == null) {
            log.error("[EmailService] SMTP não configurado/desabilitado — e-mail de recuperação NÃO enviado para {}. "
                    + "Em produção isso bloqueia a recuperação de senha.", to);
            return;
        }


        String subject = "Recuperação de Senha - OSMECH";
        String link = frontendUrl + "/reset-password?token=" + token;
        String message = "Olá,\n\nVocê solicitou a recuperação de senha da sua conta no OSMECH.\n" +
                "Clique no link abaixo para definir uma nova senha:\n\n" +
                link + "\n\n" +
                "Este link expira em 1 hora.\n\n" +
                "Se você não solicitou isso, ignore este e-mail.";

        enviarEmail(to, subject, message);
    }

    public void enviarEmailVerificacao(String to, String token) {
        if (!emailEnabled || mailSender == null) {
            log.error("[EmailService] SMTP não configurado/desabilitado — e-mail de verificação NÃO enviado para {}.", to);
            return;
        }

        String subject = "Verificação de E-mail - OSMECH";

        String link = frontendUrl + "/verify-email?token=" + token;
        String message = "Olá,\n\nObrigado por se cadastrar no OSMECH!\n" +
                "Para ativar sua conta e garantir que seu e-mail é real, clique no link abaixo:\n\n" +
                link + "\n\n" +
                "Se você não se cadastrou em nosso sistema, ignore este e-mail.";

        enviarEmail(to, subject, message);
    }

    private void enviarEmail(String to, String subject, String content) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(to);
            message.setSubject(subject);
            message.setText(content);
            mailSender.send(message);
            log.info("E-mail enviado com sucesso para: {}", to);
        } catch (Exception e) {
            log.error("Erro ao enviar e-mail para {}: {}", to, e.getMessage());
        }
    }
}
