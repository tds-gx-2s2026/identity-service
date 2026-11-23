package com.udesax.identity_service.repository;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    boolean existsByRoleAndStatusNot(Role role, AccountStatus status);

    boolean existsByUsernameNormalized(String usernameNormalized);

    boolean existsByUsernameNormalizedAndIdNot(String usernameNormalized, UUID id);

    Optional<User> findByUsernameNormalized(String usernameNormalized);

    /** Resolución de menciones (udesa-x#108): una sola consulta para todo el lote. */
    List<User> findAllByUsernameNormalizedInAndStatus(Collection<String> usernamesNormalized, AccountStatus status);

    Optional<User> findByPasswordResetToken(String passwordResetToken);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from User user where user.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from User user where user.passwordResetToken = :token")
    Optional<User> findByPasswordResetTokenForUpdate(@Param("token") String token);

    /** Cuentas administrativas para el panel de #50, sin las eliminadas. */
    @Query("""
            SELECT u FROM User u
            WHERE u.role IN :roles AND u.status <> :excludedStatus
            ORDER BY u.email
            """)
    List<User> findAdministrators(
            @Param("roles") List<Role> roles, @Param("excludedStatus") AccountStatus excludedStatus);

    /**
     * Búsqueda de usuarios ACTIVE por handle o display name, parcial y
     * case-insensitive, rankeada (exact handle -> prefix handle -> prefix name
     * -> contains) y paginada por offset. Los patrones LIKE llegan ya escapados
     * (ESCAPE '\'); `exactHandle` es igualdad exacta.
     *
     * <p>`blockedIds` excluye los bloqueos del viewer antes del LIMIT, para que
     * la página siga devolviendo 20 resultados tras el filtrado. Nunca puede
     * llegar vacía: SQL no admite NOT IN (), así que el llamante agrega un UUID
     * centinela que no puede pertenecer a ningún usuario.
     */
    @Query(value = """
                    SELECT u.* FROM users u
                    WHERE u.status = 'ACTIVE'
                      AND u.id NOT IN (:blockedIds)
                      AND ( u.username_normalized LIKE :contains ESCAPE '\\'
                            OR LOWER(u.display_name) LIKE :contains ESCAPE '\\' )
                    ORDER BY
                      CASE
                        WHEN u.username_normalized = :exactHandle THEN 0
                        WHEN u.username_normalized LIKE :prefixHandle ESCAPE '\\' THEN 1
                        WHEN LOWER(u.display_name) LIKE :prefixName ESCAPE '\\' THEN 2
                        ELSE 3
                      END,
                      u.username_normalized ASC
                    LIMIT :limit OFFSET :offset
                    """, nativeQuery = true)
    List<User> searchActive(
            @Param("contains") String contains,
            @Param("exactHandle") String exactHandle,
            @Param("prefixHandle") String prefixHandle,
            @Param("prefixName") String prefixName,
            @Param("blockedIds") List<UUID> blockedIds,
            @Param("limit") int limit,
            @Param("offset") int offset);

    /**
     * Exportación CSV del Backoffice (#169): usuarios en los estados pedidos cuyo
     * email o handle contiene el patrón, en orden de registro. El patrón llega ya
     * escapado (ESCAPE '\') y en minúsculas; "%" no filtra.
     */
    @Query("""
            SELECT u FROM User u
            WHERE u.status IN :statuses
              AND ( LOWER(u.email) LIKE :pattern ESCAPE '\\'
                    OR u.usernameNormalized LIKE :pattern ESCAPE '\\' )
            ORDER BY u.createdAt ASC, u.id ASC
            """)
    List<User> findForAdminExport(
            @Param("statuses") Collection<AccountStatus> statuses, @Param("pattern") String pattern);

    /**
     * Buscador del Backoffice (#53/#160): cuentas en cualquier estado salvo
     * `excludedStatus` cuyo email o handle contiene el patron, paginadas. El
     * patron llega ya escapado (ESCAPE '\') y en minusculas; "%" no filtra.
     * El orden lo define el Pageable.
     */
    @Query(value = """
                    SELECT u FROM User u
                    WHERE u.status <> :excludedStatus
                      AND ( LOWER(u.email) LIKE :pattern ESCAPE '\\'
                            OR u.usernameNormalized LIKE :pattern ESCAPE '\\' )
                    """, countQuery = """
                    SELECT COUNT(u) FROM User u
                    WHERE u.status <> :excludedStatus
                      AND ( LOWER(u.email) LIKE :pattern ESCAPE '\\'
                            OR u.usernameNormalized LIKE :pattern ESCAPE '\\' )
                    """)
    Page<User> searchForAdmin(
            @Param("excludedStatus") AccountStatus excludedStatus, @Param("pattern") String pattern, Pageable pageable);

    /**
     * Find users with incomplete deletion propagation.
     * Selects users with status = DELETED and at least one destination (social, post or messaging) not yet
     * propagated.
     * Used by the reconciliation sweep to identify and retry failed propagations.
     */
    @Query("""
            SELECT u FROM User u
            WHERE u.status = :status
              AND (u.socialPropagatedAt IS NULL OR u.postPropagatedAt IS NULL OR u.messagingPropagatedAt IS NULL)
            """)
    List<User> findByStatusAndPropagationIncomplete(@Param("status") AccountStatus status);

    @Query("""
            SELECT u.id FROM User u
            WHERE u.status = :status
              AND u.isPrivate = false
              AND u.pendingFollowsSyncRequestedAt IS NOT NULL
            """)
    List<UUID> findIdsWithPendingFollowsSync(@Param("status") AccountStatus status);

    @Modifying
    @Query("""
            UPDATE User u SET u.pendingFollowsSyncRequestedAt = NULL
            WHERE u.id = :id AND u.pendingFollowsSyncRequestedAt = :requestedAt
            """)
    int clearPendingFollowsSync(@Param("id") UUID id, @Param("requestedAt") Instant requestedAt);
}
