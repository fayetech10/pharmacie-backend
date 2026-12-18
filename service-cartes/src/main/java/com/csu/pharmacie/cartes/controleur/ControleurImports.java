package com.csu.pharmacie.cartes.controleur;

import com.csu.pharmacie.cartes.config.Acces;
import com.csu.pharmacie.cartes.service.ServiceImport;
import com.csu.pharmacie.cartes.service.ServicePhotosCartes;
import com.csu.pharmacie.entity.cartes.LotImport;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import static com.csu.pharmacie.entity.Role.ADMIN;
import static com.csu.pharmacie.entity.Role.CARTES_SUPERVISEUR;

/** Import des productions et des photos (ADMIN). */
@RestController
@RequestMapping("/api/suivi-cartes")
@RequiredArgsConstructor
public class ControleurImports {

    private final ServiceImport imports;
    private final ServicePhotosCartes photos;

    /** {@code inconnues} absent : les feuilles « Inconnu » sont reconnues à leur nom. */
    @PostMapping("/imports/apercu")
    @Acces(ADMIN)
    public ServiceImport.Rapport apercevoir(@RequestParam("fichier") MultipartFile fichier, @RequestParam("mode") ServiceImport.Mode mode,
                                            @RequestParam(value = "ligneEntetes", defaultValue = "1") int ligneEntetes,
                                            @RequestParam(value = "choixInconnues", defaultValue = "false") boolean choix,
                                            @RequestParam(value = "inconnues", required = false) Set<String> inconnues) throws IOException {
        return imports.apercevoir(fichier.getInputStream(), mode, ligneEntetes, choisies(choix, inconnues));
    }

    @PostMapping("/imports")
    @Acces(ADMIN)
    public ServiceImport.Rapport importer(@RequestParam("fichier") MultipartFile fichier, @RequestParam("mode") ServiceImport.Mode mode,
                                          @RequestParam(value = "ligneEntetes", defaultValue = "1") int ligneEntetes,
                                          @RequestParam(value = "choixInconnues", defaultValue = "false") boolean choix,
                                          @RequestParam(value = "inconnues", required = false) Set<String> inconnues) throws IOException {
        return imports.importer(fichier.getInputStream(), fichier.getOriginalFilename(), mode, ligneEntetes, choisies(choix, inconnues));
    }

    private static Set<String> choisies(boolean choix, Set<String> inconnues) {
        return !choix ? null : inconnues == null ? Set.of() : inconnues;
    }

    @GetMapping("/imports")
    @Acces({ADMIN, CARTES_SUPERVISEUR})
    public List<LotImport> historique() {
        return imports.historique();
    }

    @GetMapping("/photos/etat")
    @Acces({ADMIN, CARTES_SUPERVISEUR})
    public ServicePhotosCartes.Etat etatPhotos() {
        return photos.etat();
    }

    @PostMapping("/photos")
    @Acces(ADMIN)
    public ServicePhotosCartes.Bilan importerPhotos(@RequestParam("fichiers") List<MultipartFile> fichiers,
                                                    @RequestParam(value = "remplacer", defaultValue = "false") boolean remplacer) throws IOException {
        return photos.importer(fichiers, remplacer);
    }
}
