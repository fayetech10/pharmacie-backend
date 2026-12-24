package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.config.Session;
import com.csu.pharmacie.cartes.depot.DepotCarte;
import com.csu.pharmacie.cartes.depot.DepotEnrolement;
import com.csu.pharmacie.cartes.depot.DepotFichier;
import com.csu.pharmacie.cartes.depot.DepotReclamation;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.cartes.FichierCarte;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Photos et reçus, stockés sur disque hors base.
 *
 * <p>Aucune URL publique : chaque lecture passe par ici, avec les droits de l'objet auquel
 * le fichier est rattaché.</p>
 */
@Service
@RequiredArgsConstructor
public class ServiceFichiers {

    public static final String CARTE = "CARTE";
    public static final String RECLAMATION = "RECLAMATION";
    public static final String ENROLEMENT = "ENROLEMENT";

    private static final Pattern UUID_VALIDE = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private static final int TAILLE_MAX = 8 * 1024 * 1024;

    private final DepotFichier depot;
    private final DepotCarte cartes;
    private final DepotReclamation reclamations;
    private final DepotEnrolement enrolements;

    @Value("${app.cartes.dossier-fichiers:.fichiers-cartes}")
    private String dossier;

    public record Contenu(String typeMime, byte[] octets) {
    }

    /**
     * Enregistre une image. L'identifiant peut être choisi par l'appareil : un envoi rejoué
     * au retour du réseau retombe alors sur le même fichier.
     */
    @Transactional
    public String enregistrer(String idDemande, byte[] octets) {
        String id = idDemande == null || idDemande.isBlank() ? UUID.randomUUID().toString() : idDemande;
        if (!UUID_VALIDE.matcher(id).matches()) {
            throw ExceptionMetier.invalide("Identifiant de fichier invalide");
        }
        String moi = Session.courante().id();
        FichierCarte existant = depot.findById(id).orElse(null);
        if (existant != null) {
            if (!moi.equals(existant.getProprietaireId())) {
                throw ExceptionMetier.conflit("Cet identifiant de fichier est déjà utilisé.");
            }
            return id;
        }
        if (octets.length == 0 || octets.length > TAILLE_MAX) {
            throw ExceptionMetier.invalide("L'image doit peser moins de 8 Mo.");
        }
        String type = typeImage(octets);
        if (type == null) {
            throw ExceptionMetier.invalide("Seules les images JPEG, PNG ou WebP sont acceptées.");
        }
        try {
            Path chemin = chemin(id);
            Files.createDirectories(chemin.getParent());
            Files.write(chemin, octets);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        depot.save(FichierCarte.builder().id(id).proprietaireId(moi).typeMime(type).taille(octets.length)
                .dateCreation(LocalDateTime.now()).build());
        return id;
    }

    /** Rattache des fichiers envoyés par l'utilisateur courant ; refuse ceux d'un autre. */
    @Transactional
    public void rattacher(Collection<String> ids, String cibleType, String cibleId) {
        String moi = Session.courante().id();
        for (String id : ids) {
            if (id == null || id.isBlank()) {
                continue;
            }
            FichierCarte fichier = depot.findById(id)
                    .orElseThrow(() -> ExceptionMetier.invalide("Photo non reçue par le serveur : renvoyez-la."));
            boolean dejaIci = cibleId.equals(fichier.getCibleId());
            if (!dejaIci && (fichier.getCibleId() != null || !moi.equals(fichier.getProprietaireId()))) {
                throw ExceptionMetier.interdit("Cette photo ne vous appartient pas.");
            }
            fichier.setCibleType(cibleType);
            fichier.setCibleId(cibleId);
            depot.save(fichier);
        }
    }

    public Contenu lire(String id) {
        FichierCarte fichier = depot.findById(id).orElseThrow(() -> ExceptionMetier.introuvable("Photo introuvable"));
        if (!visible(fichier, Session.courante())) {
            throw ExceptionMetier.introuvable("Photo introuvable");
        }
        return contenu(fichier);
    }

    /** Lecture sans contrôle, pour les exports déjà réservés à l'administrateur. Nul si absente. */
    public Contenu lireSansControle(String id) {
        return id == null ? null : depot.findById(id)
                .filter(f -> Files.exists(chemin(f.getId()))).map(this::contenu).orElse(null);
    }

    /** Extension (jpg, png, webp) de chaque fichier présent sur disque parmi {@code ids}. */
    public java.util.Map<String, String> extensions(Collection<String> ids) {
        java.util.Map<String, String> ext = new java.util.HashMap<>();
        List<String> valides = ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
        for (int i = 0; i < valides.size(); i += 500) {
            depot.findAllById(valides.subList(i, Math.min(valides.size(), i + 500))).stream()
                    .filter(f -> Files.exists(chemin(f.getId())))
                    .forEach(f -> ext.put(f.getId(), f.getTypeMime().substring("image/".length()).replace("jpeg", "jpg")));
        }
        return ext;
    }

    /** Copie le fichier dans {@code sortie} sans le charger en mémoire. */
    public void copier(String id, java.io.OutputStream sortie) throws IOException {
        Files.copy(chemin(id), sortie);
    }

    @Transactional
    public void supprimer(String id) {
        depot.deleteById(id);
        try {
            Files.deleteIfExists(chemin(id));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private boolean visible(FichierCarte fichier, Session session) {
        if (session.est(Role.ADMIN) || session.est(Role.CARTES_SUPERVISEUR)
                || session.id().equals(fichier.getProprietaireId())) {
            return true;
        }
        // Une photo d'enrôlement est aussi celle de la carte produite : on regarde les cartes d'abord.
        if (cartes.findByPhotoId(fichier.getId()).stream().anyMatch(c -> ServiceCartes.visible(c, session))) {
            return true;
        }
        if (fichier.getCibleId() == null) {
            return false;
        }
        return switch (fichier.getCibleType()) {
            case RECLAMATION -> reclamations.findById(fichier.getCibleId())
                    .filter(r -> session.id().equals(r.getAgentId()) || session.id().equals(r.getTsiId())).isPresent();
            case ENROLEMENT -> session.est(Role.CARTES_DISTRIBUTION) || enrolements.findById(fichier.getCibleId())
                    .filter(e -> session.id().equals(e.getAgentId())).isPresent();
            default -> false;
        };
    }

    private Contenu contenu(FichierCarte fichier) {
        try {
            return new Contenu(fichier.getTypeMime(), Files.readAllBytes(chemin(fichier.getId())));
        } catch (IOException e) {
            throw ExceptionMetier.introuvable("Photo introuvable sur le serveur");
        }
    }

    private Path chemin(String id) {
        return Path.of(dossier, id.substring(0, 2), id);
    }

    /** Type réel d'après les premiers octets : ni l'extension ni l'en-tête HTTP ne font foi. */
    static String typeImage(byte[] o) {
        if (o.length < 12) {
            return null;
        }
        if ((o[0] & 0xFF) == 0xFF && (o[1] & 0xFF) == 0xD8) {
            return "image/jpeg";
        }
        if ((o[0] & 0xFF) == 0x89 && o[1] == 'P' && o[2] == 'N' && o[3] == 'G') {
            return "image/png";
        }
        if (o[0] == 'R' && o[1] == 'I' && o[2] == 'F' && o[3] == 'F' && o[8] == 'W' && o[9] == 'E' && o[10] == 'B' && o[11] == 'P') {
            return "image/webp";
        }
        return null;
    }
}
