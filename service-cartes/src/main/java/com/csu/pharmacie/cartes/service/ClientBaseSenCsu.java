package com.csu.pharmacie.cartes.service;

import com.csu.pharmacie.cartes.regles.Normalisation;
import com.csu.pharmacie.commun.web.ExceptionMetier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Recherche d'un assuré par code d'immatriculation dans la base nationale SEN-CSU.
 *
 * <p>Même API que {@code ServiceCarteCsu} du socle, non documentée. Client distinct parce que
 * la règle diffère : ici, toute réponse inattendue est une <b>panne</b>, jamais « introuvable » —
 * sans quoi un incident ferait croire à l'agent que l'adhérent n'existe pas.</p>
 */
@Component
public class ClientBaseSenCsu {

    private static final Logger log = LoggerFactory.getLogger(ClientBaseSenCsu.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int CACHE_MAX = 2000;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String url;
    private final ServiceNotifications notifications;
    /** Seules les réponses trouvées sont gardées ; la plus ancienne sort quand le cache est plein. */
    private final Map<String, Adherent> cache = Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Adherent> ancienne) {
            return size() > CACHE_MAX;
        }
    });
    private Instant derniereAlerte = Instant.EPOCH;

    public ClientBaseSenCsu(@Value("${app.carte-csu.url:https://carte.sencsu.sn}") String url, ServiceNotifications notifications) {
        this.url = url;
        this.notifications = notifications;
    }

    public Optional<Adherent> chercher(String code) {
        Adherent connu = cache.get(code);
        if (connu != null) {
            return Optional.of(connu);
        }
        HttpResponse<String> reponse;
        try {
            reponse = http.send(HttpRequest.newBuilder(URI.create(url + "/api/beneficiairess/codeImmatriculation?code="
                            + URLEncoder.encode(code, StandardCharsets.UTF_8)))
                    .timeout(Duration.ofSeconds(10)).header("Accept", "application/json").GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException | IllegalArgumentException e) {
            throw panne(e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw panne("interrompu");
        }
        // 400 et 404 : les deux réponses de ce site pour un code qu'il ne connaît pas (voir ServiceCarteCsu).
        if (reponse.statusCode() == 404 || reponse.statusCode() == 400) {
            return Optional.empty();
        }
        if (reponse.statusCode() != 200) {
            throw panne("HTTP " + reponse.statusCode());
        }
        Adherent adherent;
        try {
            adherent = lire(JSON.readTree(reponse.body()), code);
        } catch (IOException e) {
            throw panne("réponse illisible");
        }
        if (adherent == null) {
            throw panne("réponse inattendue");
        }
        cache.put(code, adherent);
        return Optional.of(adherent);
    }

    static Adherent lire(JsonNode b, String codeSaisi) {
        if (b == null || texte(b, "nom") == null) {
            return null;
        }
        String sexe = Normalisation.texte(texte(b, "sexe"));
        String telephone = texte(b, "telephone");
        String qualite = null;
        for (String champ : new String[]{"qualite", "lienParente", "lien", "typeLien"}) {
            JsonNode valeur = b.path(champ);
            String lu = valeur.isObject() ? texte(valeur, "libelle") : texte(b, champ);
            qualite = qualite == null ? lu : qualite;
        }
        String code = texte(b, "codeImmatriculation");
        return new Adherent("SEN_CSU", code == null ? codeSaisi : code, texte(b, "prenom"), texte(b, "nom"),
                sexe.startsWith("F") ? "F" : sexe.startsWith("M") || sexe.startsWith("H") ? "M" : null,
                LecteurProduction.date(texte(b, "dateNaissance")), telephone != null ? telephone : texte(b.path("titulaire"), "telephone"),
                null, qualite, texte(b, "numeroPiece"));
    }

    private static String texte(JsonNode noeud, String champ) {
        JsonNode valeur = noeud.path(champ);
        return valeur.isMissingNode() || valeur.isNull() || valeur.isContainerNode() ? null : Normalisation.videVersNul(valeur.asText());
    }

    /** Les administrateurs sont prévenus au plus une fois par heure. Pas de code dans le journal : il identifie une personne. */
    private synchronized ExceptionMetier panne(String cause) {
        log.warn("Base SEN-CSU en panne : {}", cause);
        if (derniereAlerte.plus(Duration.ofHours(1)).isBefore(Instant.now())) {
            derniereAlerte = Instant.now();
            notifications.alerterAdministrateurs("La base SEN-CSU ne répond pas : les adhérents ne peuvent pas être retrouvés par leur code. "
                    + "Vous pouvez autoriser la saisie manuelle.", "/parametres");
        }
        return ExceptionMetier.serviceIndisponible("La base SEN-CSU ne répond pas pour le moment. Réessayez dans quelques minutes.");
    }
}
