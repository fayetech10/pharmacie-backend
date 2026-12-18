package com.csu.pharmacie.cartes.service;

import java.time.LocalDate;

/** Adhérent retrouvé ; {@code source} : CARTES, ARCHIVES, ENROLEMENTS, SEN_CSU ou MANUELLE. */
public record Adherent(String source, String code, String prenom, String nom, String sexe, LocalDate dateNaissance,
                       String telephone, String commune, String qualite, String nin) {
}
