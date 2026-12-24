package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.config.Session;
import com.csu.pharmacie.cartes.depot.DepotCarte;
import com.csu.pharmacie.cartes.depot.DepotPersonne;
import com.csu.pharmacie.cartes.depot.DepotReclamation;
import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.cartes.EtatReception;
import com.csu.pharmacie.entity.cartes.ReclamationCarte;
import com.csu.pharmacie.entity.cartes.StatutReceptionLot;
import com.csu.pharmacie.entity.cartes.StatutCarte;
import com.csu.pharmacie.entity.cartes.StatutReclamation;
import com.csu.pharmacie.entity.cartes.TypeAgentCarte;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Compteurs d'accueil : ceux de l'utilisateur pour un agent ou un TSI, ceux de tous sinon. */
@Service
@RequiredArgsConstructor
public class ServiceTableauDeBord {

    private final DepotCarte cartes;
    private final com.csu.pharmacie.cartes.depot.DepotLot lots;
    private final DepotPersonne personnes;
    private final DepotReclamation reclamations;
    private final ServiceComptes comptes;
    private final ServiceReclamations serviceReclamations;
    private final ServiceMaintenance maintenance;
    private final ServiceParametres parametres;

    public record Cartes(long total, long produites, long chezAgents, long remises, long dormantes, long inconnuesLibres,
                         long inconnuesAttribuees, long sansAgent, long aReceptionner, long manquantes, long lotsAReceptionner) {
    }

    public record Enrolements(long enroles, long produits, long reste) {
    }

    public record Reclamations(long total, long ouvertes, long traitees, long nonAffectees, long retrouves, long nonRetrouves, long rejetees) {
    }

    public record LigneAgent(String id, String nom, TypeAgentCarte type, long total, long produites, long chezAgent, long dormantes,
                             long remises, long reclamations, long reclamationsTraitees) {
    }

    public record LigneTsi(String id, String nom, boolean disponible, long affectees, long ouvertes, long traitees) {
    }

    public record Tableau(int joursDormance, Cartes cartes, Enrolements enrolements, Reclamations reclamations,
                          List<LigneAgent> agents, List<LigneTsi> tsi) {
    }

    @Transactional(readOnly = true)
    public Tableau composer() {
        Session s = Session.courante();
        boolean gestion = s.est(Role.ADMIN) || s.est(Role.CARTES_SUPERVISEUR);
        Map<String, Long> dormantes = maintenance.dormantes();
        int jours = parametres.lire().joursDormance();

        long[] n = new long[StatutCarte.values().length];
        for (Object[] l : s.estDeTerrain() ? cartes.compterPour(s.id()) : cartes.compterParStatut()) {
            n[((StatutCarte) l[0]).ordinal()] = (Long) l[1];
        }
        long sansAgent = s.estDeTerrain() ? 0 : cartes.feuillesSansAgent().stream().mapToLong(l -> (Long) l[2]).sum();
        Cartes compteurs = new Cartes(Arrays.stream(n).sum(), n[0], n[1], n[2],
                s.estDeTerrain() ? dormantes.getOrDefault(s.id(), 0L) : dormantes.values().stream().mapToLong(Long::longValue).sum(),
                cartes.inconnuesLibres(), s.estDeTerrain() ? 0 : cartes.inconnuesAttribuees(), sansAgent,
                s.estDeTerrain() ? 0 : cartes.countByReception(EtatReception.ATTENDUE),
                s.estDeTerrain() ? 0 : cartes.countByReception(EtatReception.MANQUANTE),
                s.estDeTerrain() ? 0 : lots.countByStatutReception(StatutReceptionLot.A_RECEPTIONNER));

        Enrolements enrolements = s.est(Role.CARTES_TSI) ? null : enrolements(s.est(Role.CARTES_AGENT) ? s.id() : null);
        Reclamations dossiers = s.est(Role.CARTES_DISTRIBUTION) ? null : reclamations(
                s.est(Role.CARTES_AGENT) ? reclamations.findByAgentIdOrderByDateCreationDesc(s.id())
                        : s.est(Role.CARTES_TSI) ? reclamations.findByTsiIdOrderByDateCreationDesc(s.id()) : reclamations.findAll());
        return new Tableau(jours, compteurs, enrolements, dossiers,
                s.estDeTerrain() ? List.of() : agents(dormantes), gestion ? tsi() : List.of());
    }

    private Enrolements enrolements(String agentId) {
        long[] n = new long[2];
        for (Object[] l : personnes.compterParAgent()) {
            if (agentId == null || agentId.equals(l[0])) {
                n[Boolean.TRUE.equals(l[1]) ? 1 : 0] += (Long) l[2];
            }
        }
        return new Enrolements(n[0] + n[1], n[1], n[0]);
    }

    private static Reclamations reclamations(List<ReclamationCarte> dossiers) {
        long traitees = dossiers.stream().filter(r -> r.getStatut() == StatutReclamation.TRAITEE).count();
        long rejetees = dossiers.stream().filter(r -> r.getStatut() == StatutReclamation.REJETEE).count();
        return new Reclamations(dossiers.size(), dossiers.size() - traitees - rejetees, traitees,
                dossiers.stream().filter(r -> r.getStatut() == StatutReclamation.NON_AFFECTEE).count(),
                dossiers.stream().mapToLong(ReclamationCarte::getNbRetrouves).sum(),
                dossiers.stream().mapToLong(ReclamationCarte::getNbNonRetrouves).sum(), rejetees);
    }

    private List<LigneAgent> agents(Map<String, Long> dormantes) {
        Map<String, long[]> parAgent = new HashMap<>();
        cartes.compterParAgent().forEach(l -> parAgent.computeIfAbsent((String) l[0], k -> new long[3])[((StatutCarte) l[1]).ordinal()] = (Long) l[2]);
        Map<String, long[]> dossiers = new HashMap<>();
        reclamations.compterParAgent().forEach(l -> {
            long[] n = dossiers.computeIfAbsent((String) l[0], k -> new long[2]);
            n[0] += (Long) l[2];
            n[1] += ((StatutReclamation) l[1]).estOuverte() ? 0 : (Long) l[2];
        });
        List<LigneAgent> lignes = new ArrayList<>();
        for (ServiceComptes.Compte a : comptes.deTerrain()) {
            long[] n = parAgent.getOrDefault(a.id(), new long[3]);
            long[] r = dossiers.getOrDefault(a.id(), new long[2]);
            if (a.role() == Role.CARTES_AGENT || n[0] + n[1] + n[2] > 0) {
                lignes.add(new LigneAgent(a.id(), a.nomComplet(), a.typeAgent(), n[0] + n[1] + n[2], n[0], n[1],
                        dormantes.getOrDefault(a.id(), 0L), n[2], r[0], r[1]));
            }
        }
        return lignes;
    }

    private List<LigneTsi> tsi() {
        Map<String, long[]> charge = serviceReclamations.charge();
        return comptes.tsi().stream().filter(ServiceComptes.Compte::actif).map(t -> {
            long[] n = charge.getOrDefault(t.id(), new long[2]);
            return new LigneTsi(t.id(), t.nomComplet(), !t.indisponible(), n[1], n[0], n[1] - n[0]);
        }).toList();
    }
}
