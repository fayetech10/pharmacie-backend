package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.config.Session;
import com.csu.pharmacie.cartes.depot.DepotCarte;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.cartes.CarteBeneficiaire;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Décharges à faire signer, archives comprises. Le front les met en page en PDF ; l'Excel
 * est produit ici.
 */
@Service
@RequiredArgsConstructor
public class ServiceDecharges {

    public enum Type { BENEFICIAIRES, AGENTS }

    private final DepotCarte cartes;

    public record Ligne(String code, String numeroCarte, String nomComplet, String telephone, String commune, LocalDateTime date, String retirePar) {
    }

    /** Une page : un agent, un retrait groupé, les remises directes, ou un agent et un jour. */
    public record Feuille(String titre, String remisPar, String recuPar, String responsableTelephone, String responsablePiece,
                          LocalDate jour, List<Ligne> lignes) {
    }

    @Transactional(readOnly = true)
    public List<Feuille> lister(Type type, LocalDate du, LocalDate au, String agentId) {
        if (du == null || au == null || au.isBefore(du)) {
            throw ExceptionMetier.invalide("Choisissez une période valide.");
        }
        Session s = Session.courante();
        String agent = s.estDeTerrain() ? s.id() : agentId == null || agentId.isBlank() ? null : agentId;
        LocalDateTime debut = du.atStartOfDay();
        LocalDateTime fin = au.plusDays(1).atStartOfDay();
        Map<String, List<CarteBeneficiaire>> pages = new LinkedHashMap<>();
        if (type == Type.AGENTS) {
            cartes.remisesAgents(debut, fin).stream().filter(c -> agent == null || agent.equals(c.getAgentId()))
                    .forEach(c -> pages.computeIfAbsent(c.getAgentId() + "|" + c.getDateRemiseAgent().toLocalDate() + "|" + c.getRemisAgentPar(),
                            k -> new ArrayList<>()).add(c));
            return pages.values().stream().map(p -> {
                CarteBeneficiaire c = p.get(0);
                return new Feuille("Remise à l'agent " + c.getAgentNom(), c.getRemisAgentPar(), c.getAgentNom(), null, null,
                        c.getDateRemiseAgent().toLocalDate(), p.stream().map(x -> ligne(x, x.getDateRemiseAgent())).toList());
            }).toList();
        }
        cartes.remisesBeneficiaires(debut, fin).stream().filter(c -> agent == null || agent.equals(c.getRemisBenefParId()))
                .forEach(c -> pages.computeIfAbsent(c.getRemisBenefParId() + "|" + c.isRemiseDirecte() + "|"
                        + Objects.toString(c.getRetirePar(), "") + "|" + Objects.toString(c.getRetireParPiece(), ""), k -> new ArrayList<>()).add(c));
        return pages.values().stream().map(p -> {
            CarteBeneficiaire c = p.get(0);
            String titre = c.getRetirePar() != null ? "Retrait groupé – responsable : " + c.getRetirePar()
                    : c.isRemiseDirecte() ? "Remises directes – " + c.getRemisBenefPar() : "Remises aux bénéficiaires – " + c.getRemisBenefPar();
            return new Feuille(titre, c.getRemisBenefPar(), c.getRetirePar(), c.getRetireParTelephone(), c.getRetireParPiece(), null,
                    p.stream().map(x -> ligne(x, x.getDateRemiseBenef())).toList());
        }).toList();
    }

    public byte[] exporter(Type type, LocalDate du, LocalDate au, String agentId) {
        List<Feuille> feuilles = lister(type, du, au, agentId);
        if (feuilles.isEmpty()) {
            throw ExceptionMetier.introuvable("Aucune remise sur cette période.");
        }
        Classeur classeur = new Classeur();
        for (Feuille f : feuilles) {
            List<List<?>> lignes = new ArrayList<>();
            for (Ligne l : f.lignes()) {
                lignes.add(Arrays.asList(lignes.size() + 1, l.code(), l.numeroCarte(), l.nomComplet(), l.telephone(), l.commune(), l.date(), null));
            }
            List<String> titres = new ArrayList<>(List.of(f.titre() + (f.jour() == null ? "" : " – " + f.jour().format(Classeur.DATE)),
                    "Période du " + du.format(Classeur.DATE) + " au " + au.format(Classeur.DATE) + " – " + lignes.size() + " carte(s)",
                    "Remis par : " + f.remisPar() + (f.recuPar() == null ? "" : "      Reçu par : " + f.recuPar())));
            classeur.feuille(f.recuPar() != null ? f.recuPar() : f.remisPar(), titres,
                    List.of("N°", "Code immatriculation", "N° de carte", "Bénéficiaire", "Téléphone", "Commune", "Date", "Émargement"), lignes);
        }
        return classeur.octets();
    }

    private static Ligne ligne(CarteBeneficiaire c, LocalDateTime date) {
        return new Ligne(c.getCodeImmatriculation(), c.getNumeroCarte(), c.getNomComplet(), c.getTelephone(), c.getCommune(), date, c.getRetirePar());
    }
}
