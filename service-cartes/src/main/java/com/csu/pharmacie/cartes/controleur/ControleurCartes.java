package com.csu.pharmacie.cartes.controleur;

import com.csu.pharmacie.cartes.config.Acces;
import com.csu.pharmacie.cartes.dto.CarteResume;
import com.csu.pharmacie.cartes.service.RechercheCartes;
import com.csu.pharmacie.cartes.service.ServiceCartes;
import com.csu.pharmacie.cartes.service.ServiceGroupes;
import com.csu.pharmacie.entity.cartes.StatutCarte;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static com.csu.pharmacie.entity.Role.ADMIN;
import static com.csu.pharmacie.entity.Role.CARTES_AGENT;
import static com.csu.pharmacie.entity.Role.CARTES_DISTRIBUTION;
import static com.csu.pharmacie.entity.Role.CARTES_SUPERVISEUR;
import static com.csu.pharmacie.entity.Role.CARTES_TSI;

/** Distribution, cartes des agents et recherche. */
@RestController
@RequestMapping("/api/suivi-cartes")
@RequiredArgsConstructor
public class ControleurCartes {

    private final ServiceCartes cartes;
    private final ServiceGroupes groupes;

    public record Selection(List<String> ids, ServiceCartes.Responsable responsable, String observation) {
    }

    public record Nombre(int nombre) {
    }

    // ── distribution ──

    @GetMapping("/cartes")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION})
    public ServiceCartes.ListeCartes lister(
            @RequestParam(value = "source", required = false) String source,
            @RequestParam(value = "statut", required = false) StatutCarte statut,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "champDate", required = false) RechercheCartes.ChampDate champDate,
            @RequestParam(value = "du", required = false) LocalDate du,
            @RequestParam(value = "au", required = false) LocalDate au,
            @RequestParam(value = "adresse", required = false) String adresse,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "taille", defaultValue = "50") int taille) {
        return cartes.lister(new RechercheCartes.Filtre(source, statut, q, champDate, du, au, adresse), page, taille);
    }

    /** Toutes les cartes du filtre, pour « Tout cocher » au-delà de la page affichée. */
    @GetMapping("/cartes/identifiants")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION})
    public List<String> identifiants(
            @RequestParam(value = "source", required = false) String source,
            @RequestParam(value = "statut", required = false) StatutCarte statut,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "champDate", required = false) RechercheCartes.ChampDate champDate,
            @RequestParam(value = "du", required = false) LocalDate du,
            @RequestParam(value = "au", required = false) LocalDate au,
            @RequestParam(value = "adresse", required = false) String adresse) {
        return cartes.identifiants(new RechercheCartes.Filtre(source, statut, q, champDate, du, au, adresse));
    }

    @GetMapping("/cartes/export")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION})
    public ResponseEntity<byte[]> exporter(
            @RequestParam(value = "source", required = false) String source,
            @RequestParam(value = "statut", required = false) StatutCarte statut,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "champDate", required = false) RechercheCartes.ChampDate champDate,
            @RequestParam(value = "du", required = false) LocalDate du,
            @RequestParam(value = "au", required = false) LocalDate au,
            @RequestParam(value = "adresse", required = false) String adresse) {
        return Telechargement.excel("cartes", cartes.exporter(new RechercheCartes.Filtre(source, statut, q, champDate, du, au, adresse)));
    }

    @GetMapping("/cartes/sources")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION})
    public List<ServiceCartes.Source> sources() {
        return cartes.sources();
    }

    @GetMapping("/groupes")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT, CARTES_TSI})
    public List<ServiceGroupes.Groupe> groupes(@RequestParam("type") ServiceGroupes.Type type,
                                               @RequestParam(value = "ecart", defaultValue = "2") int ecart) {
        return groupes.proposer(type, Math.max(0, Math.min(7, ecart)));
    }

    @PostMapping("/cartes/par-identifiants")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT, CARTES_TSI})
    public List<CarteResume> parIdentifiants(@RequestBody List<String> ids) {
        return cartes.parIdentifiants(ids);
    }

    @PostMapping("/cartes/remise-agent")
    @Acces({ADMIN, CARTES_DISTRIBUTION})
    public Nombre remettreAgent(@RequestBody Selection s) {
        return new Nombre(cartes.remettreAgent(s.ids()));
    }

    @PostMapping("/cartes/annulation-remise")
    @Acces({ADMIN, CARTES_DISTRIBUTION})
    public Nombre annuler(@RequestBody Selection s) {
        return new Nombre(cartes.annulerRemiseAgent(s.ids()));
    }

    @PostMapping("/cartes/remise-directe")
    @Acces({ADMIN, CARTES_DISTRIBUTION})
    public Nombre remiseDirecte(@RequestBody Selection s) {
        return new Nombre(cartes.remiseDirecte(s.ids(), s.responsable(), s.observation()));
    }

    @PostMapping("/cartes/desattribution")
    @Acces({ADMIN, CARTES_DISTRIBUTION})
    public Nombre desattribuer(@RequestBody Selection s) {
        return new Nombre(cartes.desattribuer(s.ids()));
    }

    // ── agent et TSI ──

    @GetMapping("/mes-cartes")
    @Acces({CARTES_AGENT, CARTES_TSI})
    public ServiceCartes.ListeCartes mesCartes(
            @RequestParam(value = "source", required = false) String source,
            @RequestParam(value = "statut", required = false) StatutCarte statut,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "champDate", required = false) RechercheCartes.ChampDate champDate,
            @RequestParam(value = "du", required = false) LocalDate du,
            @RequestParam(value = "au", required = false) LocalDate au,
            @RequestParam(value = "adresse", required = false) String adresse,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "taille", defaultValue = "50") int taille) {
        return cartes.lister(cartes.restreindreAMoi(new RechercheCartes.Filtre(source, statut, q, champDate, du, au, adresse)), page, taille);
    }

    @GetMapping("/mes-cartes/identifiants")
    @Acces({CARTES_AGENT, CARTES_TSI})
    public List<String> mesIdentifiants(
            @RequestParam(value = "source", required = false) String source,
            @RequestParam(value = "statut", required = false) StatutCarte statut,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "champDate", required = false) RechercheCartes.ChampDate champDate,
            @RequestParam(value = "du", required = false) LocalDate du,
            @RequestParam(value = "au", required = false) LocalDate au,
            @RequestParam(value = "adresse", required = false) String adresse) {
        return cartes.identifiants(cartes.restreindreAMoi(new RechercheCartes.Filtre(source, statut, q, champDate, du, au, adresse)));
    }

    @GetMapping("/mes-cartes/export")
    @Acces({CARTES_AGENT, CARTES_TSI})
    public ResponseEntity<byte[]> exporterMesCartes(
            @RequestParam(value = "source", required = false) String source,
            @RequestParam(value = "statut", required = false) StatutCarte statut,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "champDate", required = false) RechercheCartes.ChampDate champDate,
            @RequestParam(value = "du", required = false) LocalDate du,
            @RequestParam(value = "au", required = false) LocalDate au,
            @RequestParam(value = "adresse", required = false) String adresse) {
        return Telechargement.excel("mes-cartes", cartes.exporter(cartes.restreindreAMoi(new RechercheCartes.Filtre(source, statut, q, champDate, du, au, adresse))));
    }

    @GetMapping("/inconnues")
    @Acces({CARTES_AGENT, CARTES_TSI})
    public ServiceCartes.ListeCartes inconnues(@RequestParam(value = "q", required = false) String q,
                                               @RequestParam(value = "adresse", required = false) String adresse,
                                               @RequestParam(value = "page", defaultValue = "0") int page,
                                               @RequestParam(value = "taille", defaultValue = "50") int taille) {
        return cartes.lister(new RechercheCartes.Filtre("inconnu-libre", StatutCarte.PRODUITE, q, null, null, null, adresse), page, taille);
    }

    @PostMapping("/cartes/{id}/attribution")
    @Acces({CARTES_AGENT, CARTES_TSI})
    public CarteResume sAttribuer(@PathVariable("id") String id) {
        return cartes.sAttribuer(id);
    }

    @PostMapping("/cartes/remise-beneficiaire")
    @Acces({CARTES_AGENT, CARTES_TSI})
    public Nombre remettreBeneficiaire(@RequestBody Selection s) {
        return new Nombre(cartes.remettreBeneficiaire(s.ids(), s.responsable(), s.observation()));
    }

    @GetMapping("/mes-groupes")
    @Acces({CARTES_AGENT, CARTES_TSI})
    public List<ServiceCartes.MonGroupe> mesGroupes() {
        return cartes.mesGroupes();
    }

    // ── tous ──

    @GetMapping("/cartes/recherche")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT, CARTES_TSI})
    public List<CarteResume> rechercher(@RequestParam("q") String q) {
        return cartes.rechercher(q);
    }

    @GetMapping("/cartes/{id}")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT, CARTES_TSI})
    public ServiceCartes.Fiche fiche(@PathVariable("id") String id) {
        return cartes.fiche(id);
    }
}
