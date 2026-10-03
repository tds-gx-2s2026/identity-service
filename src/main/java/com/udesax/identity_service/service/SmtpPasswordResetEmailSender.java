package com.udesax.identity_service.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

@Service
@RequiredArgsConstructor
public class SmtpPasswordResetEmailSender implements PasswordResetEmailSender {
    private final JavaMailSender mailSender;

    // Misma URL pública https que el link de verificación de email (#234): el link
    // abre la página GET /auth/reset-password de este servicio, que funciona en
    // cualquier cliente de mail, a diferencia del esquema udesaxmobile://.
    @Value("${app.verification.base-url}")
    private String publicBaseUrl;

    @Value("${spring.mail.username:no-reply@udesa-x.local}")
    private String from;

    @Override
    public void sendResetLink(String email, String token) {
        String link = resetLink(token);
        try {
            // Multipart: HTML con un botón y texto plano con el link, para clientes sin HTML.
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(from);
            helper.setTo(email);
            helper.setSubject("Restablecé tu contraseña de UdeSA-X");
            helper.setText(plainText(link), html(link));
            mailSender.send(message);
        } catch (MessagingException e) {
            throw new MailPreparationException("No se pudo armar el mail de recuperación", e);
        }
    }

    String resetLink(String token) {
        String base =
                publicBaseUrl.endsWith("/") ? publicBaseUrl.substring(0, publicBaseUrl.length() - 1) : publicBaseUrl;
        return base + "/auth/reset-password?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
    }

    private static String plainText(String link) {
        return "Recibimos un pedido para restablecer tu contraseña de UdeSA-X.\n\n"
                + "Abrí este enlace para elegir una nueva. Vence en 10 minutos y solo puede usarse una vez:\n"
                + link + "\n\n"
                + "Si no lo pediste, ignorá este mail: tu contraseña no cambia.";
    }

    private static String html(String link) {
        String href = HtmlUtils.htmlEscape(link, StandardCharsets.UTF_8.name());
        return """
                <!doctype html>
                <html lang="es">
                <body style="margin:0;padding:24px;background:#F5F7FB;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#101828;">
                  <div style="max-width:440px;margin:0 auto;padding:32px 28px;background:#FFFFFF;border:1px solid #E4E7EC;border-radius:16px;">
                    <h1 style="margin:0 0 12px;font-size:22px;">Restablecé tu contraseña</h1>
                    <p style="margin:0 0 24px;color:#475467;font-size:16px;line-height:24px;">Recibimos un pedido para restablecer tu contraseña de UdeSA-X. El enlace vence en 10 minutos y solo puede usarse una vez.</p>
                    <p style="margin:0 0 24px;text-align:center;">
                      <a href="{{HREF}}" style="display:inline-block;padding:13px 24px;background:#2457D6;color:#FFFFFF;font-weight:700;font-size:16px;text-decoration:none;border-radius:10px;">Elegir nueva contraseña</a>
                    </p>
                    <p style="margin:0 0 8px;color:#667085;font-size:13px;line-height:20px;">Si el botón no funciona, copiá este enlace en el navegador:</p>
                    <p style="margin:0 0 24px;font-size:13px;line-height:20px;word-break:break-all;"><a href="{{HREF}}" style="color:#2457D6;">{{HREF}}</a></p>
                    <p style="margin:0;color:#667085;font-size:13px;line-height:20px;">Si no lo pediste, ignorá este mail: tu contraseña no cambia.</p>
                  </div>
                </body>
                </html>
                """.replace("{{HREF}}", href);
    }
}
