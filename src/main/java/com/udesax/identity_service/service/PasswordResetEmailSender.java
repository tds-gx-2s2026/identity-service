package com.udesax.identity_service.service;

public interface PasswordResetEmailSender {
    void sendResetLink(String email, String token);
}
