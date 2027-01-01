package com.jaycodesx.mortgage.mcp.keys;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AgentApiKeyEventRepository extends JpaRepository<AgentApiKeyEvent, Long> {

    List<AgentApiKeyEvent> findByKeyIdOrderByOccurredAtAscIdAsc(Long keyId);
}
