package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.depot.DepotCarte;
import com.csu.pharmacie.cartes.depot.DepotPersonne;
import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.cartes.CarteBeneficiaire;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Photos des bénéficiaires, nommées par code d'immatriculation, envoyées une à une ou en ZIP. */
@Service
@RequiredArgsConstructor
public class ServicePhotosCartes {

    /** Au-delà, une entrée de ZIP n'est pas une photo mais une archive piégée. */
    private static final int ENTREE_MAX = 8 * 1024 * 1024;
    private static final int ENTREES_MAX = 2000;

    private final DepotCarte cartes;
    private final DepotPersonne personnes;
    private final ServiceFichiers fichiers;
    private final ServiceJournal journal;

    public record Etat(long avecPhoto, long sansPhoto) {
    }

    public record Bilan(int associees, int dejaPresentes, List<String> sansCarte, List<String> refusees) {
    }

    @Transactional(readOnly = true)
    public Etat etat() {
        long avec = cartes.countByPhotoIdIsNotNull();
        return new Etat(avec, cartes.count() - avec);
    }

    @Transactional
    public Bilan importer(List<MultipartFile> envois, boolean remplacer) throws IOException {
        int[] compteurs = new int[2];
        List<String> sansCarte = new ArrayList<>();
        List<String> refusees = new ArrayList<>();
        for (MultipartFile envoi : envois) {
            String nom = envoi.getOriginalFilename() == null ? "" : envoi.getOriginalFilename();
            if (!nom.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                associer(nom, envoi.getBytes(), remplacer, compteurs, sansCarte, refusees);
                continue;
            }
            try (ZipInputStream zip = new ZipInputStream(envoi.getInputStream())) {
                int entrees = 0;
                for (ZipEntry entree = zip.getNextEntry(); entree != null; entree = zip.getNextEntry()) {
                    if (entree.isDirectory() || entree.getName().contains("__MACOSX")) {
                        continue;
                    }
                    if (++entrees > ENTREES_MAX) {
                        throw ExceptionMetier.invalide("ZIP trop grand : " + ENTREES_MAX + " photos au plus par archive.");
                    }
                    byte[] octets = zip.readNBytes(ENTREE_MAX + 1);
                    associer(entree.getName(), octets, remplacer, compteurs, sansCarte, refusees);
                }
            }
        }
        if (compteurs[0] > 0) {
            journal.tracer("Photos importées", "Cartes", compteurs[0] + " photo(s)");
        }
        return new Bilan(compteurs[0], compteurs[1], sansCarte, refusees);
    }

    private void associer(String chemin, byte[] octets, boolean remplacer, int[] compteurs, List<String> sansCarte, List<String> refusees) {
        String nom = chemin.substring(Math.max(chemin.lastIndexOf('/'), chemin.lastIndexOf('\\')) + 1);
        String code = Normalisation.code(nom.contains(".") ? nom.substring(0, nom.lastIndexOf('.')) : nom);
        CarteBeneficiaire carte = code == null ? null : cartes.findByCodeNormalise(code).stream()
                .min(Comparator.comparing(CarteBeneficiaire::isArchivee)).orElse(null);
        if (carte == null) {
            sansCarte.add(nom);
            return;
        }
        if (carte.getPhotoId() != null && !remplacer) {
            compteurs[1]++;
            return;
        }
        if (octets.length > ENTREE_MAX || ServiceFichiers.typeImage(octets) == null) {
            refusees.add(nom);
            return;
        }
        String ancienne = carte.getPhotoId();
        String photo = fichiers.enregistrer(null, octets);
        fichiers.rattacher(List.of(photo), ServiceFichiers.CARTE, carte.getId());
        carte.setPhotoId(photo);
        cartes.saveAndFlush(carte);
        if (ancienne != null && !personnes.existsByPhotoId(ancienne) && cartes.findByPhotoId(ancienne).isEmpty()) {
            fichiers.supprimer(ancienne);
        }
        compteurs[0]++;
    }
}
