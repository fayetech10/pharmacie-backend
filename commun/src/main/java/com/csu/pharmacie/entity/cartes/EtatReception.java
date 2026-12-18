package com.csu.pharmacie.entity.cartes;

/**
 * Réception physique d'une carte par la distribution. Une carte sans état (importée avant
 * l'existence de cette étape) est tenue pour reçue.
 */
public enum EtatReception {
    /** Importée, lot pas encore certifié par la distribution. */
    ATTENDUE,
    RECUE,
    /** Déclarée absente du colis à la certification du lot. */
    MANQUANTE
}
