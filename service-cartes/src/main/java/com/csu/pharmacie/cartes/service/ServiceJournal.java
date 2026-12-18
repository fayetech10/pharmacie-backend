package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.config.Session;
import com.csu.pharmacie.cartes.depot.DepotJournal;
import com.csu.pharmacie.entity.cartes.JournalCarte;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Locale;

/** Journal d'activité : appelé par toutes les écritures, dans leur transaction. */
@Service
@RequiredArgsConstructor
public class ServiceJournal {

    private final DepotJournal depot;

    public void tracer(String action, String cible, String details) {
        Session auteur = Session.couranteOuNulle();
        depot.save(JournalCarte.builder()
                .date(LocalDateTime.now())
                .utilisateurId(auteur == null ? null : auteur.id())
                .utilisateurNom(auteur == null ? "Tâche automatique" : auteur.nom())
                .action(action)
                .cible(cible)
                .details(details)
                .build());
    }

    public Page<JournalCarte> rechercher(String recherche, int page, int taille) {
        return depot.rechercher(recherche == null ? "" : recherche.trim().toLowerCase(Locale.ROOT),
                PageRequest.of(Math.max(0, page), Math.min(200, Math.max(1, taille))));
    }
}
