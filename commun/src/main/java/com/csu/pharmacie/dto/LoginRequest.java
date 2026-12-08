package com.csu.pharmacie.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class LoginRequest {
    // L'identifiant peut être un email ou un username : pharmacie (ex. « THPH01 »),
    // agent BCSU (ex. « aminata.diop »), ou structure (ex. « DKCS01 »). Surtout PAS de @Email : il rejetterait
    // ces usernames (400) avant l'authentification, alors que le service et le frontend gèrent
    // déjà « email OU username ». Le champ garde le nom « email » (contrat inchangé côté client).
    @NotBlank(message = "L'identifiant est obligatoire")
    private String email;

    @NotBlank(message = "Le mot de passe est obligatoire")
    private String password;
}
