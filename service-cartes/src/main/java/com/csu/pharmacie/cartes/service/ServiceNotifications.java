package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.config.Session;
import com.csu.pharmacie.cartes.depot.DepotCompte;
import com.csu.pharmacie.cartes.depot.DepotNotification;
import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.User;
import com.csu.pharmacie.entity.cartes.NotificationCarte;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ServiceNotifications {

    private final DepotNotification depot;
    private final DepotCompte comptes;

    public record Boite(long nonLues, List<NotificationCarte> messages) {
    }

    public void envoyer(String utilisateurId, String message, String lien) {
        if (utilisateurId != null) {
            depot.save(NotificationCarte.builder().utilisateurId(utilisateurId).date(LocalDateTime.now())
                    .message(message).lien(lien).build());
        }
    }

    public void envoyerAuxRoles(String message, String lien, Role... roles) {
        comptes.findByRoleIn(List.of(roles)).stream().filter(User::isActif)
                .forEach(u -> envoyer(u.getId(), message, lien));
    }

    /** Enregistrée même si l'opération en cours échoue : c'est justement l'échec qu'elle signale. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alerterAdministrateurs(String message, String lien) {
        envoyerAuxRoles(message, lien, Role.ADMIN);
    }

    public Boite mesMessages() {
        String moi = Session.courante().id();
        return new Boite(depot.countByUtilisateurIdAndLueFalse(moi),
                depot.findByUtilisateurIdOrderByDateDesc(moi, PageRequest.of(0, 50)));
    }

    @Transactional
    public void toutLire() {
        depot.toutMarquerLu(Session.courante().id());
    }
}
