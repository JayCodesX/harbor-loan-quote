package com.jaycodesx.mortgage.mcp.keys;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AgentApiKeyRepository extends JpaRepository<AgentApiKey, Long> {

    Optional<AgentApiKey> findByKeyPrefix(String keyPrefix);

    boolean existsByKeyPrefix(String keyPrefix);

    List<AgentApiKey> findByOwnerSubjectOrderByCreatedAtDescIdDesc(String ownerSubject);

    Optional<AgentApiKey> findByIdAndOwnerSubject(Long id, String ownerSubject);
}
