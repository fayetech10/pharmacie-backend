package com.csu.pharmacie.cartes.depot;

import com.csu.pharmacie.entity.cartes.ReclamationCarte;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DepotReclamation extends JpaRepository<ReclamationCarte, String> {

    Optional<ReclamationCarte> findByClientId(String clientId);

    List<ReclamationCarte> findAllByOrderByDateCreationDesc();

    List<ReclamationCarte> findByAgentIdOrderByDateCreationDesc(String agentId);

    List<ReclamationCarte> findByTsiIdOrderByDateCreationDesc(String tsiId);

    @Query("select r from ReclamationCarte r where r.tsiId = :tsiId and r.statut not in (com.csu.pharmacie.entity.cartes.StatutReclamation.TRAITEE, com.csu.pharmacie.entity.cartes.StatutReclamation.REJETEE) order by r.dateCreation")
    List<ReclamationCarte> ouvertesDe(String tsiId);

    @Query("select r from ReclamationCarte r where r.statut = com.csu.pharmacie.entity.cartes.StatutReclamation.NON_AFFECTEE order by r.dateCreation")
    List<ReclamationCarte> nonAffectees();

    @Query("select r from ReclamationCarte r where r.statut not in (com.csu.pharmacie.entity.cartes.StatutReclamation.TRAITEE, com.csu.pharmacie.entity.cartes.StatutReclamation.REJETEE) order by r.dateCreation")
    List<ReclamationCarte> ouvertes();

    /** [tsiId, statut, nombre]. */
    @Query("select r.tsiId, r.statut, count(r) from ReclamationCarte r where r.tsiId is not null group by r.tsiId, r.statut")
    List<Object[]> chargeParTsi();

    /** [agentId, statut, nombre]. */
    @Query("select r.agentId, r.statut, count(r) from ReclamationCarte r group by r.agentId, r.statut")
    List<Object[]> compterParAgent();
}
