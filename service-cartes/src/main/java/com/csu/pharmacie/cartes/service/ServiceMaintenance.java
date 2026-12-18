package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.depot.DepotCarte;
import com.csu.pharmacie.cartes.depot.DepotPersonne;
import com.csu.pharmacie.cartes.depot.DepotProfil;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.cartes.CarteBeneficiaire;
import com.csu.pharmacie.entity.cartes.ProfilCarte;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Archivage des cartes remises et relance des cartes dormantes. */
@Service
@RequiredArgsConstructor
public class ServiceMaintenance {

    private static final int LOT_PHOTOS = 500;

    private final DepotCarte cartes;
    private final DepotPersonne personnes;
    private final DepotProfil profils;
    private final ServiceComptes comptes;
    private final ServiceParametres parametres;
    private final ServiceFichiers fichiers;
    private final ServiceNotifications notifications;
    private final ServiceJournal journal;

    public record EtatArchives(long actives, long archivees, long aArchiver, long photosAPurger) {
    }

    public record BilanRelance(int agents, long cartes) {
    }

    // ────────────────────────────── archives ──────────────────────────────

    @Transactional(readOnly = true)
    public EtatArchives etatArchives(LocalDate jusquAu) {
        return new EtatArchives(cartes.countByArchivee(false), cartes.countByArchivee(true),
                jusquAu == null ? 0 : cartes.archivables(jusquAu.plusDays(1).atStartOfDay()),
                cartes.archiveesAvecPhoto(PageRequest.of(0, 10_000)).size());
    }

    /** Les cartes archivées quittent les listes mais restent trouvables et comptées. */
    @Transactional
    public int archiver(LocalDate jusquAu) {
        if (jusquAu == null || !jusquAu.isBefore(LocalDate.now())) {
            throw ExceptionMetier.invalide("Choisissez une date passée.");
        }
        int nombre = cartes.archiver(jusquAu.plusDays(1).atStartOfDay(), LocalDateTime.now());
        journal.tracer("Cartes archivées", "Remises jusqu'au " + jusquAu.format(Classeur.DATE), nombre + " carte(s)");
        return nombre;
    }

    /** Supprime les photos des cartes archivées, par lots. Renvoie le nombre de cartes traitées. */
    @Transactional
    public int purgerPhotos() {
        List<CarteBeneficiaire> lot = cartes.archiveesAvecPhoto(PageRequest.of(0, LOT_PHOTOS));
        for (CarteBeneficiaire carte : lot) {
            String photo = carte.getPhotoId();
            carte.setPhotoId(null);
            cartes.save(carte);
            // La photo d'un enrôlement sert encore à son dossier, celle d'une carte active à sa fiche.
            if (!personnes.existsByPhotoId(photo) && !cartes.existsByPhotoIdAndArchivee(photo, false)) {
                fichiers.supprimer(photo);
            }
        }
        if (!lot.isEmpty()) {
            journal.tracer("Photos archivées supprimées", "Archives", lot.size() + " carte(s)");
        }
        return lot.size();
    }

    // ────────────────────────────── relances ──────────────────────────────

    /** Nombre de cartes dormantes par agent. */
    @Transactional(readOnly = true)
    public Map<String, Long> dormantes() {
        Map<String, Long> dormantes = new HashMap<>();
        cartes.dormantesParAgent(LocalDateTime.now().minusDays(parametres.lire().joursDormance()))
                .forEach(l -> dormantes.put((String) l[0], (Long) l[1]));
        return dormantes;
    }

    @Scheduled(cron = "${app.cartes.relances-cron:0 0 2 * * *}", zone = "Africa/Dakar")
    @Transactional
    public void relancerChaqueNuit() {
        if (parametres.lire().relanceAutomatique()) {
            relancer(false);
        }
    }

    /** {@code force} : relance manuelle, sans tenir compte de la dernière relance. */
    @Transactional
    public BilanRelance relancer(boolean force) {
        ServiceParametres.Parametres p = parametres.lire();
        LocalDateTime limite = LocalDateTime.now().minusDays(p.frequenceRelance());
        int agents = 0;
        long total = 0;
        for (Map.Entry<String, Long> dormantes : dormantes().entrySet()) {
            ProfilCarte profil = comptes.profil(dormantes.getKey());
            if (!force && profil.getDerniereRelance() != null && profil.getDerniereRelance().isAfter(limite)) {
                continue;
            }
            notifications.envoyer(dormantes.getKey(), dormantes.getValue() + " carte(s) reçue(s) depuis plus de " + p.joursDormance()
                    + " jours attendent d'être remises aux bénéficiaires.", "/mes-cartes");
            profil.setDerniereRelance(LocalDateTime.now());
            profils.save(profil);
            agents++;
            total += dormantes.getValue();
        }
        if (agents > 0) {
            notifications.envoyerAuxRoles("Cartes dormantes : " + agents + " agent(s) relancé(s) pour " + total + " carte(s).",
                    "/", Role.ADMIN, Role.CARTES_DISTRIBUTION);
            journal.tracer("Agents relancés", "Cartes dormantes", agents + " agent(s), " + total + " carte(s)");
        }
        return new BilanRelance(agents, total);
    }
}
