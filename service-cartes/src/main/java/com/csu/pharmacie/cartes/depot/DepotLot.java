package com.csu.pharmacie.cartes.depot;

import com.csu.pharmacie.entity.cartes.LotImport;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DepotLot extends JpaRepository<LotImport, String> {

    List<LotImport> findAllByOrderByDateImportDesc();

    List<LotImport> findByStatutReceptionIsNotNullOrderByDateImportDesc();

    long countByStatutReception(com.csu.pharmacie.entity.cartes.StatutReceptionLot statut);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select l from LotImport l where l.id = :id")
    java.util.Optional<LotImport> verrouiller(String id);
}
