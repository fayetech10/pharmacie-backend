package com.csu.pharmacie.entity.cartes;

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
 * Dossier de suivi d'un enrôlement : une adhésion.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "cartes_enrolements", indexes = {
        @Index(name = "uk_cartes_enr_numero", columnList = "numero", unique = true),
        @Index(name = "uk_cartes_enr_client", columnList = "clientId", unique = true),
        @Index(name = "idx_cartes_enr_agent", columnList = "agentId, dateEnrolement"),
        @Index(name = "idx_cartes_enr_groupe", columnList = "groupeId")
})
public class DossierEnrolement {

    @Id
    @UuidGenerator
    private String id;
    @Version
    private Long version;
    /** ENR-AAAA-NNNNN. */
    private String numero;
    /** Posé par l'appareil : rend l'envoi hors ligne idempotent. */
    private String clientId;
    @Enumerated(EnumType.STRING)
    private TypeEnrolement type;
    private String groupeId;
    private String lieu;
    private String agentId;
    private String agentNom;
    private LocalDate dateEnrolement;
    private String adherentCode;
    private String adherentNom;
    /** D'où vient l'identité de l'adhérent d'un rajout : CARTES, ARCHIVES, ENROLEMENTS, SEN_CSU ou MANUELLE. */
    private String adherentSource;
    private String recuId;
    private int nbPersonnes;
    private int nbProduites;
    private LocalDateTime dateCreation;
    private LocalDateTime dateModification;
}
