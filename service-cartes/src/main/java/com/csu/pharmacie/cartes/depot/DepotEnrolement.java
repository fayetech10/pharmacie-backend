package com.csu.pharmacie.cartes.depot;

import com.csu.pharmacie.entity.cartes.DossierEnrolement;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DepotEnrolement extends JpaRepository<DossierEnrolement, String> {

    Optional<DossierEnrolement> findByClientId(String clientId);

    List<DossierEnrolement> findByGroupeId(String groupeId);

    @Query("""
            select e from DossierEnrolement e
             where e.dateEnrolement between :du and :au and (:agentId = '' or e.agentId = :agentId)
             order by e.dateEnrolement desc, e.numero desc
            """)
    List<DossierEnrolement> surPeriode(LocalDate du, LocalDate au, String agentId);
}
