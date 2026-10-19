package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AdminAccountConflictException;
import com.udesax.identity_service.exception.AdminActionForbiddenException;
import com.udesax.identity_service.exception.AdminTargetNotFoundException;
import com.udesax.identity_service.exception.EmailDomainNotAllowedException;
import com.udesax.identity_service.exception.InvalidAdminRoleException;
import com.udesax.identity_service.exception.InvalidEmailFormatException;
import com.udesax.identity_service.exception.InvalidPasswordException;
import com.udesax.identity_service.exception.InvalidRegistrationFieldException;
import com.udesax.identity_service.exception.InvalidUsernameFormatException;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AdminAccountServiceTest {

    @Mock
    UserRepository userRepository;

    @Mock
    PasswordEncoder passwordEncoder;

    @Mock
    TemporaryPasswordGenerator temporaryPasswordGenerator;

    @Mock
    AdminAuditService adminAuditService;

    AdminAccountService service;

    @BeforeEach
    void setUp() {
        service = service("");
        lenient().when(temporaryPasswordGenerator.generate()).thenReturn("Temporal1234abcd");
        lenient().when(passwordEncoder.encode(anyString())).thenAnswer(call -> "hash:" + call.getArgument(0));
        lenient().when(userRepository.save(any(User.class))).thenAnswer(call -> call.getArgument(0));
    }

    private AdminAccountService service(String allowedDomains) {
        return new AdminAccountService(
                userRepository,
                passwordEncoder,
                temporaryPasswordGenerator,
                new AdminEmailDomainPolicy(allowedDomains),
                adminAuditService);
    }

    // --- alta (CA.1, CA.2) ---

    @Test
    void superadminCreaModeradorConContrasenaTemporalQueVenceEn24Horas() {
        User actor = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));

        TemporaryCredential created =
                service.create(actor.getId(), "Nuevo.Mod@UdeSA.edu.ar", "@nuevo_mod", "Nuevo Mod", Role.MODERATOR);

        User admin = created.admin();
        assertThat(admin.getEmail()).isEqualTo("nuevo.mod@udesa.edu.ar");
        assertThat(admin.getUsername()).isEqualTo("@nuevo_mod");
        assertThat(admin.getUsernameNormalized()).isEqualTo("@nuevo_mod");
        assertThat(admin.getRole()).isEqualTo(Role.MODERATOR);
        assertThat(admin.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(admin.isEmailVerified()).isTrue();
        assertThat(admin.isMustChangePassword()).isTrue();
        // Solo se guarda el hash: la temporal en claro viaja una vez en la respuesta.
        assertThat(admin.getPasswordHash()).isEqualTo("hash:Temporal1234abcd");
        assertThat(created.temporaryPassword()).isEqualTo("Temporal1234abcd");
        assertThat(admin.getTemporaryPasswordExpiresAt())
                .isCloseTo(Instant.now().plus(Duration.ofHours(24)), within(Duration.ofSeconds(5)));
    }

    @Test
    void superadminPuedeCrearOtroSuperadmin() {
        User actor = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));

        TemporaryCredential created =
                service.create(actor.getId(), "jefa@udesa.edu.ar", "@jefa", "Jefa", Role.SUPERADMIN);

        assertThat(created.admin().getRole()).isEqualTo(Role.SUPERADMIN);
    }

    @Test
    void moderadorNoPuedeCrearAdministradores() {
        User actor = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));

        assertThatThrownBy(() -> service.create(actor.getId(), "x@udesa.edu.ar", "@xxx", "X", Role.MODERATOR))
                .isInstanceOf(AdminActionForbiddenException.class);
        verify(userRepository, never()).save(any());
    }

    @Test
    void superadminSuspendidoNoPuedeCrearAdministradores() {
        User actor = persisted(user(Role.SUPERADMIN, AccountStatus.SUSPENDED));

        assertThatThrownBy(() -> service.create(actor.getId(), "x@udesa.edu.ar", "@xxx", "X", Role.MODERATOR))
                .isInstanceOf(AdminActionForbiddenException.class);
    }

    @Test
    void noSeCreanCuentasConRolUser() {
        User actor = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));

        assertThatThrownBy(() -> service.create(actor.getId(), "x@udesa.edu.ar", "@xxx", "X", Role.USER))
                .isInstanceOf(InvalidAdminRoleException.class);
    }

    @Test
    void emailYaRegistradoEsConflicto() {
        User actor = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));
        when(userRepository.existsByEmail("ana@udesa.edu.ar")).thenReturn(true);

        assertThatThrownBy(() -> service.create(actor.getId(), "ana@udesa.edu.ar", "@ana_mod", "Ana", Role.MODERATOR))
                .isInstanceOf(AdminAccountConflictException.class);
        verify(userRepository, never()).save(any());
    }

    @Test
    void handleYaRegistradoEsConflicto() {
        User actor = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));
        when(userRepository.existsByUsernameNormalized("@ana")).thenReturn(true);

        assertThatThrownBy(() -> service.create(actor.getId(), "otra@udesa.edu.ar", "@Ana", "Ana", Role.MODERATOR))
                .isInstanceOf(AdminAccountConflictException.class);
    }

    @Test
    void validaFormatoDeEmailYHandle() {
        User actor = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));

        assertThatThrownBy(() -> service.create(actor.getId(), "no-es-email", "@ana_mod", "Ana", Role.MODERATOR))
                .isInstanceOf(InvalidEmailFormatException.class);
        assertThatThrownBy(() -> service.create(actor.getId(), "a@udesa.edu.ar", "sin-arroba", "Ana", Role.MODERATOR))
                .isInstanceOf(InvalidUsernameFormatException.class);
        assertThatThrownBy(() -> service.create(actor.getId(), "a@udesa.edu.ar", "@ana_mod", " ", Role.MODERATOR))
                .isInstanceOf(InvalidRegistrationFieldException.class);
    }

    // --- dominio autorizado (CA.4) ---

    @Test
    void conRestriccionDefinidaRechazaDominiosNoAutorizados() {
        service = service("udesa.edu.ar");
        User actor = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));

        assertThatThrownBy(() -> service.create(actor.getId(), "ana@gmail.com", "@ana_mod", "Ana", Role.MODERATOR))
                .isInstanceOf(EmailDomainNotAllowedException.class)
                .hasMessageContaining("udesa.edu.ar");
        verify(userRepository, never()).save(any());
    }

    @Test
    void conRestriccionDefinidaAceptaElDominioSinImportarMayusculas() {
        service = service("udesa.edu.ar");
        User actor = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));

        TemporaryCredential created =
                service.create(actor.getId(), "Ana@UDESA.edu.ar", "@ana_mod", "Ana", Role.MODERATOR);

        assertThat(created.admin().getEmail()).isEqualTo("ana@udesa.edu.ar");
    }

    // --- regenerar (CA.3) ---

    @Test
    void regenerarRenuevaContrasenaYVencimientoYDesbloquea() {
        User actor = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));
        User pending = lockable(user(Role.MODERATOR, AccountStatus.ACTIVE));
        pending.setMustChangePassword(true);
        pending.setTemporaryPasswordExpiresAt(Instant.now().minus(Duration.ofHours(1)));
        pending.setAdminFailedLoginAttempts(2);
        pending.setAdminLockedUntil(Instant.now().plus(Duration.ofMinutes(10)));
        when(temporaryPasswordGenerator.generate()).thenReturn("Otra5678temporal");

        TemporaryCredential renewed = service.regenerate(actor.getId(), pending.getId());

        assertThat(renewed.temporaryPassword()).isEqualTo("Otra5678temporal");
        assertThat(pending.getPasswordHash()).isEqualTo("hash:Otra5678temporal");
        assertThat(pending.getTemporaryPasswordExpiresAt())
                .isCloseTo(Instant.now().plus(Duration.ofHours(24)), within(Duration.ofSeconds(5)));
        assertThat(pending.getAdminFailedLoginAttempts()).isZero();
        assertThat(pending.getAdminLockedUntil()).isNull();
    }

    @Test
    void noSeRegeneraLaContrasenaDeUnAdminQueYaLaCambio() {
        User actor = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));
        User active = lockable(user(Role.MODERATOR, AccountStatus.ACTIVE));

        assertThatThrownBy(() -> service.regenerate(actor.getId(), active.getId()))
                .isInstanceOf(AdminAccountConflictException.class);
        assertThat(active.getPasswordHash()).isEqualTo("hash");
    }

    @Test
    void regenerarSobreUnUsuarioComunEsNoEncontrado() {
        User actor = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));
        User regular = lockable(user(Role.USER, AccountStatus.ACTIVE));
        regular.setMustChangePassword(true);

        assertThatThrownBy(() -> service.regenerate(actor.getId(), regular.getId()))
                .isInstanceOf(AdminTargetNotFoundException.class);
    }

    @Test
    void moderadorNoPuedeRegenerar() {
        User actor = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));

        assertThatThrownBy(() -> service.regenerate(actor.getId(), UUID.randomUUID()))
                .isInstanceOf(AdminActionForbiddenException.class);
    }

    // --- listado ---

    @Test
    void listarDevuelveLosAdministradoresNoEliminados() {
        User actor = persisted(user(Role.SUPERADMIN, AccountStatus.ACTIVE));
        User mod = user(Role.MODERATOR, AccountStatus.ACTIVE);
        when(userRepository.findAdministrators(List.of(Role.MODERATOR, Role.SUPERADMIN), AccountStatus.DELETED))
                .thenReturn(List.of(actor, mod));

        assertThat(service.list(actor.getId())).containsExactly(actor, mod);
    }

    @Test
    void moderadorNoPuedeListar() {
        User actor = persisted(user(Role.MODERATOR, AccountStatus.ACTIVE));

        assertThatThrownBy(() -> service.list(actor.getId())).isInstanceOf(AdminActionForbiddenException.class);
    }

    // --- bootstrap del primer SUPERADMIN (#66) ---

    @Test
    void bootstrapCreaElPrimerSuperadminConLaContrasenaConfigurada() {
        Optional<User> created =
                service.bootstrapSuperAdmin("Root@UdeSA.edu.ar", "@root_admin", "Root Admin", "Bootstrap123");

        assertThat(created).isPresent();
        User admin = created.get();
        assertThat(admin.getEmail()).isEqualTo("root@udesa.edu.ar");
        assertThat(admin.getUsername()).isEqualTo("@root_admin");
        assertThat(admin.getUsernameNormalized()).isEqualTo("@root_admin");
        assertThat(admin.getDisplayName()).isEqualTo("Root Admin");
        assertThat(admin.getRole()).isEqualTo(Role.SUPERADMIN);
        assertThat(admin.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(admin.isEmailVerified()).isTrue();
        assertThat(admin.getPasswordHash()).isEqualTo("hash:Bootstrap123");
        // La contraseña la eligió el operador: no es temporal ni vence (no hay otro SuperAdmin que la regenere).
        assertThat(admin.isMustChangePassword()).isFalse();
        assertThat(admin.getTemporaryPasswordExpiresAt()).isNull();
        verify(userRepository).save(admin);
    }

    @Test
    void bootstrapNoHaceNadaSiYaExisteUnSuperadmin() {
        when(userRepository.existsByRoleAndStatusNot(Role.SUPERADMIN, AccountStatus.DELETED))
                .thenReturn(true);

        Optional<User> created =
                service.bootstrapSuperAdmin("root@udesa.edu.ar", "@root_admin", "Root Admin", "Bootstrap123");

        assertThat(created).isEmpty();
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void bootstrapNoPromueveUnaCuentaExistente() {
        when(userRepository.existsByEmail("root@udesa.edu.ar")).thenReturn(true);

        assertThatThrownBy(() ->
                        service.bootstrapSuperAdmin("root@udesa.edu.ar", "@root_admin", "Root Admin", "Bootstrap123"))
                .isInstanceOf(AdminAccountConflictException.class);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void bootstrapExigeLaPoliticaDeContrasenas() {
        assertThatThrownBy(() -> service.bootstrapSuperAdmin("root@udesa.edu.ar", "@root_admin", "Root Admin", "corta"))
                .isInstanceOf(InvalidPasswordException.class);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void bootstrapRespetaLaRestriccionDeDominios() {
        AdminAccountService restricted = service("udesa.edu.ar");

        assertThatThrownBy(() ->
                        restricted.bootstrapSuperAdmin("root@gmail.com", "@root_admin", "Root Admin", "Bootstrap123"))
                .isInstanceOf(EmailDomainNotAllowedException.class);
        verify(userRepository, never()).save(any(User.class));
    }

    private User user(Role role, AccountStatus status) {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail(UUID.randomUUID() + "@udesa.edu.ar");
        user.setUsername("@u");
        user.setUsernameNormalized("@u");
        user.setPasswordHash("hash");
        user.setRole(role);
        user.setStatus(status);
        return user;
    }

    private User persisted(User user) {
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        return user;
    }

    private User lockable(User user) {
        when(userRepository.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));
        return user;
    }
}
