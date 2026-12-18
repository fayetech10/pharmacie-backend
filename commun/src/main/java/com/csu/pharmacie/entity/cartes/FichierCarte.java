package com.csu.pharmacie.entity.cartes;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Photo ou reçu. Le contenu est sur disque, hors base ; l'accès passe toujours par
 * service-cartes, qui applique les droits de l'objet auquel le fichier est rattaché.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "cartes_fichiers", indexes = {
        @Index(name = "idx_cartes_fich_cible", columnList = "cibleType, cibleId")
})
public class FichierCarte {

    /** Choisi par l'appareil (UUID) : un envoi rejoué retombe sur le même fichier. */
    @Id
    private String id;
    private String proprietaireId;
    /** CARTE, RECLAMATION, ENROLEMENT ; nul tant que le fichier n'est rattaché à rien. */
    private String cibleType;
    private String cibleId;
    private String typeMime;
    private long taille;
    private LocalDateTime dateCreation;
}
