package com.agis.common.repo;

import com.agis.common.entity.ConnectionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ConnectionRepository extends JpaRepository<ConnectionEntity, UUID> {

    Optional<ConnectionEntity> findByName(String name);

    boolean existsByName(String name);
}
