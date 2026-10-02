package com.udesax.identity_service.service;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SmtpVerificationEmailSender implements VerificationEmailSender {

    private final JavaMailSender mailSender;

    @Value("${app.verification.base-url}")
    private String verificationBaseUrl;

    @Value("${spring.mail.username:no-reply@udesa-x.local}")
    private String from;

    @Override
    public void sendVerificationToken(String email, String token) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(email);
        message.setSubject("Verificá tu cuenta de UdeSA-X");
        message.setText("Abrí este enlace para verificar tu cuenta: " + verificationBaseUrl
                + "/auth/verify-email?token=" + token);
        mailSender.send(message);
    }
}
