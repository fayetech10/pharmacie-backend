package com.csu.pharmacie.entity.cartes;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Complément d'un compte {@code users} pour le suivi des cartes.
 *
 * Le compte (identifiant, mot de passe, rôle, activation) reste dans {@code users}, dont
 * service-identite est le seul à émettre les jetons ; seules les données propres au suivi
 * des cartes vivent ici.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "cartes_profils")
public class ProfilCarte {

    /** Identifiant du compte {@code users}. */
    @Id
    private String utilisateurId;
    @Enumerated(EnumType.STRING)
    private TypeAgentCarte typeAgent;
    /** Nom de la feuille Excel de l'agent : première clé de rattachement des cartes. */
    private String nomFeuille;
    private String zone;
    /** TSI absent : il ne reçoit plus de réclamation. */
    private boolean indisponible;
    /** Les jetons émis avant cette date sont refusés (réinitialisation du mot de passe). */
    private LocalDateTime sessionsValidesApres;
    private LocalDateTime derniereRelance;
}
