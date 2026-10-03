package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

class SmtpPasswordResetEmailSenderTest {

    private static final String PUBLIC_BASE_URL = "https://tds-group-2.tds-linar.udesa.edu.ar/api/identity";

    private JavaMailSender mailSender;
    private SmtpPasswordResetEmailSender sender;

    @BeforeEach
    void setUp() {
        mailSender = mock(JavaMailSender.class);
        when(mailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        sender = new SmtpPasswordResetEmailSender(mailSender);
        ReflectionTestUtils.setField(sender, "publicBaseUrl", PUBLIC_BASE_URL);
        ReflectionTestUtils.setField(sender, "from", "no-reply@udesa-x.local");
    }

    @Test
    void mandaUnMailMultipartConLinkHttpsALaPaginaDeReseteo() throws Exception {
        sender.sendResetLink("ana@udesa.edu.ar", "token-123");

        MimeMessage message = sentMessage();
        String link = PUBLIC_BASE_URL + "/auth/reset-password?token=token-123";
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("ana@udesa.edu.ar");
        assertThat(message.getFrom()[0].toString()).isEqualTo("no-reply@udesa-x.local");
        assertThat(message.getSubject()).isEqualTo("Restablecé tu contraseña de UdeSA-X");

        String plain = partContent(message, "text/plain");
        String html = partContent(message, "text/html");
        assertThat(plain).contains(link).contains("10 minutos").doesNotContain("udesaxmobile://");
        assertThat(html).contains("<a href=\"" + link + "\"").contains("Elegir nueva contraseña");
        assertThat(html).doesNotContain("udesaxmobile://");
    }

    @Test
    void noDuplicaLaBarraSiLaBasePublicaTerminaEnBarra() {
        ReflectionTestUtils.setField(sender, "publicBaseUrl", PUBLIC_BASE_URL + "/");

        assertThat(sender.resetLink("token-123")).isEqualTo(PUBLIC_BASE_URL + "/auth/reset-password?token=token-123");
    }

    @Test
    void codificaElTokenEnLaUrlYLoEscapaEnElHtml() throws Exception {
        sender.sendResetLink("ana@udesa.edu.ar", "a&b\"<c>");

        String html = partContent(sentMessage(), "text/html");
        assertThat(html).contains("token=a%26b%22%3Cc%3E").doesNotContain("<c>");
    }

    @Test
    void siNoPuedeArmarElMail_lanzaMailPreparationExceptionSinEnviar() throws Exception {
        MimeMessage broken = mock(MimeMessage.class);
        when(mailSender.createMimeMessage()).thenReturn(broken);
        doThrow(new MessagingException("roto")).when(broken).setContent(any(Multipart.class));

        assertThatThrownBy(() -> sender.sendResetLink("ana@udesa.edu.ar", "token-123"))
                .isInstanceOf(MailPreparationException.class);
        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    private MimeMessage sentMessage() throws MessagingException {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        MimeMessage message = captor.getValue();
        message.saveChanges();
        return message;
    }

    // Recorre el multipart (en profundidad) y devuelve la primera parte del tipo pedido.
    private static String partContent(Part part, String mimeType) throws MessagingException, IOException {
        List<Part> pending = new ArrayList<>(List.of(part));
        while (!pending.isEmpty()) {
            Part current = pending.remove(0);
            if (current.isMimeType(mimeType)) {
                return (String) current.getContent();
            }
            if (current.getContent() instanceof Multipart multipart) {
                for (int i = 0; i < multipart.getCount(); i++) {
                    pending.add(multipart.getBodyPart(i));
                }
            }
        }
        throw new AssertionError("El mail no tiene una parte " + mimeType);
    }
}
