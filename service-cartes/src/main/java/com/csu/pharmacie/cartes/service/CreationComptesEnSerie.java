package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.commun.export.LecteurExcel;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.cartes.TypeAgentCarte;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Création de plusieurs comptes : aperçu depuis un fichier, puis création ligne à ligne.
 * Chaque compte a sa propre transaction : une ligne refusée n'annule pas les autres.
 */
@Service
@RequiredArgsConstructor
public class CreationComptesEnSerie {

    private static final List<String> COLONNES = List.of("Prénom", "Nom", "Identifiant", "Rôle", "Type agent",
            "Nom feuille", "Téléphone", "Zone");

    private final ServiceComptes comptes;

    public List<ServiceComptes.Demande> lire(InputStream fichier) {
        Set<String> pris = new HashSet<>();
        List<ServiceComptes.Demande> demandes = new ArrayList<>();
        for (LecteurExcel.LigneImport ligne : LecteurExcel.lire(fichier)) {
            String prenom = ligne.texte("Prénom", "Prénoms");
            String nom = ligne.texte("Nom");
            String identifiant = ligne.texte("Identifiant", "Login");
            demandes.add(new ServiceComptes.Demande(
                    identifiant != null ? identifiant : comptes.identifiantLibre(prenom, nom, pris), prenom, nom,
                    role(ligne.texte("Rôle", "Profil")),
                    Normalisation.texte(ligne.texte("Type agent", "Type")).startsWith("BUREAU") ? TypeAgentCarte.BUREAU : TypeAgentCarte.PROMOTION,
                    ligne.texte("Nom feuille", "Feuille", "Nom de la feuille"),
                    ligne.texte("Téléphone", "Tel"), ligne.texte("Zone"), true));
        }
        return demandes;
    }

    public ServiceComptes.CreationSerie creer(List<ServiceComptes.Demande> demandes) {
        List<ServiceComptes.Creation> crees = new ArrayList<>();
        List<String> erreurs = new ArrayList<>();
        for (int i = 0; i < demandes.size(); i++) {
            ServiceComptes.Demande demande = demandes.get(i);
            try {
                crees.add(comptes.creer(demande));
            } catch (ExceptionMetier e) {
                erreurs.add("Ligne " + (i + 1) + " (" + Normalisation.nomComplet(demande.prenom(), demande.nom()) + ") : " + e.getMessage());
            }
        }
        return new ServiceComptes.CreationSerie(crees, erreurs);
    }

    public byte[] modele() {
        return new Classeur().feuille("Utilisateurs", COLONNES, List.of(
                List.of("Awa", "NDIAYE", "awa.ndiaye", "Agent", "Promotion", "AWA NDIAYE", "771234567", "Thiès Nord"),
                List.of("Fatou", "SECK", "fatou.seck", "TSI", "", "", "781234567", ""))).octets();
    }

    private static Role role(String libelle) {
        String texte = Normalisation.texte(libelle);
        if (texte.startsWith("SUPERVISEUR") || texte.startsWith("CHEF")) {
            return Role.CARTES_SUPERVISEUR;
        }
        if (texte.contains("DISTRIBUTION")) {
            return Role.CARTES_DISTRIBUTION;
        }
        return texte.startsWith("TSI") || texte.startsWith("TECHNICIEN") ? Role.CARTES_TSI : Role.CARTES_AGENT;
    }
}
