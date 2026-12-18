package com.csu.pharmacie.entity.cartes;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDate;

/**
 * Enrôlement de groupe déclaré par un agent, éventuellement sur plusieurs jours.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "cartes_enrolement_groupes", indexes = {
        @Index(name = "uk_cartes_engr_client", columnList = "clientId", unique = true),
        @Index(name = "idx_cartes_engr_agent", columnList = "agentId")
})
public class GroupeEnrolement {

    @Id
    @UuidGenerator
    private String id;
    private String lieu;
    private String agentId;
    private String agentNom;
    private LocalDate date;
    private String clientId;
}
