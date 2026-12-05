package com.osmech.notification.service;

/**
 * Configuração histórica para dev/local sem SMTP.
 *
 * Removida a criação do bean {@code JavaMailSender} noop ({@code new JavaMailSenderImpl()}):
 * um sender sem host pode lançar {@code MessagingException} no startup e quebra o
 * ApplicationContext. O {@link EmailService} já declara o sender como opcional
 * ({@code @Autowired(required = false)}) e ignora o envio quando ausente/desabilitado,
 * portanto nenhum bean noop é necessário.
 *
 * Quando {@code notification.email.enabled=true} e {@code spring.mail.*} estão
 * configurados, o Spring Boot cria o {@code JavaMailSender} real automaticamente.
 *
 * TODO fechado: ver TODO.md (erro de startup JavaMailSender / MessagingException).
 */
public class DevNoopMailConfiguration {
    // Intencionalmente sem @Configuration/@Bean — ver javadoc acima.
}
