package com.csu.pharmacie.cartes.regles;

import java.util.List;

/**
 * Seul un chef de famille peut servir d'adhérent à un rajout ou à une réclamation F2.
 *
 * <p>Le refus ne porte que sur une qualité <em>explicitement</em> à charge : une qualité
 * absente ou inconnue ne bloque pas l'agent.</p>
 */
public final class QualiteAdherent {

    private static final List<String> A_CHARGE = List.of(
            "FILS", "FILLE", "EPOUSE", "EPOUX", "CONJOINT", "CONJOINTE", "ENFANT", "PERE", "MERE", "FRERE",
            "SOEUR", "NEVEU", "NIECE", "CHARGE", "ASCENDANT", "DESCENDANT", "PETIT", "PETITE", "COUSIN", "COUSINE");

    private QualiteAdherent() {
    }

    public static boolean estACharge(String qualite) {
        List<String> mots = List.of(Normalisation.texte(qualite).split(" "));
        return !mots.contains("CHEF") && mots.stream().anyMatch(A_CHARGE::contains);
    }
}
