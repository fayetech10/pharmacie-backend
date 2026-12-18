package com.csu.pharmacie.cartes.regles;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Colonnes des fichiers de production, reconnues par synonymes : les exports de la
 * plateforme SEN-CSU changent de libellés d'un mois à l'autre.
 */
public enum ColonnesProduction {

    CODE("Code immatriculation", "code immatriculation", "code d immatriculation", "immatriculation", "code immat",
            "codeimmatriculation", "matricule beneficiaire"),
    NUMERO("N° de carte", "numero carte", "n carte", "no carte", "num carte", "numero de carte", "n de carte", "numerocarte"),
    FAMILLE("Famille (N° adhésion)", "n adhesion", "numero adhesion", "no adhesion", "code famille", "famille", "num adhesion",
            "numero d adhesion", "n d adhesion"),
    MATRICULE("Matricule adhérent", "matricule adherent", "matricule", "code adherent"),
    NOM("Nom", "nom", "nom beneficiaire", "nom de famille"),
    PRENOM("Prénom", "prenom", "prenoms", "prenom beneficiaire", "prenom s"),
    NAISSANCE("Date de naissance", "date naissance", "date de naissance", "ne le", "datenaissance"),
    SEXE("Sexe", "sexe", "genre"),
    TELEPHONE("Téléphone", "telephone", "tel", "n telephone", "numero telephone", "telephone beneficiaire"),
    COMMUNE("Commune", "commune", "commune de residence", "commune residence"),
    QUALITE("Qualité", "qualite", "lien", "lien de parente", "lien parente", "statut beneficiaire"),
    STATUT("Statut", "statut carte", "statut de la carte", "statutcarte", "statut"),
    ADRESSE("Adresse", "adresse", "adresse beneficiaire", "quartier", "adresse complete"),
    NIN("CNI", "cni", "nin", "n cni", "numero cni", "numero piece", "n piece", "numero piece identite",
            "numero d identification nationale", "num piece"),
    ENREGISTREMENT("Date d'enregistrement", "date enregistrement", "date d enregistrement", "date saisie",
            "date de saisie", "enregistre le", "date creation"),
    SAISIE_PRENOM("Saisie par Prénom", "saisie par prenom", "prenom saisie par", "saisi par prenom"),
    SAISIE_NOM("Saisie par Nom", "saisie par nom", "nom saisie par", "saisi par nom", "saisie par", "saisi par"),
    SAISIE_TEL("Saisie par Tél", "saisie par tel", "saisie par telephone", "saisi par tel", "tel saisie par",
            "saisi par telephone");

    private final String libelle;
    private final List<String> synonymes;

    ColonnesProduction(String libelle, String... synonymes) {
        this.libelle = libelle;
        this.synonymes = List.of(synonymes).stream().map(Normalisation::texte).toList();
    }

    public String libelle() {
        return libelle;
    }

    /** Position de chaque colonne reconnue, d'après la ligne d'en-têtes. */
    public static Map<ColonnesProduction, Integer> reperer(List<String> entetes) {
        List<String> normalises = entetes.stream().map(Normalisation::texte).toList();
        Map<ColonnesProduction, Integer> positions = new LinkedHashMap<>();
        for (ColonnesProduction colonne : values()) {
            // Dans l'ordre des synonymes : le libellé le plus précis l'emporte.
            for (String synonyme : colonne.synonymes) {
                int position = normalises.indexOf(synonyme);
                if (position >= 0 && !positions.containsValue(position)) {
                    positions.put(colonne, position);
                    break;
                }
            }
        }
        return positions;
    }
}
