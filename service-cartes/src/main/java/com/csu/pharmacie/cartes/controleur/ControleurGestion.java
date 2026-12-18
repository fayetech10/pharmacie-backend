package com.csu.pharmacie.cartes.controleur;

import com.csu.pharmacie.cartes.config.Acces;
import com.csu.pharmacie.cartes.service.ServiceDecharges;
import com.csu.pharmacie.cartes.service.ServiceJournal;
import com.csu.pharmacie.cartes.service.ServiceMaintenance;
import com.csu.pharmacie.cartes.service.ServiceParametres;
import com.csu.pharmacie.entity.cartes.JournalCarte;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static com.csu.pharmacie.entity.Role.ADMIN;
import static com.csu.pharmacie.entity.Role.CARTES_AGENT;
import static com.csu.pharmacie.entity.Role.CARTES_DISTRIBUTION;
import static com.csu.pharmacie.entity.Role.CARTES_SUPERVISEUR;
import static com.csu.pharmacie.entity.Role.CARTES_TSI;

/** Décharges, archivage, paramètres, relances et journal. */
@RestController
@RequestMapping("/api/suivi-cartes")
@RequiredArgsConstructor
public class ControleurGestion {

    private final ServiceDecharges decharges;
    private final ServiceMaintenance maintenance;
    private final ServiceParametres parametres;
    private final ServiceJournal journal;

    public record PageJournal(long total, List<JournalCarte> lignes) {
    }

    @GetMapping("/decharges")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT, CARTES_TSI})
    public List<ServiceDecharges.Feuille> decharges(@RequestParam("type") ServiceDecharges.Type type,
                                                    @RequestParam("du") LocalDate du, @RequestParam("au") LocalDate au,
                                                    @RequestParam(value = "agentId", required = false) String agentId) {
        return decharges.lister(type, du, au, agentId);
    }

    @GetMapping("/decharges/excel")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT, CARTES_TSI})
    public ResponseEntity<byte[]> dechargesExcel(@RequestParam("type") ServiceDecharges.Type type,
                                                 @RequestParam("du") LocalDate du, @RequestParam("au") LocalDate au,
                                                 @RequestParam(value = "agentId", required = false) String agentId) {
        return Telechargement.excel("decharges", decharges.exporter(type, du, au, agentId));
    }

    @GetMapping("/archives")
    @Acces({ADMIN, CARTES_SUPERVISEUR})
    public ServiceMaintenance.EtatArchives archives(@RequestParam(value = "jusquAu", required = false) LocalDate jusquAu) {
        return maintenance.etatArchives(jusquAu);
    }

    @PostMapping("/archives")
    @Acces(ADMIN)
    public Map<String, Integer> archiver(@RequestParam("jusquAu") LocalDate jusquAu) {
        return Map.of("nombre", maintenance.archiver(jusquAu));
    }

    @PostMapping("/archives/photos")
    @Acces(ADMIN)
    public Map<String, Integer> purgerPhotos() {
        return Map.of("nombre", maintenance.purgerPhotos());
    }

    @GetMapping("/parametres")
    @Acces({ADMIN, CARTES_SUPERVISEUR})
    public ServiceParametres.Parametres parametres() {
        return parametres.lire();
    }

    @PutMapping("/parametres")
    @Acces(ADMIN)
    public ServiceParametres.Parametres modifier(@RequestBody ServiceParametres.Modification modification) {
        return parametres.modifier(modification);
    }

    /** {@code heures = 0} met fin à l'autorisation. */
    @PostMapping("/parametres/saisie-manuelle")
    @Acces(ADMIN)
    public ServiceParametres.Parametres saisieManuelle(@RequestParam("heures") int heures) {
        return parametres.autoriserSaisieManuelle(heures);
    }

    @PostMapping("/relances")
    @Acces({ADMIN, CARTES_DISTRIBUTION})
    public ServiceMaintenance.BilanRelance relancer() {
        return maintenance.relancer(true);
    }

    @GetMapping("/journal")
    @Acces({ADMIN, CARTES_SUPERVISEUR})
    public PageJournal journal(@RequestParam(value = "q", required = false) String q,
                               @RequestParam(value = "page", defaultValue = "0") int page) {
        var resultat = journal.rechercher(q, page, 50);
        return new PageJournal(resultat.getTotalElements(), resultat.getContent());
    }
}
