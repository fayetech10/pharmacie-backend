package com.csu.pharmacie.entity.cartes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * En-tête d'une réclamation : un dossier envoyé par un agent à un TSI.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "cartes_reclamations", indexes = {
        @Index(name = "uk_cartes_rec_numero", columnList = "numero", unique = true),
        @Index(name = "uk_cartes_rec_client", columnList = "clientId", unique = true),
        @Index(name = "idx_cartes_rec_tsi", columnList = "tsiId, statut"),
        @Index(name = "idx_cartes_rec_agent", columnList = "agentId")
})
public class ReclamationCarte {

    @Id
    @UuidGenerator
    private String id;
    @Version
    private Long version;
    /** REC-AAAA-NNNNN. */
    private String numero;
    /** Posé par l'appareil : un envoi rejoué ne crée pas de second dossier. */
    private String clientId;
    @Enumerated(EnumType.STRING)
    private TypeReclamation type;
    private LocalDateTime dateCreation;
    private String agentId;
    private String agentNom;
    private String region;
    private String departement;
    private String commune;
    private String mutuelle;
    /** F1 : INDIVIDUEL, DAARA ou ECOLE (parrainage) ; {@link #denomination} nomme l'établissement. */
    private String typeBeneficiaire;
    private String denomination;
    private String numeroCarteAdherent;
    private String telephoneContact;
    @Column(columnDefinition = "text")
    private String observation;
    private String tsiId;
    private String tsiNom;
    private LocalDateTime dateAffectation;
    @Enumerated(EnumType.STRING)
    private StatutReclamation statut;
    private int nbATraiter;
    private int nbRetrouves;
    private int nbNonRetrouves;
    /** Motif du rejet, transmis à l'agent (statut REJETEE). */
    @Column(length = 1000)
    private String motifRejet;
    private String rejetePar;
    private LocalDateTime dateTraitement;
    private boolean vueParAgent;

    // ── paiement ──
    private Boolean adhesionPayee;
    private LocalDate dateAdhesion;
    private Boolean cotisationPayee;
    private LocalDate dateCotisation;
    private String modeCotisation;
    private String referencePaiement;
    private String photoRecuId;
}
