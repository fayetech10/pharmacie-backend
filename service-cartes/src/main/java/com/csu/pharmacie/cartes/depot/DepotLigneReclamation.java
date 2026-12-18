package com.csu.pharmacie.cartes.depot;

import com.csu.pharmacie.entity.cartes.LigneReclamation;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DepotLigneReclamation extends JpaRepository<LigneReclamation, String> {

    List<LigneReclamation> findByReclamationIdOrderByOrdre(String reclamationId);

    List<LigneReclamation> findByReclamationIdInOrderByOrdre(Collection<String> reclamationIds);

    List<LigneReclamation> findByNumeroPieceIn(Collection<String> numeros);

    /** Signalées produites par un TSI, carte pas encore importée. */
    @Query("""
            select l from LigneReclamation l
             where l.carteId is null and l.statut = com.csu.pharmacie.entity.cartes.StatutLigneReclamation.RETROUVE_PRODUITE
            """)
    List<LigneReclamation> enAttenteDeCarte();
}
