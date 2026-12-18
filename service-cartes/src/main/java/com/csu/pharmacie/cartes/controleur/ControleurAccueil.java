package com.csu.pharmacie.cartes.controleur;

import com.csu.pharmacie.cartes.config.Acces;
import com.csu.pharmacie.cartes.config.Session;
import com.csu.pharmacie.cartes.service.Referentiel;
import com.csu.pharmacie.cartes.service.ServiceComptes;
import com.csu.pharmacie.cartes.service.ServiceFichiers;
import com.csu.pharmacie.cartes.service.ServiceNotifications;
import com.csu.pharmacie.cartes.service.ServiceParametres;
import com.csu.pharmacie.cartes.service.ServiceTableauDeBord;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import static com.csu.pharmacie.entity.Role.ADMIN;
import static com.csu.pharmacie.entity.Role.CARTES_AGENT;
import static com.csu.pharmacie.entity.Role.CARTES_DISTRIBUTION;
import static com.csu.pharmacie.entity.Role.CARTES_SUPERVISEUR;
import static com.csu.pharmacie.entity.Role.CARTES_TSI;

/** Profil connecté, tableau de bord, notifications et photos. */
@RestController
@RequestMapping("/api/suivi-cartes")
@RequiredArgsConstructor
public class ControleurAccueil {

    private final ServiceComptes comptes;
    private final ServiceParametres parametres;
    private final ServiceTableauDeBord tableau;
    private final ServiceNotifications notifications;
    private final ServiceFichiers fichiers;
    private final Referentiel referentiel;

    /** Ce dont l'application a besoin au démarrage, une seule fois. */
    public record Demarrage(ServiceComptes.Compte compte, Map<String, Map<String, List<String>>> regions, boolean saisieManuelle) {
    }

    @GetMapping("/moi")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT, CARTES_TSI})
    public Demarrage moi() {
        return new Demarrage(comptes.parId(Session.courante().id()), referentiel.regions(), parametres.saisieManuelleAutorisee());
    }

    @GetMapping("/tableau-de-bord")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT, CARTES_TSI})
    public ServiceTableauDeBord.Tableau tableau() {
        return tableau.composer();
    }

    @GetMapping("/notifications")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT, CARTES_TSI})
    public ServiceNotifications.Boite notifications() {
        return notifications.mesMessages();
    }

    @PostMapping("/notifications/lues")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT, CARTES_TSI})
    public void toutLire() {
        notifications.toutLire();
    }

    /** {@code id} (UUID choisi par l'appareil) rend l'envoi rejouable après une coupure. */
    @PostMapping("/fichiers")
    @Acces(CARTES_AGENT)
    public Map<String, String> envoyer(@RequestParam("fichier") MultipartFile fichier,
                                       @RequestParam(value = "id", required = false) String id) throws IOException {
        return Map.of("id", fichiers.enregistrer(id, fichier.getBytes()));
    }

    @GetMapping("/fichiers/{id}")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT, CARTES_TSI})
    public ResponseEntity<byte[]> fichier(@PathVariable("id") String id) {
        ServiceFichiers.Contenu contenu = fichiers.lire(id);
        return ResponseEntity.ok().header("Content-Type", contenu.typeMime())
                .header("X-Content-Type-Options", "nosniff")
                .header("Cache-Control", "private, max-age=3600").body(contenu.octets());
    }
}
