package com.csu.pharmacie.cartes.service;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Dossier téléchargeable : un classeur Excel et, à côté, un dossier {@code photos/} (un sous-dossier par
 * réclamation ou enrôlement). Chaque ligne du classeur renvoie par un lien cliquable à ses photos.
 *
 * <p>Les photos sont copiées directement du disque vers la réponse : rien n'est chargé en mémoire, quel
 * que soit le volume.</p>
 */
final class ArchiveDossiers {

    private final String racine;
    private final Map<String, String> extensions;
    private final List<String[]> photos = new ArrayList<>();
    private final Set<String> chemins = new HashSet<>();

    /** {@code nom} : nom du dossier racine (ex. reclamations-2026-12-24) ; {@code ids} : tous les fichiers à inclure. */
    ArchiveDossiers(String nom, ServiceFichiers fichiers, List<String> ids) {
        this.racine = nom + "-" + LocalDate.now() + "/";
        this.extensions = fichiers.extensions(ids);
    }

    String racine() {
        return racine;
    }

    /**
     * Réserve la photo {@code fichierId} sous {@code photos/<dossier>/<nom>} et renvoie le lien à placer dans
     * le classeur, ou nul si la photo est absente.
     */
    Classeur.Lien photo(String dossier, String nom, String fichierId, String texte) {
        String ext = fichierId == null ? null : extensions.get(fichierId);
        if (ext == null) {
            return null;
        }
        String base = "photos/" + propre(dossier) + "/" + propre(nom);
        String chemin = base + "." + ext;
        for (int i = 2; !chemins.add(chemin); i++) {
            chemin = base + "_" + i + "." + ext;
        }
        photos.add(new String[]{chemin, fichierId});
        return new Classeur.Lien(texte, chemin);
    }

    /** Écrit le ZIP : le classeur d'abord, puis les photos. */
    void ecrire(OutputStream sortie, String nomClasseur, byte[] classeur, ServiceFichiers fichiers) {
        try (ZipOutputStream zip = new ZipOutputStream(sortie)) {
            zip.putNextEntry(new ZipEntry(racine + nomClasseur + ".xlsx"));
            zip.write(classeur);
            zip.closeEntry();
            for (String[] p : photos) {
                zip.putNextEntry(new ZipEntry(racine + p[0]));
                fichiers.copier(p[1], zip);
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Nom de fichier sûr sur Windows, Mac et Linux : lettres sans accents, chiffres, tirets. */
    static String propre(String texte) {
        String t = java.text.Normalizer.normalize(texte == null ? "" : texte, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replaceAll("[^A-Za-z0-9-]+", "_").replaceAll("^_+|_+$", "");
        return t.isEmpty() ? "sans_nom" : t.substring(0, Math.min(60, t.length()));
    }
}
