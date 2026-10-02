package com.udesax.identity_service.dto;

import com.udesax.identity_service.service.TemporaryCredential;
import java.time.Instant;

public record TemporaryCredentialResponse(
        AdminAccountResponse admin, String temporaryPassword, Instant temporaryPasswordExpiresAt) {

    public static TemporaryCredentialResponse from(TemporaryCredential credential) {
        return new TemporaryCredentialResponse(
                AdminAccountResponse.from(credential.admin()),
                credential.temporaryPassword(),
                credential.admin().getTemporaryPasswordExpiresAt());
    }
}
