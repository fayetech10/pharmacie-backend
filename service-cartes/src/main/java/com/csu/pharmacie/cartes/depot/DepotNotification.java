package com.csu.pharmacie.cartes.depot;

import com.csu.pharmacie.entity.cartes.NotificationCarte;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface DepotNotification extends JpaRepository<NotificationCarte, String> {

    List<NotificationCarte> findByUtilisateurIdOrderByDateDesc(String utilisateurId, Pageable page);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("delete from NotificationCarte n where n.utilisateurId = :utilisateurId")
    int supprimerPour(String utilisateurId);

    long countByUtilisateurIdAndLueFalse(String utilisateurId);

    @Modifying
    @Query("update NotificationCarte n set n.lue = true where n.utilisateurId = :utilisateurId and n.lue = false")
    int toutMarquerLu(String utilisateurId);
}
