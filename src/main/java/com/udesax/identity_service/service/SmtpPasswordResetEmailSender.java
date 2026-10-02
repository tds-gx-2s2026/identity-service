package com.udesax.identity_service.service;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SmtpPasswordResetEmailSender implements PasswordResetEmailSender {
    private final JavaMailSender mailSender;

    @Value("${app.password-reset.base-url}")
    private String resetBaseUrl;

    @Value("${spring.mail.username:no-reply@udesa-x.local}")
    private String from;

    @Override
    public void sendResetLink(String email, String token) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(email);
        message.setSubject("Restablecé tu contraseña de UdeSA-X");
        message.setText(
                "Este enlace vence en 10 minutos y solo puede usarse una vez: " + resetBaseUrl + "?token=" + token);
        mailSender.send(message);
    }
}
