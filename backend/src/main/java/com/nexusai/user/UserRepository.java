package com.nexusai.user;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/** Emails are stored lower-cased, so plain equality is enough and uses the index. */
public interface UserRepository extends JpaRepository<User, UUID> {

    boolean existsByEmail(String email);

    @EntityGraph(attributePaths = "role")
    Optional<User> findByEmail(String email);

    @EntityGraph(attributePaths = "role")
    Optional<User> findWithRoleById(UUID id);

    /** The entity graph joins roles in one query. Without it, listing users risks N+1. */
    @Override
    @EntityGraph(attributePaths = "role")
    Page<User> findAll(Pageable pageable);
}
