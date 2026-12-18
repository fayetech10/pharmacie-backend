package com.csu.pharmacie.cartes.regles;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Mise en forme des textes saisis sur le terrain, avant toute comparaison. */
public final class Normalisation {

    private static final Pattern NIN = Pattern.compile("[12]\\d{3}(19|20)\\d{7}");
    private static final Pattern MOBILE = Pattern.compile("7[05678]\\d{7}");

    private Normalisation() {
    }

    /** Sans accents ni casse ni ponctuation, espaces simples. Jamais nul. */
    public static String texte(String brut) {
        if (brut == null) {
            return "";
        }
        return Normalizer.normalize(brut.replace("œ", "oe").replace("Œ", "OE"), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]+", " ")
                .trim();
    }

    /** Clé d'un nom de personne : l'ordre des mots ne compte pas (« Sam Oumou » = « OUMOU SAM »). */
    public static String cleNom(String... morceaux) {
        String nom = texte(Arrays.stream(morceaux).filter(m -> m != null).collect(Collectors.joining(" ")));
        return Arrays.stream(nom.split(" ")).filter(m -> !m.isEmpty()).sorted().collect(Collectors.joining(" "));
    }

    /** N° de carte ou code d'immatriculation : sans aucun séparateur, nul si vide. */
    public static String code(String brut) {
        return videVersNul(texte(brut).replace(" ", ""));
    }

    /** Neuf derniers chiffres, indicatif 221 retiré. Nul si le numéro est trop court. */
    public static String telephone(String brut) {
        if (brut == null) {
            return null;
        }
        String chiffres = brut.replaceAll("\\D", "");
        return chiffres.length() < 9 ? null : chiffres.substring(chiffres.length() - 9);
    }

    public static boolean mobileValide(String telephone) {
        return telephone != null && MOBILE.matcher(telephone.replaceAll("\\s", "")).matches();
    }

    /** NIN à 13 chiffres : sexe, 3 chiffres, année 19xx/20xx, 5 chiffres. */
    public static boolean ninValide(String numero) {
        return numero != null && NIN.matcher(numero).matches();
    }

    /** Prénom(s) puis nom, tels que saisis. */
    public static String nomComplet(String prenom, String nom) {
        return ((prenom == null ? "" : prenom.trim()) + " " + (nom == null ? "" : nom.trim())).trim();
    }

    public static String videVersNul(String valeur) {
        return valeur == null || valeur.isBlank() ? null : valeur.trim();
    }
}
