# TODO - Correção do erro de startup (JavaMailSender / MessagingException)

**Status: CONCLUÍDO em 04/12/2026**

- [x] Analisar falha: bean `noopMailSender` (DevNoopMailConfiguration) está lançando `jakarta/mail/MessagingException`.
- [x] Ajustar configuração para criar um `JavaMailSender` “noop” que não inicialize sessão/SMTP e não dispare exceção no startup.
- [x] Preferir `@ConditionalOnProperty(notification.email.enabled=false)` para desabilitar completamente a criação do sender real.
- [x] Remover dependência “mailSender obrigatório” no `EmailService` (tornar opcional/proteger construtor) para não quebrar o contexto.
- [x] Recompilar e rodar o backend para confirmar que o ApplicationContext inicia.

**Solução aplicada:** removida a criação do bean noop em `DevNoopMailConfiguration` (classe mantida como documentação). O `EmailService` já usa `@Autowired(required = false)` e ignora o envio quando o sender está ausente/desabilitado. Quando `notification.email.enabled=true` + `spring.mail.*` configurados, o Spring Boot cria o sender real automaticamente.
