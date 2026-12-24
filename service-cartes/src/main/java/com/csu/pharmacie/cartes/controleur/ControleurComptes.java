package com.csu.pharmacie.cartes.controleur;

import com.csu.pharmacie.cartes.config.Acces;
import com.csu.pharmacie.cartes.service.CreationComptesEnSerie;
import com.csu.pharmacie.cartes.service.ServiceComptes;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import static com.csu.pharmacie.entity.Role.ADMIN;
import static com.csu.pharmacie.entity.Role.CARTES_DISTRIBUTION;
import static com.csu.pharmacie.entity.Role.CARTES_SUPERVISEUR;
import static com.csu.pharmacie.entity.Role.CARTES_TSI;

/** Comptes du suivi des cartes (ADMIN) et disponibilité des TSI. */
@RestController
@RequestMapping("/api/suivi-cartes")
@RequiredArgsConstructor
public class ControleurComptes {

    private final ServiceComptes comptes;
    private final CreationComptesEnSerie serie;

    /** Ce qu'un filtre ou un choix de TSI a besoin de connaître d'un collègue. */
    public record Collegue(String id, String nom, boolean disponible) {
    }

    @GetMapping("/utilisateurs")
    @Acces({ADMIN, CARTES_SUPERVISEUR})
    public List<ServiceComptes.Compte> lister() {
        return comptes.lister();
    }

    @PostMapping("/utilisateurs")
    @Acces(ADMIN)
    public ServiceComptes.Creation creer(@RequestBody ServiceComptes.Demande demande) {
        return comptes.creer(demande);
    }

    @PutMapping("/utilisateurs/{id}")
    @Acces(ADMIN)
    public ServiceComptes.Compte modifier(@PathVariable("id") String id, @RequestBody ServiceComptes.Demande demande) {
        return comptes.modifier(id, demande);
    }

    @PostMapping("/utilisateurs/{id}/reinitialisation")
    @Acces(ADMIN)
    public Map<String, String> reinitialiser(@PathVariable("id") String id) {
        return Map.of("motDePasse", comptes.reinitialiserMotDePasse(id));
    }

    @DeleteMapping("/utilisateurs/{id}")
    @Acces(ADMIN)
    public void supprimer(@PathVariable("id") String id) {
        comptes.supprimer(id);
    }

    /** Identifiants de tous les comptes, ou d'un rôle ({@code role=CARTES_AGENT}…). */
    @GetMapping("/utilisateurs/identifiants")
    @Acces(ADMIN)
    public ResponseEntity<byte[]> identifiants(@RequestParam(value = "role", required = false) com.csu.pharmacie.entity.Role role) {
        return Telechargement.excel("identifiants" + (role == null ? "" : "-" + ServiceComptes.libelleRole(role).toLowerCase()),
                comptes.exporterIdentifiants(role));
    }

    @GetMapping("/utilisateurs/suggestions")
    @Acces(ADMIN)
    public List<ServiceComptes.Suggestion> suggestions() {
        return comptes.suggestions();
    }

    /** Lit le fichier sans rien créer : l'aperçu est corrigé à l'écran avant {@link #creerEnSerie}. */
    @PostMapping("/utilisateurs/lecture")
    @Acces(ADMIN)
    public List<ServiceComptes.Demande> lire(@RequestParam("fichier") MultipartFile fichier) throws IOException {
        return serie.lire(fichier.getInputStream());
    }

    @PostMapping("/utilisateurs/serie")
    @Acces(ADMIN)
    public ServiceComptes.CreationSerie creerEnSerie(@RequestBody List<ServiceComptes.Demande> demandes) {
        return serie.creer(demandes);
    }

    @GetMapping("/utilisateurs/modele")
    @Acces(ADMIN)
    public ResponseEntity<byte[]> modele() {
        return Telechargement.excel("modele-utilisateurs", serie.modele());
    }

    @GetMapping("/agents")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION})
    public List<Collegue> agents() {
        return comptes.deTerrain().stream().map(c -> new Collegue(c.id(), c.nomComplet(), c.actif())).toList();
    }

    @GetMapping("/tsi")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_TSI})
    public List<Collegue> tsi() {
        return comptes.tsi().stream().filter(ServiceComptes.Compte::actif)
                .map(c -> new Collegue(c.id(), c.nomComplet(), !c.indisponible())).toList();
    }

    @PostMapping("/tsi/disponibilite")
    @Acces(CARTES_TSI)
    public ServiceComptes.Compte disponibilite(@RequestParam("indisponible") boolean indisponible) {
        return comptes.changerDisponibilite(indisponible);
    }
}
