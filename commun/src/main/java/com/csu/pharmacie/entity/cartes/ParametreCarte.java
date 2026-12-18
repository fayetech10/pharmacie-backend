package com.csu.pharmacie.entity.cartes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Réglage ou compteur du suivi des cartes. Les lignes servent aussi de verrou : la
 * numérotation et l'import prennent la leur en écriture.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "cartes_parametres")
public class ParametreCarte {

    @Id
    private String cle;
    @Column(columnDefinition = "text")
    private String valeur;
}
