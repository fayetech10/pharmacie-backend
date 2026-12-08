package com.csu.pharmacie.security;

import com.csu.pharmacie.entity.Role;
import com.csu.pharmacie.entity.StructureSanitaire;
import com.csu.pharmacie.entity.User;
import com.csu.pharmacie.repository.StructureSanitaireRepository;
import com.csu.pharmacie.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;
    private final StructureSanitaireRepository structureRepository;

    /**
     * L'identifiant saisi peut être l'email OU le username attribué à l'import.
     * Le principal renvoyé reste TOUJOURS l'email : c'est lui qui sert de sujet au JWT
     * et de clé dans tous les getCurrentUser() du projet (qui font findByEmail).
     */
    @Override
    public UserDetails loadUserByUsername(String identifiant) throws UsernameNotFoundException {
        User user = userRepository.findByEmailIgnoreCase(identifiant)
                .or(() -> userRepository.findByUsernameIgnoreCase(identifiant))
                .orElseThrow(() -> new UsernameNotFoundException("Utilisateur non trouvé : " + identifiant));

        List<SimpleGrantedAuthority> authorities = new ArrayList<>();
        if (user.getRole() != null) {
            authorities.add(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()));
            if (user.getRole().estStructureSanitaire() && user.getStructureSanitaireId() != null) {
                StructureSanitaire structure = structureRepository.findById(user.getStructureSanitaireId()).orElse(null);
                if (structure != null) {
                    Role effectif = Role.effectif(user.getRole(), structure.typeEffectif());
                    if (effectif != null && effectif != user.getRole()) {
                        authorities.add(new SimpleGrantedAuthority("ROLE_" + effectif.name()));
                    }
                    if (structure.estSiegeDistrict() && user.getRole() != Role.DISTRICT) {
                        authorities.add(new SimpleGrantedAuthority("ROLE_" + Role.DISTRICT.name()));
                    }
                }
            }
        }

        return new org.springframework.security.core.userdetails.User(
                user.getEmail(),
                user.getPassword(),
                user.isActif(),
                true,
                true,
                true,
                authorities
        );
    }
}
