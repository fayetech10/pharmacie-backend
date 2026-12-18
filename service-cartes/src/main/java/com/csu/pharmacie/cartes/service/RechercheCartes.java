package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.config.Session;
import com.csu.pharmacie.cartes.regles.Adresses;
import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.csu.pharmacie.entity.cartes.CarteBeneficiaire;
import com.csu.pharmacie.entity.cartes.StatutCarte;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Listes de cartes filtrées : distribution, « Mes cartes » et cartes « Inconnu ». */
@Component
public class RechercheCartes {

    @PersistenceContext
    private EntityManager em;

    /** Date sur laquelle portent {@code du} et {@code au}. */
    public enum ChampDate {
        ENREGISTREMENT("dateEnregistrement"), PRODUCTION("dateProduction"),
        REMISE_AGENT("dateRemiseAgent"), REMISE_BENEFICIAIRE("dateRemiseBenef");

        private final String attribut;

        ChampDate(String attribut) {
            this.attribut = attribut;
        }
    }

    /**
     * {@code source} : {@code toutes}, {@code inconnu}, {@code agent:<id>}, {@code feuille:<nom>}
     * ou {@code groupe:<nom>}. Tous les champs sont facultatifs.
     */
    public record Filtre(String source, StatutCarte statut, String recherche, ChampDate champDate, LocalDate du,
                         LocalDate au, String adresse) {

        public static Filtre de(String source, StatutCarte statut) {
            return new Filtre(source, statut, null, null, null, null, null);
        }
    }

    public record Page(long total, List<CarteBeneficiaire> cartes) {
    }

    /** Identifiants de toutes les cartes du filtre, dans l'ordre d'affichage. */
    public List<String> identifiants(Filtre filtre) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Object[]> requete = cb.createQuery(Object[].class);
        Root<CarteBeneficiaire> carte = requete.from(CarteBeneficiaire.class);
        requete.multiselect(carte.get("id"), carte.get("adresse"))
                .where(predicats(filtre, cb, carte).toArray(Predicate[]::new))
                .orderBy(cb.asc(carte.get("nomComplet")), cb.asc(carte.get("id")));
        boolean parAdresse = filtre.adresse() != null && !filtre.adresse().isBlank();
        return em.createQuery(requete).getResultStream()
                .filter(l -> !parAdresse || Adresses.contient((String) l[1], filtre.adresse()))
                .map(l -> (String) l[0]).toList();
    }

    public Page page(Filtre filtre, int page, int taille) {
        int limite = Math.min(200, Math.max(1, taille));
        int debut = Math.max(0, page) * limite;
        if (filtre.adresse() != null && !filtre.adresse().isBlank()) {
            // Le filtre à fautes tolérées ne s'exprime pas en SQL : on pagine sur les identifiants.
            List<String> ids = identifiants(filtre);
            return new Page(ids.size(), dansLOrdre(ids.subList(Math.min(debut, ids.size()), Math.min(debut + limite, ids.size()))));
        }
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Long> decompte = cb.createQuery(Long.class);
        Root<CarteBeneficiaire> racine = decompte.from(CarteBeneficiaire.class);
        decompte.select(cb.count(racine)).where(predicats(filtre, cb, racine).toArray(Predicate[]::new));
        CriteriaQuery<CarteBeneficiaire> requete = cb.createQuery(CarteBeneficiaire.class);
        Root<CarteBeneficiaire> carte = requete.from(CarteBeneficiaire.class);
        requete.select(carte).where(predicats(filtre, cb, carte).toArray(Predicate[]::new))
                .orderBy(cb.asc(carte.get("nomComplet")), cb.asc(carte.get("id")));
        return new Page(em.createQuery(decompte).getSingleResult(),
                em.createQuery(requete).setFirstResult(debut).setMaxResults(limite).getResultList());
    }

    /**
     * Recherche d'un bénéficiaire, archives comprises. Un agent ou un TSI ne trouve par nom que
     * ses cartes ; par code ou numéro exact, il les trouve toutes.
     */
    public List<CarteBeneficiaire> beneficiaire(String saisie, Session session, int limite) {
        String texte = Normalisation.texte(saisie);
        String exact = Normalisation.code(saisie);
        if (texte.replace(" ", "").length() < 3) {
            throw ExceptionMetier.invalide("Saisissez au moins 3 caractères.");
        }
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<CarteBeneficiaire> requete = cb.createQuery(CarteBeneficiaire.class);
        Root<CarteBeneficiaire> carte = requete.from(CarteBeneficiaire.class);
        Predicate parTexte = contientMots(cb, carte, texte);
        if (session.estDeTerrain()) {
            parTexte = cb.and(parTexte, cb.or(cb.equal(carte.get("agentId"), session.id()),
                    cb.equal(carte.get("enroleParId"), session.id()),
                    cb.and(cb.isTrue(carte.get("inconnu")), cb.isNull(carte.get("agentId")))));
        }
        requete.select(carte).where(cb.or(
                cb.equal(carte.get("codeNormalise"), exact),
                cb.equal(carte.get("numeroNormalise"), exact),
                cb.equal(carte.get("nin"), exact),
                parTexte)).orderBy(cb.asc(carte.get("nomComplet")), cb.asc(carte.get("id")));
        return em.createQuery(requete).setMaxResults(limite).getResultList();
    }

    private List<CarteBeneficiaire> dansLOrdre(List<String> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<String, CarteBeneficiaire> parId = new HashMap<>();
        em.createQuery("select c from CarteBeneficiaire c where c.id in :ids", CarteBeneficiaire.class)
                .setParameter("ids", ids).getResultList().forEach(c -> parId.put(c.getId(), c));
        return ids.stream().map(parId::get).filter(c -> c != null).toList();
    }

    private static List<Predicate> predicats(Filtre f, CriteriaBuilder cb, Root<CarteBeneficiaire> c) {
        List<Predicate> predicats = new ArrayList<>();
        predicats.add(cb.isFalse(c.get("archivee")));
        String source = f.source() == null || f.source().isBlank() ? "toutes" : f.source();
        String valeur = source.contains(":") ? source.substring(source.indexOf(':') + 1) : "";
        switch (source.split(":", 2)[0]) {
            case "toutes" -> {
                // aucune restriction
            }
            case "inconnu" -> predicats.add(cb.isTrue(c.get("inconnu")));
            case "inconnu-libre" -> {
                predicats.add(cb.isTrue(c.get("inconnu")));
                predicats.add(cb.isNull(c.get("agentId")));
            }
            case "agent" -> predicats.add(cb.equal(c.get("agentId"), valeur));
            case "lot" -> predicats.add(cb.equal(c.get("lotId"), valeur));
            case "feuille" -> {
                predicats.add(cb.equal(c.get("agentFeuille"), valeur));
                predicats.add(cb.isNull(c.get("agentId")));
            }
            case "groupe" -> predicats.add(cb.equal(c.get("groupeCle"), Normalisation.texte(valeur)));
            default -> throw ExceptionMetier.invalide("Source de cartes inconnue : " + source);
        }
        if (f.statut() != null) {
            predicats.add(cb.equal(c.get("statut"), f.statut()));
        }
        if (f.recherche() != null && !Normalisation.texte(f.recherche()).isEmpty()) {
            predicats.add(contientMots(cb, c, Normalisation.texte(f.recherche())));
        }
        ChampDate champ = f.champDate() == null ? ChampDate.ENREGISTREMENT : f.champDate();
        if (champ == ChampDate.ENREGISTREMENT) {
            if (f.du() != null) {
                predicats.add(cb.greaterThanOrEqualTo(c.get(champ.attribut), f.du()));
            }
            if (f.au() != null) {
                predicats.add(cb.lessThanOrEqualTo(c.get(champ.attribut), f.au()));
            }
        } else {
            if (f.du() != null) {
                predicats.add(cb.greaterThanOrEqualTo(c.get(champ.attribut), f.du().atStartOfDay()));
            }
            if (f.au() != null) {
                predicats.add(cb.lessThan(c.get(champ.attribut), f.au().plusDays(1).atStartOfDay()));
            }
        }
        return predicats;
    }

    /** Chaque mot doit être présent, dans n'importe quel ordre. Texte déjà normalisé : ni « % » ni « _ ». */
    private static Predicate contientMots(CriteriaBuilder cb, Root<CarteBeneficiaire> c, String texte) {
        return cb.and(java.util.Arrays.stream(texte.split(" "))
                .map(mot -> cb.like(c.get("texteRecherche"), "%" + mot + "%")).toArray(Predicate[]::new));
    }
}
