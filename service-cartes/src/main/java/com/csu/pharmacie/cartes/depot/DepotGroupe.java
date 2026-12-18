package com.csu.pharmacie.cartes.depot;

import com.csu.pharmacie.entity.cartes.GroupeEnrolement;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DepotGroupe extends JpaRepository<GroupeEnrolement, String> {

    Optional<GroupeEnrolement> findByClientId(String clientId);

    List<GroupeEnrolement> findByAgentIdOrderByDateDesc(String agentId);
}
