package com.csu.pharmacie.cartes.regles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Comparaison d'adresses saisies avec des fautes de frappe.
 *
 * <p>Les mots de remplissage (« Quartier », « Qrt »…) et les noms du référentiel (région,
 * département, commune) sont écartés : sans cela, deux quartiers d'une même ville
 * passeraient pour proches parce qu'ils partagent le nom de la ville.</p>
 */
public final class Adresses {

    private static final Set<String> REMPLISSAGE = new HashSet<>(List.of(
            "QUARTIER", "QUARTIERS", "QRT", "QRTIER", "QARTIER", "QUATIER", "QUARTER", "QTIER", "QT", "QTR",
            "CITE", "VILAGE", "VILE", "RUE", "A", "AU", "DE", "DU", "LA", "LE"));

    private final Set<String> motsReferentiel = new HashSet<>();

    public Adresses(Collection<String> nomsReferentiel) {
        for (String nom : nomsReferentiel) {
            motsReferentiel.addAll(mots(nom));
        }
        // « M'Bour » se découpe en deux mots, « Thiès Est » ajoute un point cardinal.
        motsReferentiel.addAll(List.of("M", "BOUR", "EST", "OUEST", "NORD", "SUD"));
    }

    /** Mots normalisés, lettres doublées réduites (« TEFFESS » → « TEFES »), remplissage retiré. */
    static List<String> mots(String adresse) {
        return Arrays.stream(Normalisation.texte(adresse).split(" "))
                .map(m -> m.chars().allMatch(Character::isDigit) ? m : m.replaceAll("(.)\\1+", "$1"))
                .filter(m -> !m.isEmpty() && !REMPLISSAGE.contains(m))
                .toList();
    }

    /** Deux adresses désignent-elles vraisemblablement le même lieu ? */
    public boolean proches(String a, String b) {
        List<String> motsA = mots(a);
        List<String> motsB = mots(b);
        if (motsA.isEmpty() || motsB.isEmpty()) {
            return motsA.isEmpty() && motsB.isEmpty();
        }
        if (!numeros(motsA).equals(numeros(motsB))) {
            return false;
        }
        List<String> precisA = significatifs(motsA);
        List<String> precisB = significatifs(motsB);
        // Une des deux ne cite que la ville : on compare les textes entiers.
        boolean comparerTout = precisA.isEmpty() || precisB.isEmpty();
        return inclus(comparerTout ? motsA : precisA, comparerTout ? motsB : precisB);
    }

    /** Filtre de recherche : tous les mots cherchés se retrouvent, à une ou deux fautes près. */
    public static boolean contient(String adresse, String recherche) {
        List<String> cherches = mots(recherche);
        List<String> presents = mots(adresse);
        return !cherches.isEmpty() && cherches.stream()
                .allMatch(c -> presents.stream().anyMatch(p -> motsProches(c, p) || p.startsWith(c) && c.length() >= 3));
    }

    private static Set<String> numeros(List<String> mots) {
        Set<String> numeros = new HashSet<>();
        mots.stream().filter(m -> m.chars().allMatch(Character::isDigit)).forEach(numeros::add);
        return numeros;
    }

    private List<String> significatifs(List<String> mots) {
        return mots.stream().filter(m -> !motsReferentiel.contains(m)).toList();
    }

    /** Chaque mot de la plus courte a son pendant dans l'autre : ordre et mots en plus indifférents. */
    private static boolean inclus(List<String> a, List<String> b) {
        List<String> courte = a.size() <= b.size() ? a : b;
        List<String> reste = new ArrayList<>(a.size() <= b.size() ? b : a);
        for (String mot : courte) {
            String pendant = reste.stream().filter(r -> motsProches(mot, r)).findFirst().orElse(null);
            if (pendant == null) {
                return false;
            }
            reste.remove(pendant);
        }
        return true;
    }

    /** Une faute jusqu'à 6 lettres, deux au-delà ; les mots de 3 lettres et moins et les numéros sont exacts. */
    static boolean motsProches(String a, String b) {
        if (a.equals(b)) {
            return true;
        }
        int longueur = Math.min(a.length(), b.length());
        if (longueur <= 3 || Character.isDigit(a.charAt(0)) || Character.isDigit(b.charAt(0))) {
            return false;
        }
        int tolerance = longueur <= 6 ? 1 : 2;
        return Math.abs(a.length() - b.length()) <= tolerance && distance(a, b) <= tolerance;
    }

    /** Distance de Levenshtein. */
    static int distance(String a, String b) {
        int[] precedente = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            precedente[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            int[] courante = new int[b.length() + 1];
            courante[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cout = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                courante[j] = Math.min(Math.min(courante[j - 1], precedente[j]) + 1, precedente[j - 1] + cout);
            }
            precedente = courante;
        }
        return precedente[b.length()];
    }
}
