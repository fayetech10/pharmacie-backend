package com.csu.pharmacie.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDateTime;

/**
 * Mémorise qu'un utilisateur a consulté une facture dans un statut notifiable donné,
 * afin que le badge de comptage reste effacé après suppression du cache navigateur.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(
        name = "factures_vues",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_facture_vue_user_statut_facture",
                columnNames = {"user_id", "statut_cle", "facture_id"}
        ),
        indexes = {
                @Index(name = "idx_fv_user", columnList = "user_id")
        }
)
public class FactureVue {
    @Id
    @UuidGenerator
    private String id;

    @Column(name = "user_id", nullable = false)
    private String userId;

    @Column(name = "statut_cle", nullable = false, length = 64)
    private String statutCle;

    @Column(name = "facture_id", nullable = false)
    private String factureId;

    private LocalDateTime vuLe;
}
