package com.csu.pharmacie.entity.cartes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDateTime;

/**
 * Message affiché dans la cloche de l'application.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "cartes_notifications", indexes = {
        @Index(name = "idx_cartes_notif_user", columnList = "utilisateurId, date")
})
public class NotificationCarte {

    @Id
    @UuidGenerator
    private String id;
    private String utilisateurId;
    private LocalDateTime date;
    @Column(columnDefinition = "text")
    private String message;
    /** Page concernée, relative au front. */
    private String lien;
    private boolean lue;
}
