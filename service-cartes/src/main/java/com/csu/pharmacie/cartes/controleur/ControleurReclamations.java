package com.csu.pharmacie.cartes.controleur;

import com.csu.pharmacie.cartes.config.Acces;
import com.csu.pharmacie.cartes.service.Adherent;
import com.csu.pharmacie.cartes.service.ServiceAdherents;
import com.csu.pharmacie.cartes.service.ServiceReclamations;
import com.csu.pharmacie.entity.cartes.ReclamationCarte;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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
import static com.csu.pharmacie.entity.Role.CARTES_SUPERVISEUR;
import static com.csu.pharmacie.entity.Role.CARTES_TSI;

/** Réclamations : envoi par les agents, traitement par les TSI. */
@RestController
@RequestMapping("/api/suivi-cartes")
@RequiredArgsConstructor
public class ControleurReclamations {

    private final ServiceReclamations reclamations;
    private final ServiceAdherents adherents;

    public record Transfert(List<String> ids, String tsiId) {
    }

    @PostMapping("/reclamations")
    @Acces(CARTES_AGENT)
    public ReclamationCarte creer(@RequestBody ServiceReclamations.Demande demande) {
        return reclamations.creer(demande);
    }

    @GetMapping("/reclamations")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_AGENT, CARTES_TSI})
    public List<ServiceReclamations.Dossier> lister() {
        return reclamations.lister();
    }

    @GetMapping("/reclamations/{id}")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_AGENT, CARTES_TSI})
    public ServiceReclamations.Detail detail(@PathVariable("id") String id) {
        return reclamations.detail(id);
    }

    @PostMapping("/reclamations/{id}/traitement")
    @Acces({ADMIN, CARTES_TSI})
    public ServiceReclamations.Detail traiter(@PathVariable("id") String id, @RequestBody List<ServiceReclamations.Decision> decisions) {
        return reclamations.traiter(id, decisions);
    }

    public record Rejet(String motif) {
    }

    /** Rejet pour informations non conformes ; le motif est transmis à l'agent. */
    @PostMapping("/reclamations/{id}/rejet")
    @Acces({ADMIN, CARTES_TSI})
    public ServiceReclamations.Detail rejeter(@PathVariable("id") String id, @RequestBody Rejet rejet) {
        return reclamations.rejeter(id, rejet == null ? null : rejet.motif());
    }

    @org.springframework.web.bind.annotation.DeleteMapping("/reclamations/{id}/rejet")
    @Acces({ADMIN, CARTES_TSI})
    public ServiceReclamations.Detail annulerRejet(@PathVariable("id") String id) {
        return reclamations.annulerRejet(id);
    }

    @PostMapping("/reclamations/pieces")
    @Acces({ADMIN, CARTES_AGENT, CARTES_TSI})
    public List<ServiceReclamations.Doublon> verifierPieces(@RequestBody List<String> numeros) {
        return reclamations.verifierPieces(numeros);
    }

    /** Vers un TSI précis, ou réparties équitablement si {@code tsiId} est absent. */
    @PostMapping("/reclamations/transfert")
    @Acces({ADMIN, CARTES_TSI})
    public Map<String, Integer> transferer(@RequestBody Transfert t) {
        return Map.of("nombre", reclamations.transferer(t.ids(), t.tsiId()));
    }

    @PostMapping("/reclamations/redistribution")
    @Acces(ADMIN)
    public Map<String, Integer> redistribuer() {
        return Map.of("nombre", reclamations.redistribuer());
    }

    @GetMapping("/reclamations/export")
    @Acces({ADMIN, CARTES_SUPERVISEUR})
    public ResponseEntity<byte[]> exporter(@RequestParam(value = "du", required = false) LocalDate du,
                                           @RequestParam(value = "au", required = false) LocalDate au,
                                           @RequestParam(value = "photos", defaultValue = "true") boolean photos) {
        return Telechargement.excel("reclamations", reclamations.exporter(du, au, photos));
    }

    @GetMapping("/reclamations/photos")
    @Acces({ADMIN, CARTES_SUPERVISEUR})
    public ResponseEntity<byte[]> photos(@RequestParam(value = "du", required = false) LocalDate du,
                                         @RequestParam(value = "au", required = false) LocalDate au) {
        return Telechargement.zip("photos-reclamations", reclamations.exporterPhotos(du, au));
    }

    /**
     * Dossier ZIP (classeur Excel + dossier photos, pièces comprises). TSI : ses réclamations ;
     * administrateur et superviseur : toutes.
     */
    @GetMapping("/reclamations/dossier")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_TSI})
    public void dossier(@RequestParam(value = "du", required = false) LocalDate du,
                        @RequestParam(value = "au", required = false) LocalDate au,
                        jakarta.servlet.http.HttpServletResponse reponse) throws java.io.IOException {
        Telechargement.zip(reclamations.dossierComplet(du, au), reponse);
    }

    /** Adhérent d'un formulaire F2 ou d'un rajout ({@code rajout = true}). */
    @GetMapping("/adherents")
    @Acces(CARTES_AGENT)
    public Adherent adherent(@RequestParam(value = "code", required = false) String code,
                             @RequestParam(value = "cni", required = false) String cni,
                             @RequestParam(value = "rajout", defaultValue = "false") boolean rajout) {
        return adherents.trouver(code, rajout ? cni : null, rajout);
    }
}
