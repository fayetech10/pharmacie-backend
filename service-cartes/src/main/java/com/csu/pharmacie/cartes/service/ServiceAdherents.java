package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.depot.DepotCarte;
import com.csu.pharmacie.cartes.depot.DepotPersonne;
import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.cartes.regles.QualiteAdherent;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.cartes.CarteBeneficiaire;
import com.csu.pharmacie.entity.cartes.PersonneEnrolee;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Retrouve l'adhérent d'une réclamation F2 ou d'un rajout.
 *
 * <p>L'identité vient toujours d'une source du serveur ; ce que le navigateur envoie n'est
 * retenu que si l'administrateur a ouvert temporairement la saisie manuelle.</p>
 */
@Service
@RequiredArgsConstructor
public class ServiceAdherents {

    private final DepotCarte cartes;
    private final DepotPersonne personnes;
    private final ClientBaseSenCsu baseSenCsu;
    private final ServiceParametres parametres;

    /** Cartes actives, puis archives, puis enrôlements (rajout seulement), puis base SEN-CSU. */
    public Adherent trouver(String code, String cni, boolean pourRajout) {
        String cle = Normalisation.code(code);
        String piece = Normalisation.code(cni);
        if (cle == null && piece == null) {
            throw ExceptionMetier.invalide("Saisissez le code d'immatriculation" + (pourRajout ? " ou le n° de CNI" : "") + " de l'adhérent.");
        }
        Optional<Adherent> trouve = (cle != null ? cartes.findByCodeNormalise(cle) : cartes.findByNinIn(List.of(piece))).stream()
                .min(Comparator.comparing(CarteBeneficiaire::isArchivee)).map(ServiceAdherents::depuis);
        if (trouve.isEmpty() && pourRajout) {
            trouve = (cle != null ? personnes.findByCodeImmatriculation(cle) : personnes.findByNinIn(List.of(piece))).stream()
                    .findFirst().map(ServiceAdherents::depuis);
        }
        if (trouve.isEmpty() && cle != null) {
            trouve = baseSenCsu.chercher(cle);
        }
        Adherent adherent = trouve.orElseThrow(() -> ExceptionMetier.introuvable(
                "Aucun adhérent ne correspond. Vérifiez " + (cle != null ? "le code d'immatriculation." : "le n° de CNI.")));
        if (QualiteAdherent.estACharge(adherent.qualite())) {
            throw ExceptionMetier.invalide(Normalisation.nomComplet(adherent.prenom(), adherent.nom())
                    + " est enregistré(e) comme « " + adherent.qualite() + " » : indiquez le code du chef de famille.");
        }
        return adherent;
    }

    /** {@code manuel} n'est accepté que pendant une autorisation de l'administrateur. */
    public Adherent resoudre(String code, String cni, Adherent manuel, boolean pourRajout) {
        if (manuel == null) {
            return trouver(code, cni, pourRajout);
        }
        if (!parametres.saisieManuelleAutorisee()) {
            throw ExceptionMetier.interdit("La saisie manuelle de l'adhérent n'est pas autorisée : recherchez-le par son code.");
        }
        if (manuel.nom() == null || manuel.nom().isBlank() || manuel.prenom() == null || manuel.prenom().isBlank()) {
            throw ExceptionMetier.invalide("Le prénom et le nom de l'adhérent sont obligatoires.");
        }
        return new Adherent("MANUELLE", Normalisation.code(code), manuel.prenom().trim(), manuel.nom().trim(), manuel.sexe(),
                manuel.dateNaissance(), manuel.telephone(), manuel.commune(), null, Normalisation.code(cni));
    }

    private static Adherent depuis(CarteBeneficiaire c) {
        return new Adherent(c.isArchivee() ? "ARCHIVES" : "CARTES", c.getCodeImmatriculation(), c.getPrenom(), c.getNom(), c.getSexe(),
                c.getDateNaissance(), c.getTelephone(), c.getCommune(), c.getQualite(), c.getNin());
    }

    private static Adherent depuis(PersonneEnrolee p) {
        return new Adherent("ENROLEMENTS", p.getCodeImmatriculation(), p.getPrenom(), p.getNom(), p.getSexe(), p.getDateNaissance(),
                p.getTelephone(), null, "CHARGE".equals(p.getRole()) ? p.getLien() : null, p.getNin());
    }
}
