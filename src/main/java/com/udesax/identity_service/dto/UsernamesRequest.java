package com.udesax.identity_service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Lote de handles a resolver para menciones (udesa-x#108); máximo 10 por post. */
public record UsernamesRequest(@NotEmpty @Size(max = 10) List<@NotBlank String> usernames) {}
