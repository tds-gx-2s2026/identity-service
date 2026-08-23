package com.udesax.identity_service.service;

import lombok.RequiredArgsConstructor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SmtpSecurityNotificationSender implements SecurityNotificationSender {
    private final JavaMailSender mailSender;

    @Override
    public void sendPasswordChanged(String email) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(email);
        message.setSubject("Tu contraseña de UdeSA-X fue modificada");
        message.setText("Tu contraseña fue modificada. Si no realizaste este cambio, contactá a soporte de inmediato.");
        mailSender.send(message);
    }
}
