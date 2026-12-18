package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.config.Session;
import com.csu.pharmacie.cartes.depot.DepotCarte;
import com.csu.pharmacie.cartes.depot.DepotGroupe;
import com.csu.pharmacie.cartes.depot.DepotPersonne;
import com.csu.pharmacie.cartes.regles.Adresses;
import com.csu.pharmacie.entity.cartes.CarteBeneficiaire;
import com.csu.pharmacie.entity.cartes.GroupeEnrolement;
import com.csu.pharmacie.entity.cartes.PersonneEnrolee;
import com.csu.pharmacie.entity.cartes.StatutCarte;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Groupes proposés à la remise : un clic coche toutes les cartes d'un groupe.
 *
 * <p>Du plus sûr au moins sûr : groupes importés, groupes déclarés par les agents, même agent
 * et adresse proche, même agent toutes adresses.</p>
 */
@Service
@RequiredArgsConstructor
public class ServiceGroupes {

    public enum Type { IMPORTES, DECLARES, ADRESSE, AGENT }

    private final DepotCarte cartes;
    private final DepotPersonne personnes;
    private final DepotGroupe groupes;
    private final RechercheCartes recherche;
    private final Referentiel referentiel;

    public record Groupe(String titre, LocalDate du, LocalDate au, List<String> agents, List<String> variantes,
                         List<String> noms, List<String> cartes) {
    }

    @Transactional(readOnly = true)
    public List<Groupe> proposer(Type type, int ecartJours) {
        Session session = Session.courante();
        // La distribution remet ce qu'elle détient encore, l'agent ce qu'il a reçu.
        RechercheCartes.Filtre filtre = session.estDeTerrain()
                ? RechercheCartes.Filtre.de("agent:" + session.id(), StatutCarte.REMISE_AGENT)
                : RechercheCartes.Filtre.de("toutes", StatutCarte.PRODUITE);
        List<CarteBeneficiaire> disponibles = new ArrayList<>();
        List<String> ids = recherche.identifiants(filtre);
        for (int i = 0; i < ids.size(); i += 1000) {
            disponibles.addAll(cartes.findAllById(ids.subList(i, Math.min(ids.size(), i + 1000))));
        }
        List<Groupe> resultat = switch (type) {
            case IMPORTES -> disponibles.stream().filter(c -> c.getGroupeCle() != null)
                    .collect(Collectors.groupingBy(CarteBeneficiaire::getGroupeEnrolement, TreeMap::new, Collectors.toList()))
                    .entrySet().stream().map(g -> groupe(g.getKey(), g.getValue(), List.of(), CarteBeneficiaire::getEnroleParNom)).toList();
            case DECLARES -> declares(disponibles);
            case ADRESSE -> parAgentEtJours(disponibles, ecartJours).stream().flatMap(g -> parAdresse(g).stream())
                    .filter(g -> g.cartes().size() > 1).toList();
            case AGENT -> parAgentEtJours(disponibles, ecartJours).stream().filter(g -> g.size() > 1)
                    .map(g -> groupe(g.get(0).getSaisiePar(), g, List.of(), CarteBeneficiaire::getSaisiePar)).toList();
        };
        return resultat.stream().sorted(Comparator.comparingInt((Groupe g) -> g.cartes().size()).reversed()).toList();
    }

    private List<Groupe> declares(List<CarteBeneficiaire> disponibles) {
        Map<String, CarteBeneficiaire> parId = disponibles.stream().collect(Collectors.toMap(CarteBeneficiaire::getId, Function.identity()));
        Map<String, List<CarteBeneficiaire>> parGroupe = new LinkedHashMap<>();
        for (PersonneEnrolee p : personnes.findByGroupeIdIsNotNullAndCarteIdIsNotNull()) {
            CarteBeneficiaire carte = parId.get(p.getCarteId());
            if (carte != null) {
                parGroupe.computeIfAbsent(p.getGroupeId(), k -> new ArrayList<>()).add(carte);
            }
        }
        Map<String, GroupeEnrolement> declares = groupes.findAllById(parGroupe.keySet()).stream()
                .collect(Collectors.toMap(GroupeEnrolement::getId, Function.identity()));
        return parGroupe.entrySet().stream().filter(g -> declares.containsKey(g.getKey()))
                .map(g -> groupe(declares.get(g.getKey()).getLieu(), g.getValue(), List.of(), c -> declares.get(g.getKey()).getAgentNom()))
                .toList();
    }

    /** Cartes d'un même agent dont les jours d'enregistrement se suivent à {@code ecart} jours près. */
    static List<List<CarteBeneficiaire>> parAgentEtJours(List<CarteBeneficiaire> cartes, int ecart) {
        List<List<CarteBeneficiaire>> series = new ArrayList<>();
        cartes.stream().filter(c -> c.getSaisieCle() != null && c.getDateEnregistrement() != null)
                .collect(Collectors.groupingBy(CarteBeneficiaire::getSaisieCle, TreeMap::new, Collectors.toList()))
                .values().forEach(duMemeAgent -> {
                    duMemeAgent.sort(Comparator.comparing(CarteBeneficiaire::getDateEnregistrement));
                    List<CarteBeneficiaire> serie = new ArrayList<>();
                    LocalDate precedent = null;
                    for (CarteBeneficiaire carte : duMemeAgent) {
                        if (precedent != null && ChronoUnit.DAYS.between(precedent, carte.getDateEnregistrement()) > ecart) {
                            series.add(serie);
                            serie = new ArrayList<>();
                        }
                        serie.add(carte);
                        precedent = carte.getDateEnregistrement();
                    }
                    series.add(serie);
                });
        return series;
    }

    /** Chaque adresse rejoint le premier groupe dont l'adresse la plus fréquente lui ressemble. */
    private List<Groupe> parAdresse(List<CarteBeneficiaire> serie) {
        Adresses regle = referentiel.adresses();
        Map<String, List<CarteBeneficiaire>> parTexte = serie.stream().filter(c -> c.getAdresse() != null)
                .collect(Collectors.groupingBy(c -> c.getAdresse().trim(), LinkedHashMap::new, Collectors.toList()));
        List<Map.Entry<String, List<CarteBeneficiaire>>> adresses = new ArrayList<>(parTexte.entrySet());
        adresses.sort(Comparator.comparingInt((Map.Entry<String, List<CarteBeneficiaire>> a) -> a.getValue().size()).reversed());
        Map<String, List<CarteBeneficiaire>> regroupees = new LinkedHashMap<>();
        Map<String, List<String>> variantes = new LinkedHashMap<>();
        for (Map.Entry<String, List<CarteBeneficiaire>> adresse : adresses) {
            String tete = regroupees.keySet().stream().filter(t -> regle.proches(t, adresse.getKey())).findFirst().orElse(null);
            if (tete == null) {
                regroupees.put(adresse.getKey(), new ArrayList<>(adresse.getValue()));
                variantes.put(adresse.getKey(), new ArrayList<>());
            } else {
                regroupees.get(tete).addAll(adresse.getValue());
                variantes.get(tete).add(adresse.getKey());
            }
        }
        return regroupees.entrySet().stream()
                .map(g -> groupe(g.getKey(), g.getValue(), variantes.get(g.getKey()), CarteBeneficiaire::getSaisiePar)).toList();
    }

    private static Groupe groupe(String titre, Collection<CarteBeneficiaire> membres, List<String> variantes,
                                 Function<CarteBeneficiaire, String> agent) {
        List<LocalDate> jours = membres.stream().map(CarteBeneficiaire::getDateEnregistrement).filter(Objects::nonNull).sorted().toList();
        return new Groupe(titre, jours.isEmpty() ? null : jours.get(0), jours.isEmpty() ? null : jours.get(jours.size() - 1),
                membres.stream().map(agent).filter(Objects::nonNull).distinct().sorted().toList(), variantes,
                membres.stream().map(CarteBeneficiaire::getNomComplet).sorted().toList(),
                membres.stream().map(CarteBeneficiaire::getId).toList());
    }
}
