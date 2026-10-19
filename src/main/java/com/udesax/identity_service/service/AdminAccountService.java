package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.AdminAuditAction;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AdminAccountConflictException;
import com.udesax.identity_service.exception.AdminActionForbiddenException;
import com.udesax.identity_service.exception.AdminTargetNotFoundException;
import com.udesax.identity_service.exception.InvalidAdminRoleException;
import com.udesax.identity_service.exception.InvalidEmailFormatException;
import com.udesax.identity_service.exception.InvalidRegistrationFieldException;
import com.udesax.identity_service.exception.InvalidUsernameFormatException;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Alta de administradores con contraseña temporal (#50, spec
 * docs/specs/50-creacion-de-administradores.md). Solo un SUPERADMIN activo
 * gestiona administradores (CA.2); rol y estado se leen de la base, no del JWT.
 */
@Service
@RequiredArgsConstructor
public class AdminAccountService {

    static final Duration TEMPORARY_PASSWORD_VALIDITY = Duration.ofHours(24);
    private static final List<Role> ADMIN_ROLES = List.of(Role.MODERATOR, Role.SUPERADMIN);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TemporaryPasswordGenerator temporaryPasswordGenerator;
    private final AdminEmailDomainPolicy emailDomainPolicy;
    private final AdminAuditService adminAuditService;

    @Transactional
    public TemporaryCredential create(UUID actorId, String email, String username, String displayName, Role role) {
        User actor = requireSuperAdmin(actorId);
        User admin = newAdmin(email, username, displayName, role);
        String temporaryPassword = assignTemporaryPassword(admin);
        User saved = userRepository.save(admin);
        adminAuditService.record(actor, AdminAuditAction.ALTA_ADMINISTRADOR, saved.getId(), role.name());
        return new TemporaryCredential(saved, temporaryPassword);
    }

    @Transactional(readOnly = true)
    public List<User> list(UUID actorId) {
        requireSuperAdmin(actorId);
        return userRepository.findAdministrators(ADMIN_ROLES, AccountStatus.DELETED);
    }

    /** CA.3: una temporal vencida (o perdida) se reemplaza; la contraseña real de un admin no. */
    @Transactional
    public TemporaryCredential regenerate(UUID actorId, UUID adminId) {
        User actor = requireSuperAdmin(actorId);
        User admin = userRepository
                .findByIdForUpdate(adminId)
                .filter(user -> ADMIN_ROLES.contains(user.getRole()))
                .filter(user -> user.getStatus() != AccountStatus.DELETED)
                .orElseThrow(AdminTargetNotFoundException::new);
        if (!admin.isMustChangePassword()) {
            throw new AdminAccountConflictException("El administrador ya cambió su contraseña temporal");
        }
        // Un bloqueo por intentos con la temporal anterior no debe trabar la nueva.
        admin.setAdminFailedLoginAttempts(0);
        admin.setAdminLockedUntil(null);
        String temporaryPassword = assignTemporaryPassword(admin);
        User saved = userRepository.save(admin);
        adminAuditService.record(actor, AdminAuditAction.NUEVA_CONTRASENA_TEMPORAL, saved.getId(), null);
        return new TemporaryCredential(saved, temporaryPassword);
    }

    /**
     * Primer SUPERADMIN (#66): sin él nadie puede usar {@link #create}. Lo crea
     * solo si no hay ningún SUPERADMIN no eliminado, así que es idempotente entre
     * arranques. La contraseña la elige el operador y no es temporal: una
     * temporal vencida no tendría quién la regenere.
     */
    @Transactional
    public Optional<User> bootstrapSuperAdmin(String email, String username, String displayName, String password) {
        if (userRepository.existsByRoleAndStatusNot(Role.SUPERADMIN, AccountStatus.DELETED)) {
            return Optional.empty();
        }
        PasswordPolicy.validate(password);
        User admin = newAdmin(email, username, displayName, Role.SUPERADMIN);
        admin.setPasswordHash(passwordEncoder.encode(password));
        return Optional.of(userRepository.save(admin));
    }

    private User newAdmin(String email, String username, String displayName, Role role) {
        if (role == null || !ADMIN_ROLES.contains(role)) {
            throw new InvalidAdminRoleException();
        }
        if (email == null || !UserService.EMAIL_PATTERN.matcher(email.trim()).matches()) {
            throw new InvalidEmailFormatException(email);
        }
        if (username == null
                || !UserService.USERNAME_PATTERN.matcher(username.trim()).matches()) {
            throw new InvalidUsernameFormatException(username);
        }
        if (displayName == null || displayName.isBlank()) {
            throw new InvalidRegistrationFieldException("displayName");
        }

        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        emailDomainPolicy.validate(normalizedEmail);
        String handle = username.trim();
        String normalizedHandle = handle.toLowerCase(Locale.ROOT);
        // D3: nunca se promueve una cuenta existente, sea de usuario o de admin.
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new AdminAccountConflictException("Ya existe una cuenta con ese email");
        }
        if (userRepository.existsByUsernameNormalized(normalizedHandle)) {
            throw new AdminAccountConflictException("Ya existe una cuenta con ese usuario");
        }

        User admin = new User();
        admin.setEmail(normalizedEmail);
        admin.setUsername(handle);
        admin.setUsernameNormalized(normalizedHandle);
        admin.setDisplayName(displayName.trim());
        admin.setRole(role);
        admin.setStatus(AccountStatus.ACTIVE);
        // Lo da de alta un SuperAdmin (o el operador, en el bootstrap): no pasa por la verificación de email.
        admin.setEmailVerified(true);
        return admin;
    }

    private String assignTemporaryPassword(User admin) {
        String temporaryPassword = temporaryPasswordGenerator.generate();
        admin.setPasswordHash(passwordEncoder.encode(temporaryPassword));
        admin.setMustChangePassword(true);
        admin.setTemporaryPasswordExpiresAt(Instant.now().plus(TEMPORARY_PASSWORD_VALIDITY));
        return temporaryPassword;
    }

    private User requireSuperAdmin(UUID actorId) {
        return userRepository
                .findById(actorId)
                .filter(user -> user.getStatus() == AccountStatus.ACTIVE)
                .filter(user -> user.getRole() == Role.SUPERADMIN)
                .orElseThrow(
                        () -> new AdminActionForbiddenException("Solo un SuperAdmin puede gestionar administradores"));
    }
}
