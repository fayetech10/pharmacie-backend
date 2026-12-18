package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.regles.Adresses;
import com.csu.pharmacie.cartes.regles.Normalisation;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Régions, départements et communes couverts ({@code referentiel-senegal.json}). */
@Component
public class Referentiel {

    private final Map<String, Map<String, List<String>>> regions;
    private final Adresses adresses;

    public Referentiel(@Value("${app.cartes.regions-actives:THIES}") String regionsActives) throws IOException {
        Map<String, Map<String, List<String>>> toutes;
        try (InputStream flux = new ClassPathResource("referentiel-senegal.json").getInputStream()) {
            toutes = new ObjectMapper().readValue(flux, new TypeReference<LinkedHashMap<String, Map<String, List<String>>>>() {
            });
        }
        List<String> noms = new ArrayList<>();
        toutes.forEach((region, departements) -> {
            noms.add(region);
            departements.forEach((departement, communes) -> {
                noms.add(departement);
                noms.addAll(communes);
            });
        });
        this.adresses = new Adresses(noms);
        Set<String> actives = Arrays.stream(regionsActives.split(",")).map(Normalisation::texte).collect(Collectors.toSet());
        toutes.keySet().removeIf(region -> !actives.contains(Normalisation.texte(region)));
        this.regions = toutes;
    }

    public Map<String, Map<String, List<String>>> regions() {
        return regions;
    }

    public Adresses adresses() {
        return adresses;
    }
}
