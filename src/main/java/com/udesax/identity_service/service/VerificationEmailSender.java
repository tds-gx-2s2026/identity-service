package com.udesax.identity_service.service;

public interface VerificationEmailSender {
    void sendVerificationToken(String email, String token);
}
