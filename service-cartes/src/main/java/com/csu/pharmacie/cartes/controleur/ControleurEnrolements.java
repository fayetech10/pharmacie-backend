package com.csu.pharmacie.cartes.controleur;

import com.csu.pharmacie.cartes.config.Acces;
import com.csu.pharmacie.cartes.service.ServiceEnrolements;
import com.csu.pharmacie.cartes.service.ServiceRapprochement;
import java.time.LocalDate;
import java.util.List;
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

import static com.csu.pharmacie.entity.Role.ADMIN;
import static com.csu.pharmacie.entity.Role.CARTES_AGENT;
import static com.csu.pharmacie.entity.Role.CARTES_DISTRIBUTION;
import static com.csu.pharmacie.entity.Role.CARTES_SUPERVISEUR;

/** Suivi des enrôlements. */
@RestController
@RequestMapping("/api/suivi-cartes/enrolements")
@RequiredArgsConstructor
public class ControleurEnrolements {

    private final ServiceEnrolements enrolements;
    private final ServiceRapprochement rapprochement;

    @PostMapping
    @Acces(CARTES_AGENT)
    public ServiceEnrolements.Dossier creer(@RequestBody ServiceEnrolements.Demande demande) {
        return enrolements.creer(demande);
    }

    @PutMapping("/{id}")
    @Acces({CARTES_AGENT, ADMIN})
    public ServiceEnrolements.Dossier modifier(@PathVariable("id") String id, @RequestBody ServiceEnrolements.Demande demande) {
        return enrolements.modifier(id, demande);
    }

    @DeleteMapping("/{id}")
    @Acces({CARTES_AGENT, ADMIN})
    public void supprimer(@PathVariable("id") String id) {
        enrolements.supprimer(id);
    }

    @GetMapping
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT})
    public List<ServiceEnrolements.Dossier> lister(@RequestParam(value = "du", required = false) LocalDate du,
                                                   @RequestParam(value = "au", required = false) LocalDate au,
                                                   @RequestParam(value = "agentId", required = false) String agentId) {
        return enrolements.lister(du, au, agentId);
    }

    @GetMapping("/{id}")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT})
    public ServiceEnrolements.Dossier detail(@PathVariable("id") String id) {
        return enrolements.detail(id);
    }

    @GetMapping("/groupes")
    @Acces(CARTES_AGENT)
    public List<ServiceEnrolements.GroupeDeclare> groupes() {
        return enrolements.mesGroupes();
    }

    @GetMapping("/statistiques")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT})
    public ServiceEnrolements.Statistiques statistiques(@RequestParam(value = "du", required = false) LocalDate du,
                                                        @RequestParam(value = "au", required = false) LocalDate au,
                                                        @RequestParam(value = "agentId", required = false) String agentId) {
        return enrolements.statistiques(du, au, agentId);
    }

    @GetMapping("/export")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT})
    public ResponseEntity<byte[]> exporter(@RequestParam(value = "du", required = false) LocalDate du,
                                           @RequestParam(value = "au", required = false) LocalDate au,
                                           @RequestParam(value = "agentId", required = false) String agentId) {
        return Telechargement.excel("enrolements", enrolements.exporter(du, au, agentId));
    }

    /** Dossier ZIP (classeur Excel + dossier photos et reçus), même périmètre que la liste. */
    @GetMapping("/dossier")
    @Acces({ADMIN, CARTES_SUPERVISEUR, CARTES_DISTRIBUTION, CARTES_AGENT})
    public void dossier(@RequestParam(value = "du", required = false) LocalDate du,
                        @RequestParam(value = "au", required = false) LocalDate au,
                        @RequestParam(value = "agentId", required = false) String agentId,
                        jakarta.servlet.http.HttpServletResponse reponse) throws java.io.IOException {
        Telechargement.zip(enrolements.dossierComplet(du, au, agentId), reponse);
    }

    @PostMapping("/rapprochement")
    @Acces(ADMIN)
    public ServiceRapprochement.Bilan rapprocher() {
        return rapprochement.toutRapprocher();
    }
}
