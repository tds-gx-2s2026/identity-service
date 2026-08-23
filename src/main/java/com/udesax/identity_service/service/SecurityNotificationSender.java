package com.udesax.identity_service.service;

public interface SecurityNotificationSender {
    void sendPasswordChanged(String email);
}
